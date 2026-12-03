package com.rpm.player.phone.profile

import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.withFrameNanos
import com.rpm.player.core.R
import com.rpm.player.core.cloud.ProfileBadges
import com.rpm.player.phone.design.GlassButton
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.Weight
import com.rpm.player.phone.design.display
import com.rpm.player.phone.design.displayBold
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * The celebration for a badge the reader's collection has just unlocked. It is the iPhone's `BadgeUnlocked`
 * (RPMUI/BadgeUnlocked.swift), and it draws the gold medal of the website's Groove page (rpm-server, site/src/devices.js,
 * the grBadges stop) without 3D: change all three together.
 *
 * Over the dimmed screen a gold medal on a ribbon in the badge's colour drops in, spinning, with a record turning in its
 * face. As it lands, hearts, stars and dots burst out round it and a ring of light spreads. Then it sways from side to
 * side, turns all the way round now and then, and points of light twinkle round it ([SupporterSparkles]). Under it come
 * the title, the badge's name on its pill ([BadgePill]), how many more badges came with it, a line, and two keys.
 *
 * The medal turns in 3D by turning its layers round their upright axis ([graphicsLayer] rotationY). A darker disc behind
 * the face moves the other way as it turns, so the coin seems to have a thick edge. Past a quarter turn the back shows:
 * plain gold with a star.
 *
 * With animations turned off on the phone (the animator duration scale is 0), everything shows at once, at rest.
 *
 * @param fresh the badges the server has just taken, oldest first. The one shown is [featured].
 * @param colour the badge colour of the reader's page (`#RRGGBB`, or empty for the first colour).
 * @param onWear the key Wear it: shows the badge under the reader's name. The card closes.
 * @param onClose the key Nice!, and Back.
 */
@Composable
internal fun BadgeUnlocked(fresh: List<String>, colour: String, onWear: (String) -> Unit, onClose: () -> Unit) {
    val badgeId = featured(fresh) ?: return
    val badge = ProfileBadges.byId(badgeId) ?: return
    val more = fresh.count { ProfileBadges.byId(it) != null } - 1
    val context = LocalContext.current
    val still = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val seconds = remember { mutableFloatStateOf(if (still) AT_REST else 0f) }
    if (!still) {
        LaunchedEffect(Unit) {
            val start = withFrameNanos { it }
            while (true) withFrameNanos { seconds.floatValue = (it - start) / 1_000_000_000f }
        }
        val haptics = LocalHapticFeedback.current
        LaunchedEffect(Unit) {
            delay((LANDS * 1000).toLong())
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
    BackHandler(onBack = onClose)
    val t by seconds
    val ribbon = badgeColour(colour)

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = part(t, 0f, 0.25f) }
            .background(Color.Black.copy(alpha = 0.9f))
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(horizontal = 28.dp).widthIn(max = 360.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(230.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.requiredSize(380.dp)) { burst(t, ribbon) }
                Medal(t, ribbon, Modifier.size(190.dp))
                // Over the medal, from its middle, as on a supporter's photo.
                if (t > LANDS) Box(Modifier.graphicsLayer { alpha = part(t, LANDS, LANDS + 0.6f) }) { SupporterSparkles(150.dp) }
            }
            BasicText(
                stringResource(R.string.BadgeUnlocked_Title),
                Modifier.fillMaxWidth().graphicsLayer {
                    val k = part(t, 0.5f, 0.85f)
                    alpha = k
                    translationY = (1 - outCubic(k)) * 12.dp.toPx()
                },
                style = displayBold(24f).copy(color = Color.White, textAlign = TextAlign.Center),
            )
            BadgePill(
                badge,
                colour,
                Modifier.graphicsLayer {
                    val k = outBack(part(t, 0.8f, 1.2f))
                    scaleX = k
                    scaleY = k
                    alpha = part(t, 0.8f, 0.9f)
                },
                size = 20f,
            )
            val later = Modifier.graphicsLayer { alpha = part(t, 1.15f, 1.5f) }
            if (more > 0) {
                BasicText(
                    if (more == 1) stringResource(R.string.BadgeUnlocked_MoreOne)
                    else stringResource(R.string.BadgeUnlocked_More, more.toString()),
                    later,
                    style = display(14f).copy(color = Ink.gold, textAlign = TextAlign.Center),
                )
            }
            BasicText(
                stringResource(R.string.BadgeUnlocked_Body),
                later.fillMaxWidth(),
                style = display(15f).copy(color = Ink.white(0xCC), textAlign = TextAlign.Center),
            )
            Column(later.padding(top = 6.dp).widthIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton(onClick = { onWear(badgeId) }, weight = Weight.Primary) { style ->
                    BasicText(stringResource(R.string.BadgeUnlocked_Wear), style = style.copy(textAlign = TextAlign.Center))
                }
                GlassButton(onClick = onClose) { style ->
                    BasicText(stringResource(R.string.BadgeUnlocked_Close), style = style.copy(textAlign = TextAlign.Center))
                }
            }
        }
    }
}

/**
 * The badge to celebrate when several come at once: the largest collection-size badge among them, as it says the most,
 * or else the first of them in [ProfileBadges.all]'s order. Null when none is known. The iPhone's `BadgeUnlocked.featured`.
 */
internal fun featured(fresh: List<String>): String? =
    fresh.filter { it in SIZE_BADGES }.maxByOrNull { SIZE_BADGES.indexOf(it) }
        ?: ProfileBadges.all.firstOrNull { it.id in fresh }?.id

/** The badges for the size of the collection, smallest first. */
private val SIZE_BADGES = listOf("first-spin", "crate-digger", "record-collector", "music-connoisseur", "living-archive",
    "museum-curator", "ten-thousand")

/** When the medal lands, in seconds from the start: the burst, the haptic tick and the sparkles start then. */
private const val LANDS = 0.7f

/** A moment when everything has come in and the burst is over: where the card rests with animations off. */
private const val AT_REST = 3.2f

/** One round of the medal's sway; near its end the medal turns all the way round. */
private const val ROUND = 6.5f

/**
 * The medal's turn round its upright axis at [t], in degrees: two whole turns slowing to a stop as it drops in, then a
 * slow sway, and once a round a whole turn.
 */
private fun turnAt(t: Float): Float {
    if (t < LANDS) return 720f * (1 - outCubic(part(t, 0f, LANDS)))
    val after = t - LANDS
    val sway = 24f * sin(after * 0.8f) * smooth(part(after, 0f, 0.8f))
    val round = after % ROUND
    return sway + 360f * inOutCubic(part(round, ROUND - 1.5f, ROUND - 0.3f))
}

/** The medal: the ribbon, the coin's edge and the coin's face, each turned the same way. */
@Composable
private fun Medal(t: Float, ribbon: Color, modifier: Modifier) {
    val turn = turnAt(t)
    val radians = turn * PI.toFloat() / 180f
    Box(
        modifier.graphicsLayer {
            val k = part(t, 0f, LANDS)
            val grow = 0.35f + 0.65f * outBack(k)
            scaleX = grow
            scaleY = grow
            translationY = (1 - outCubic(k)) * -size.height * 0.8f + sin(t * 0.9f) * 3.dp.toPx() * part(t, LANDS, LANDS + 1f)
            alpha = part(t, 0f, 0.15f)
        },
    ) {
        val turned = Modifier.fillMaxSize().graphicsLayer {
            rotationY = turn
            cameraDistance = 14f * density
        }
        Canvas(turned) { drawRibbon(ribbon) }
        Canvas(turned.graphicsLayer { translationX = -sin(radians) * 5.dp.toPx() }) { drawCoinEdge() }
        Canvas(turned) { drawCoinFace(t, back = cos(radians) < 0f) }
    }
}

/** Where the coin is in the medal's box: its middle and its radius. The ribbon hangs from under it. */
private fun DrawScope.coin(): Pair<Offset, Float> {
    val r = size.minDimension * 0.36f
    return Offset(size.width / 2, size.height * 0.4f) to r
}

/** Two tails of ribbon hanging from behind the coin, spreading apart, each cut in a V at its foot. */
private fun DrawScope.drawRibbon(colour: Color) {
    val (c, r) = coin()
    val light = lerp(colour, Color.White, 0.35f)
    val dark = lerp(colour, Color.Black, 0.3f)
    for (side in listOf(-1f, 1f)) {
        val half = r * 0.2f
        val topX = c.x + side * r * 0.24f
        val topY = c.y + r * 0.5f
        val footX = c.x + side * r * 0.62f
        val footY = size.height * 0.97f
        val tail = Path().apply {
            moveTo(topX - half, topY)
            lineTo(topX + half, topY)
            lineTo(footX + half, footY)
            lineTo(footX, footY - r * 0.16f)
            lineTo(footX - half, footY)
            close()
        }
        drawPath(tail, Brush.horizontalGradient(listOf(dark, light, colour, dark), startX = footX - half * 1.4f, endX = footX + half * 1.4f))
    }
}

/** The coin's edge: a darker gold disc behind the face, seen beside it while the coin is turned. */
private fun DrawScope.drawCoinEdge() {
    val (c, r) = coin()
    drawCircle(Brush.verticalGradient(listOf(Color(0xFFB07A16), Color(0xFF7A4E0C)), startY = c.y - r, endY = c.y + r), r, c)
}

/**
 * The coin's face: polished gold lit from the top left, a raised rim, and a record set in it, turning, with the app's
 * label. A band of light sweeps across it now and then. The back is plain gold with a star.
 */
private fun DrawScope.drawCoinFace(t: Float, back: Boolean) {
    val (c, r) = coin()
    drawCircle(
        Brush.radialGradient(
            0f to Color(0xFFFFF1B0), 0.45f to Color(0xFFF5C542), 0.8f to Color(0xFFD99A1E), 1f to Color(0xFF9A6410),
            center = c + Offset(-0.3f * r, -0.35f * r), radius = r * 1.5f,
        ),
        r, c,
    )
    drawCircle(
        Brush.linearGradient(listOf(Color(0xFFFFE9A0), Color(0xFFB07A16)), start = c - Offset(r, r), end = c + Offset(r, r)),
        r * 0.96f, c, style = Stroke(r * 0.08f),
    )
    drawCircle(Color(0x66A0680F), r * 0.84f, c, style = Stroke(r * 0.02f))
    if (back) {
        drawPath(star(c, r * 0.42f), Brush.linearGradient(listOf(Color(0xFFFFE29A), Color(0xFFC08A1A)), start = c - Offset(r, r) * 0.4f, end = c + Offset(r, r) * 0.4f))
    } else {
        // The record, turning at 33 1/3 a minute.
        val rec = r * 0.6f
        drawCircle(Color(0xFF121316), rec, c)
        for (i in 0 until 9) drawCircle(Color.White.copy(alpha = 0.05f + 0.03f * (i % 2)), rec * (0.42f + i * 0.065f), c, style = Stroke(1f))
        drawCircle(Brush.radialGradient(listOf(Color(0xFFEFAF12), Color(0xFFD2310E)), center = c, radius = rec * 0.36f), rec * 0.36f, c)
        rotate(t * 200f, c) {
            drawRect(Color.White.copy(alpha = 0.85f), c + Offset(-rec * 0.2f, -rec * 0.03f), Size(rec * 0.16f, rec * 0.06f))
        }
        drawCircle(Color(0xFF121316), rec * 0.04f, c)
    }
    // The light sweeping across, every few seconds once the medal has landed.
    val sweep = part((t - LANDS) % 3.4f, 0.2f, 0.9f)
    if (t > LANDS && sweep > 0f && sweep < 1f) {
        clipPath(Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }) {
            rotate(25f, c) {
                val x = c.x + (sweep * 3.2f - 1.6f) * r
                drawRect(
                    Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.45f), Color.Transparent), startX = x - r * 0.25f, endX = x + r * 0.25f),
                    Offset(x - r * 0.25f, c.y - r * 2), Size(r * 0.5f, r * 4), blendMode = BlendMode.Plus,
                )
            }
        }
    }
}

/**
 * What bursts out as the medal lands: a ring of light spreading and fading, and hearts, stars and dots flying out on
 * every side, falling a little, each popping in and out. In red, gold, blue and the badge's colour.
 */
private fun DrawScope.burst(t: Float, badge: Color) {
    val c = Offset(size.width / 2, size.height / 2 - 18.dp.toPx())
    val ring = part(t, LANDS, LANDS + 0.9f)
    if (ring > 0f && ring < 1f) {
        drawCircle(Ink.gold.copy(alpha = 0.55f * (1 - ring)), 40.dp.toPx() + outCubic(ring) * 130.dp.toPx(), c, style = Stroke(4.dp.toPx() * (1 - ring)))
    }
    val colours = listOf(Color(0xFFFF2E57), Ink.gold, Color(0xFF2D8CFF), badge)
    for (i in 0 until PIECES) {
        val a = part(t, LANDS + i * 0.012f, LANDS + 1.5f + i * 0.03f)
        if (a <= 0f || a >= 1f) continue
        val angle = i * 2 * PI.toFloat() / PIECES + noise(i, 1) * 0.4f
        val reach = (60.dp.toPx() + outCubic(a) * 110.dp.toPx()) * (0.75f + 0.35f * noise(i, 2))
        val at = c + Offset(cos(angle) * reach, sin(angle) * reach * 0.85f + a * a * 40.dp.toPx())
        val grow = popInOut(a) * (7.dp.toPx() + 5.dp.toPx() * noise(i, 3))
        val colour = colours[i % colours.size]
        rotate(noise(i, 4) * 60f - 30f + a * 90f * (if (i % 2 == 0) 1 else -1), at) {
            when (i % 3) {
                0 -> drawPath(heart(at, grow), colour)
                1 -> drawPath(star(at, grow), colour)
                else -> drawCircle(colour, grow * 0.45f, at)
            }
        }
    }
}

/** How many pieces burst out. */
private const val PIECES = 18

/** A five-pointed star round [c], [r] to its points. */
private fun star(c: Offset, r: Float) = Path().apply {
    for (k in 0 until 10) {
        val reach = if (k % 2 == 0) r else r * 0.45f
        val a = -PI.toFloat() / 2 + k * PI.toFloat() / 5
        val p = c + Offset(cos(a) * reach, sin(a) * reach)
        if (k == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
    }
    close()
}

/** A heart round [c], about 2 [r] across. */
private fun heart(c: Offset, r: Float) = Path().apply {
    moveTo(c.x, c.y + r * 0.9f)
    cubicTo(c.x - r * 1.3f, c.y + r * 0.1f, c.x - r * 0.9f, c.y - r * 1.0f, c.x, c.y - r * 0.4f)
    cubicTo(c.x + r * 0.9f, c.y - r * 1.0f, c.x + r * 1.3f, c.y + r * 0.1f, c.x, c.y + r * 0.9f)
    close()
}

private fun part(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)
private fun smooth(x: Float) = x * x * (3 - 2 * x)
private fun outCubic(x: Float) = 1 - (1 - x) * (1 - x) * (1 - x)
private fun inOutCubic(x: Float) = if (x < 0.5f) 4 * x * x * x else 1 - (-2 * x + 2).let { it * it * it } / 2
private fun outBack(x: Float): Float {
    val c = 1.3f
    val m = x - 1
    return 1 + (c + 1) * m * m * m + c * m * m
}

/** Pops in over the first fifth of [a] and shrinks away over its last third. */
private fun popInOut(a: Float) = outBack(part(a, 0f, 0.2f)) * (1 - smooth(part(a, 0.66f, 1f)))

/** The same number from 0 to 1 for the same [i] and [k] on every frame. */
private fun noise(i: Int, k: Int): Float {
    val x = sin(i * 127.1f + k * 311.7f) * 43758.547f
    return x - floor(x)
}
