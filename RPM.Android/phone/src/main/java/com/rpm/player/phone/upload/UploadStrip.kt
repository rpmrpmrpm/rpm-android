package com.rpm.player.phone.upload

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rpm.player.core.R
import com.rpm.player.phone.PhoneApplication
import com.rpm.player.phone.design.Backdrop
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.chromeGlass
import com.rpm.player.phone.design.display
import com.rpm.player.phone.design.icon
import com.rpm.player.phone.player.OnceTicker
import com.rpm.player.phone.shell.ABOVE_ROW
import com.rpm.player.phone.shell.BAND_LIT
import com.rpm.player.phone.shell.BAR
import com.rpm.player.phone.shell.ROW
import com.rpm.player.phone.shell.STRIP
import com.rpm.player.phone.shell.drawBand
import kotlinx.coroutines.delay

/** The colour of the strip's band and of the ring, or null for no band. */
private class BandInk(val color: Color, val lit: Float, val glows: Boolean) {
    companion object {
        fun of(band: StripFace.Band): BandInk? = when (band) {
            StripFace.Band.None -> null
            StripFace.Band.Cyan, StripFace.Band.Full -> BandInk(Ink.cyan, BAND_LIT, glows = true)
            StripFace.Band.Paused -> BandInk(Color.White, 0.40f, glows = false)
            StripFace.Band.Waiting -> BandInk(Ink.cyan, 0.45f, glows = false)
            StripFace.Band.Red -> BandInk(Ink.red, BAND_LIT, glows = true)
        }
    }
}

/**
 * The upload from this phone on the chrome, while nothing plays: the mini player's capsule with the upload's sleeve, two
 * lines and one key, and its progress as the mini player's band. [StripFace] decides every part. A tap opens the upload
 * sheet. While music plays the mini player keeps its place, and [UploadRing] stands above it instead. The iPhone's
 * `UploadStrip`.
 */
@Composable
internal fun UploadStrip(centre: UploadCentre, backdrop: Backdrop, onOpen: () -> Unit) {
    val face = centre.face(rememberWords()) ?: return
    LeaveWhenDone(centre, face)
    Column(
        Modifier
            .fillMaxWidth()
            .height(STRIP)
            .chromeGlass(backdrop, RoundedCornerShape(percent = 50))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onOpen)
            .padding(top = ABOVE_ROW),
    ) {
        Row(
            Modifier.height(ROW).padding(start = 15.dp, end = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StripSleeve(face.sleeve, ROW)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                OnceTicker(face.line1, display(14f).copy(color = Color.White))
                OnceTicker(face.line2, display(11f).copy(color = Ink.white(0x88)))
            }
            StripKey(face.key) {
                when (face.key) {
                    StripFace.Key.Pause -> centre.pause()
                    StripFace.Key.Play -> centre.resume()
                    StripFace.Key.Open -> onOpen()
                    StripFace.Key.Dismiss -> centre.endPick()
                }
            }
        }
        Spacer(Modifier.height(STRIP - ABOVE_ROW - ROW - BAR))
        BandInk.of(face.band)?.let { ink ->
            Canvas(Modifier.fillMaxWidth().height(BAR).padding(horizontal = STRIP / 2)) {
                drawBand(size.width * face.fraction.toFloat(), ink.color, ink.lit, ink.glows)
            }
        }
    }
}

/** A pick that finished without problems ends by itself after [StripFace.LEAVE_AFTER_MS]. The wait starts again when the
 * face changes, and the state is read again after it, so a new pick that started meanwhile is not ended. */
@Composable
private fun LeaveWhenDone(centre: UploadCentre, face: StripFace) {
    LaunchedEffect(centre, face) {
        if (!StripFace.leavesBySelf(centre.snapshot)) return@LaunchedEffect
        delay(StripFace.LEAVE_AFTER_MS)
        if (StripFace.leavesBySelf(centre.snapshot)) centre.endPick()
    }
}

@Composable
private fun StripKey(key: StripFace.Key, onClick: () -> Unit) {
    val (glyph, label) = when (key) {
        StripFace.Key.Pause -> Glyph.pause to R.string.CloudChip_Pause
        StripFace.Key.Play -> Glyph.play to R.string.CloudChip_Resume
        StripFace.Key.Open -> Glyph.into to R.string.CloudChip_Title
        StripFace.Key.Dismiss -> Glyph.close to R.string.About_Close
    }
    val said = stringResource(label)
    Box(
        Modifier
            .size(40.dp)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = said },
        contentAlignment = Alignment.Center,
    ) { BasicText(glyph, style = icon(15f).copy(color = Ink.white(0xB8))) }
}

/** The strip's sleeve: the cover of the track in progress, or the glyph of the state. */
@Composable
private fun StripSleeve(sleeve: StripFace.Sleeve, edge: Dp) {
    val library = (LocalContext.current.applicationContext as PhoneApplication).uploads.music.library
    val pixels = with(LocalDensity.current) { edge.roundToPx() }
    var cover by remember { mutableStateOf<Bitmap?>(null) }
    // When the cover on the sleeve was put there, for StripFace.COVER_HOLD_MS.
    val shownAt = remember { arrayOfNulls<Long>(1) }
    LaunchedEffect(sleeve) {
        if (sleeve !is StripFace.Sleeve.Cover) {
            cover = null
            shownAt[0] = null
            return@LaunchedEffect
        }
        // The cover on the sleeve stays until the next one is read. A sleeve that changes again before then ends this
        // wait, so only the newest cover is shown.
        delay(StripFace.coverWait(shownAt[0], SystemClock.elapsedRealtime()))
        cover = phoneCover(library, sleeve.trackId, pixels)
        shownAt[0] = SystemClock.elapsedRealtime()
    }
    when (sleeve) {
        is StripFace.Sleeve.Cover -> PhoneSleeve(cover, edge)
        StripFace.Sleeve.Upload -> PhoneSleeve(null, edge, Glyph.upload, ink = Ink.white(0xB8))
        StripFace.Sleeve.Pause -> PhoneSleeve(null, edge, Glyph.pause, ink = Ink.white(0xB8))
        StripFace.Sleeve.Wifi -> PhoneSleeve(null, edge, Glyph.wifi, ink = Ink.white(0xB8))
        StripFace.Sleeve.Warning -> PhoneSleeve(null, edge, Glyph.warning, ink = Ink.red)
        StripFace.Sleeve.Check -> PhoneSleeve(null, edge, Glyph.check, ink = Ink.cyan)
    }
}

/** The ring key's diameter, and the gap between it and the mini player under it. */
internal val RING_EDGE = 48.dp
internal val RING_GAP = 8.dp
private val RING_LINE = 2.5.dp

/**
 * The upload while music plays: a round glass key above the mini player's right end, with the strip's progress as a ring
 * around the upload glyph. A tap opens the upload sheet. The iPhone's `UploadRing`.
 */
@Composable
internal fun UploadRing(centre: UploadCentre, backdrop: Backdrop, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val face = centre.face(rememberWords()) ?: return
    LeaveWhenDone(centre, face)
    val red = face.band == StripFace.Band.Red
    Box(
        modifier
            .size(RING_EDGE)
            .chromeGlass(backdrop, CircleShape)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onOpen)
            .semantics { contentDescription = face.line1 },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize().padding(5.dp)) {
            val ink = BandInk.of(face.band)
            drawRing(Ink.white(0x24), 1f, RING_LINE)
            if (ink != null) {
                val through = face.fraction.toFloat()
                if (ink.glows) drawRing(ink.color.copy(alpha = 0.2f), through, RING_LINE + 4.dp, RING_LINE)
                drawRing(ink.color.copy(alpha = ink.lit), through, RING_LINE)
            }
        }
        BasicText(if (red) Glyph.warning else Glyph.upload, style = icon(16f).copy(color = if (red) Ink.red else Ink.white(0xD0)))
    }
}

/** A ring from the top, clockwise, for [through] of the way round. [track] is the line the ring keeps inside the box
 * with, so a wider line drawn under it has the same middle. */
internal fun DrawScope.drawRing(color: Color, through: Float, line: Dp, track: Dp = line) {
    if (through <= 0f) return
    val inset = track.toPx() / 2
    drawArc(
        color, -90f, 360f * through.coerceAtMost(1f), useCenter = false,
        topLeft = Offset(inset, inset), size = Size(size.width - 2 * inset, size.height - 2 * inset),
        style = Stroke(line.toPx(), cap = StrokeCap.Round),
    )
}
