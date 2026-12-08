package com.rpm.player.phone.shell

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.rpm.player.phone.design.Backdrop
import com.rpm.player.phone.design.radiusFor
import kotlin.math.ceil

/**
 * The page's own ground, carried on under the rail of tabs and into the room kept free at the other side of a phone on its
 * side ([sideRoom]), so the page does not end at a hard edge with black beside it. The few pixels along the page's edge
 * are mirrored and stretched across the strip and blurred, as the chrome's frost blurs the page under it, so the strip
 * meets the page without a seam. Android 9 to 11 cannot blur a drawing: there only the page's last pixel is stretched,
 * under a darker veil.
 *
 * **It reads [backdrop], so it must be drawn outside the box that records it** (`backdropSource`), under it: a drawing
 * that blurs a picture of itself keeps drawing forever. The pages leave the strips empty, so it shows through there, and
 * the rail's glass lies over it.
 */
@Composable
fun SideGround(backdrop: Backdrop, modifier: Modifier = Modifier) {
    val room = sideRoom()
    val direction = LocalLayoutDirection.current
    val left = Layers(rememberGraphicsLayer(), rememberGraphicsLayer())
    val right = Layers(rememberGraphicsLayer(), rememberGraphicsLayer())
    var here by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier
            .fillMaxSize()
            .onGloballyPositioned { here = it.positionInRoot() }
            .drawBehind {
                val start = room.calculateStartPadding(direction).toPx()
                val end = room.calculateEndPadding(direction).toPx()
                val leftWide = if (direction == LayoutDirection.Ltr) start else end
                val rightWide = if (direction == LayoutDirection.Ltr) end else start
                // The page's drawing, placed where it is on the screen.
                val page = backdrop.origin - here
                if (leftWide > 0f) strip(backdrop, left, page, from = 0f, to = leftWide, edge = leftWide)
                if (rightWide > 0f) strip(backdrop, right, page, from = size.width - rightWide, to = size.width, edge = size.width - rightWide)
            },
    )
}

/** The two drawings one strip is made in: the blurred copy, and that copy faded out towards the page. */
private class Layers(val blurred: GraphicsLayer, val faded: GraphicsLayer)

/**
 * One strip, from [from] to [to] across the screen, with the page's [edge] at one of its sides: the page's pixels next to
 * that edge, mirrored and stretched to fill the strip, blurred where the phone can blur, and veiled. Next to the page the
 * strip is sharp and clear, as the page is, and the blur and the veil come in over [FADE], so no line shows where the page
 * ends.
 */
private fun DrawScope.strip(backdrop: Backdrop, layers: Layers, page: Offset, from: Float, to: Float, edge: Float) {
    val blurs = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val wide = to - from
    // Read here, not in the drawings below: in a smaller recording, `size` is the recording's size.
    val high = size.height
    // Where the fade ends, on the side away from the page.
    val far = if (edge > from) edge - FADE.toPx() else edge + FADE.toPx()
    // How much of the page is stretched over the strip: enough to carry its colours when blurred, only the last pixel when
    // it cannot be, or every line near the edge would show as a streak.
    val sample = if (blurs) SAMPLE.toPx() else 1f
    // A mirror about the page's edge, stretched so [sample] of the page covers the whole strip.
    val stretch = wide / sample
    val mirrored: DrawScope.() -> Unit = {
        clipRect(from, 0f, to, high) {
            scale(-stretch, 1f, pivot = Offset(edge, 0f)) {
                translate(page.x, page.y) { drawLayer(backdrop.layer) }
            }
        }
    }
    val veil: (Float) -> Unit = { alpha ->
        drawRect(
            Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = alpha)), startX = edge, endX = far),
            topLeft = Offset(from, 0f),
            size = Size(wide, high),
        )
    }
    mirrored()
    if (!blurs) {
        veil(FLAT_VEIL)
        return
    }
    // Blurred at a quarter of its size, as the frost is: a blur this wide keeps no detail the smaller copy loses.
    val radius = radiusFor(BLUR.toPx() * SCALE)
    layers.blurred.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
    layers.blurred.record(size = IntSize(ceil(wide * SCALE).toInt().coerceAtLeast(1), ceil(high * SCALE).toInt().coerceAtLeast(1))) {
        scale(SCALE, SCALE, pivot = Offset.Zero) {
            translate(-from, 0f) { mirrored() }
        }
    }
    // The blurred copy, cut away towards the page so the sharp mirror under it shows there. The cut needs a drawing of its
    // own, or it would cut the mirror too.
    layers.faded.compositingStrategy = CompositingStrategy.Offscreen
    layers.faded.record(size = IntSize(ceil(wide).toInt().coerceAtLeast(1), ceil(high).toInt().coerceAtLeast(1))) {
        scale(1 / SCALE, 1 / SCALE, pivot = Offset.Zero) { drawLayer(layers.blurred) }
        drawRect(
            Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = edge - from, endX = far - from),
            blendMode = BlendMode.DstIn,
        )
    }
    translate(from, 0f) { drawLayer(layers.faded) }
    veil(VEIL)
}

/** How much of the page next to its edge is carried into a strip, where the phone can blur it. */
private val SAMPLE = 16.dp

/** How far from the page's edge the blur and the veil take to come in. */
private val FADE = 28.dp

/** The blur of the strips, as a standard deviation: a little less than the chrome's, so the colours stay where they are. */
private val BLUR = 20.dp

/** The scale the strips are blurred at, as the frost's. */
private const val SCALE = 0.25f

/** The veil over a blurred strip: enough to set it back from the page beside it. */
private const val VEIL = 0.22f

/** The veil over a strip that cannot be blurred, darker because it is sharp. */
private const val FLAT_VEIL = 0.45f
