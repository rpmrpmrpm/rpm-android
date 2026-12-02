package com.rpm.player.phone.downloads

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.semantics.Role
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rpm.player.core.R
import com.rpm.player.core.downloads.AlbumDownloads.Standing
import com.rpm.player.core.downloads.TrackDownload
import com.rpm.player.core.downloads.TrackDownloadMark
import com.rpm.player.core.radio.RadioStation
import com.rpm.player.phone.design.GlassButton
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.icon
import com.rpm.player.phone.ui.LocalPlayingNow
import com.rpm.player.phone.ui.PlayingBars

/**
 * What the download key on a record's page or a playlist's page needs, as the iPhone's `DownloadKey`
 * (RPMUI/DownloadKey.swift): where the album or the list stands on this phone, and the two things the person can do.
 *
 * The page is handed null on a borrowed shelf, rather than a key that does nothing: a download is signed as the
 * account's own track, and another person's record is not one.
 */
class DownloadKey(
    /** Where the album stands on the phone, or null when nobody asked for it. */
    val standing: Standing?,
    val onDownload: () -> Unit,
    val onRemove: () -> Unit,
    /** Whether the key is on a playlist's page. Only the questions before a stop or a removal differ: they name a
     * playlist and not an album. */
    val isPlaylist: Boolean = false,
    /** Where one of the page's songs stands on the phone, by its id: what the mark at the end of its row is made from
     * ([RowDownloadMark]). Read in the mark itself, so only the marks recompose while a song arrives, not the page. */
    val track: (String) -> TrackDownload = { TrackDownload.Absent },
    /** Whether one of the page's songs was downloaded on its own, by its id
     * ([com.rpm.player.core.downloads.DownloadBook.songKey]): its row then
     * shows that download's progress where the page itself was not asked for. Read in the mark, as [track] is. */
    val alone: (String) -> Boolean = { false },
)

/**
 * The key itself, the size of the shuffle key beside it (the iPhone's `DownloadButton`). It has five faces: an arrow
 * to download; a turning arc while the store prepares the chosen rate; a ring that fills while downloading; a tick
 * when every track is on the phone; a warning when some tracks could not be downloaded, which tries again. Removing
 * asks first, because a removed album has to be downloaded again to play offline.
 */
@Composable
fun DownloadButton(key: DownloadKey, modifier: Modifier = Modifier, bare: Boolean = false) {
    var asking by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val standing = key.standing
    val label = when (standing) {
        null -> stringResource(R.string.Rpm_Download_Download)
        is Standing.Downloading -> if (standing.preparing) {
            stringResource(R.string.Rpm_Download_Preparing, standing.have.toString(), standing.of.toString())
        } else {
            stringResource(R.string.Rpm_Download_Progress, standing.have.toString(), standing.of.toString())
        }
        Standing.OnPhone -> stringResource(R.string.Rpm_Download_OnPhone)
        is Standing.Stuck -> stringResource(R.string.Rpm_Download_Stuck)
    }

    val press = {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        when (standing) {
            null, is Standing.Stuck -> key.onDownload()
            is Standing.Downloading, Standing.OnPhone -> asking = true
        }
    }
    val face: @Composable (Color) -> Unit = { ink ->
        when (standing) {
            null -> BasicText(Glyph.download, style = icon(17f).copy(color = ink))
            is Standing.Downloading -> Ring(standing.fraction.toFloat(), standing.preparing)
            Standing.OnPhone -> BasicText(Glyph.downloaded, style = icon(17f).copy(color = ink))
            is Standing.Stuck -> BasicText(Glyph.stuck, style = icon(17f).copy(color = Ink.white(0xB3)))
        }
    }

    if (bare) {
        // Its mark alone, in a box as tall as the Play key beside it, which is the part that answers a tap.
        Box(
            modifier
                .size(56.dp, 50.dp)
                .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = press)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) { face(Ink.white(0xF0)) }
    } else {
        GlassButton(
            onClick = press,
            modifier = modifier.width(56.dp).semantics { contentDescription = label },
            stretches = false,
            height = 50.dp,
            radius = 14.dp,
            inset = 0.dp,
        ) { style -> face(style.color) }
    }

    if (asking) {
        val stopping = standing is Standing.Downloading
        val question = when {
            stopping && key.isPlaylist -> R.string.Rpm_Download_StopPlaylistQuestion
            stopping -> R.string.Rpm_Download_StopQuestion
            key.isPlaylist -> R.string.Phone_Download_RemovePlaylistQuestion
            else -> R.string.Phone_Download_RemoveQuestion
        }
        ConfirmSheet(
            question = stringResource(question),
            action = stringResource(if (stopping) R.string.Rpm_Download_Stop else R.string.Rpm_Download_Remove),
            onConfirm = {
                asking = false
                key.onRemove()
            },
            onDismiss = { asking = false },
        )
    }
}

/**
 * The ring of a download under way, 20 points, with a stop mark in its middle like the system's download rings. While
 * nothing transfers yet there is no progress to show, so a quarter arc turns instead, like the system's waiting
 * download. The turn is read in the draw, so it redraws the ring and recomposes nothing.
 */
@Composable
private fun Ring(fraction: Float, preparing: Boolean) {
    val shown by animateFloatAsState(fraction.coerceIn(0.03f, 1f), tween(300, easing = FastOutSlowInEasing), label = "download ring")
    val turn = if (preparing) {
        rememberInfiniteTransition(label = "preparing").animateFloat(
            0f,
            360f,
            infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart),
            label = "preparing turn",
        )
    } else {
        null
    }
    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(20.dp)) {
            val line = 2.5.dp.toPx()
            val inset = line / 2
            val arc = Size(size.width - line, size.height - line)
            drawCircle(Ink.white(0x33), radius = size.minDimension / 2 - inset, style = Stroke(line))
            if (turn != null) {
                rotate(turn.value) {
                    drawArc(Color.White, -90f, 90f, false, Offset(inset, inset), arc, style = Stroke(line, cap = StrokeCap.Round))
                }
            } else {
                drawArc(Color.White, -90f, 360f * shown, false, Offset(inset, inset), arc, style = Stroke(line, cap = StrokeCap.Round))
            }
            val mark = 6.dp.toPx()
            drawRoundRect(
                Color.White,
                topLeft = Offset((size.width - mark) / 2, (size.height - mark) / 2),
                size = Size(mark, mark),
                cornerRadius = CornerRadius(1.5.dp.toPx()),
            )
        }
    }
}

/** The side of a row's download mark: about the size of the length's figures beside it. */
private val ROW_MARK = 11.dp

/**
 * The slot in the margin at the start of a song's row, where the playing mark is: the playing bars ([PlayingBars]) on
 * the song that plays; on any other song its download mark ([RowDownloadMark]); else nothing. Never both.
 *
 * The slot is [MARK_ROOM] wide whatever it shows, so a mark that comes, goes or changes never moves the number or the
 * title. Every row that has one stands it [MARK_EDGE] from the left edge, as far as the row's end is from the right,
 * with [MARK_GAP] after it, so the bars are on one line on every page: a record, a playlist, the collection's song
 * lists, search, the tuner's list, Quick selection and the queue.
 */
@Composable
fun RowMarkSlot(playing: Boolean, key: DownloadKey?, rpmId: String, tall: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.width(MARK_ROOM).height(tall).wrapContentWidth(Alignment.CenterHorizontally, unbounded = true),
        contentAlignment = Alignment.Center,
    ) {
        if (playing) PlayingBars() else RowDownloadMark(key, rpmId)
    }
}

/** The width of a row's mark slot: the playing bars' (the download marks are a little narrower). */
val MARK_ROOM = 12.dp

/** How far a row's mark slot stands from the left edge: as far as the row's end stands from the right. */
val MARK_EDGE = 20.dp

/** The space between a row's mark slot and what follows it. */
val MARK_GAP = 14.dp

/**
 * The download marks of songs shown outside a record's or a playlist's page: search, the collection's song lists,
 * Quick selection and an artist's popular songs ([DownloadsHere.songs]). No page stands behind those rows, so a song is
 * marked only when it is on the phone, or while it comes when it was downloaded on its own from the song menu. Null on a
 * borrowed shelf, where no song is the account's own.
 */
val LocalSongDownloads = compositionLocalOf<DownloadKey?> { null }

/**
 * The mark slot of a song's row that is not on a record's or a playlist's page: the playing bars while the song plays
 * ([LocalPlayingNow]), else the tick when it is on the phone ([LocalSongDownloads]). It reads both itself, so a change
 * of track recomposes the slot and not the row.
 */
@Composable
fun SongMarkSlot(rpmId: String, tall: Dp, modifier: Modifier = Modifier) {
    val playing = LocalPlayingNow.current.value.song == rpmId
    RowMarkSlot(playing, LocalSongDownloads.current, rpmId, tall, modifier)
}

/** The mark slot of a station's row: the playing bars while the station plays ([LocalPlayingNow]), else nothing. */
@Composable
fun StationMarkSlot(station: RadioStation, tall: Dp, modifier: Modifier = Modifier) {
    val tuned = LocalPlayingNow.current.value.station
    RowMarkSlot(tuned != null && station.answersTo(tuned), null, "", tall, modifier)
}

/**
 * The small mark in a song's row on a record's page or a playlist's page (the iPhone's `RowDownloadMark`): what the
 * page's download key cannot say about one song. [TrackDownloadMark.of] decides which mark a row shows. It stands in
 * the row's mark slot ([RowMarkSlot]), and only while the song is not the one playing.
 *
 * Nothing is drawn where there is no key (a borrowed shelf, the queue) or no mark. The song's state
 * is read here and not in the row, so a song that moves on recomposes this mark alone.
 */
@Composable
fun RowDownloadMark(key: DownloadKey?, rpmId: String, modifier: Modifier = Modifier) {
    key ?: return
    val mark = TrackDownloadMark.of(key.standing, { key.alone(rpmId) }) { key.track(rpmId) } ?: return
    val label = stringResource(
        when (mark) {
            TrackDownloadMark.Waiting -> R.string.Cloud_StateQueued
            TrackDownloadMark.Preparing -> R.string.Rpm_Downloads_Preparing
            is TrackDownloadMark.Arriving -> R.string.CloudChip_StageRestoring
            TrackDownloadMark.Done -> R.string.Rpm_Download_OnPhone
            TrackDownloadMark.Stuck -> R.string.CloudChip_StageFailedRestore
        },
    )
    Box(
        modifier
            .semantics {
                contentDescription = label
                // How much of a song that is arriving has come, which TalkBack reads as a percentage.
                if (mark is TrackDownloadMark.Arriving) {
                    progressBarRangeInfo = ProgressBarRangeInfo(mark.fraction.toFloat().coerceIn(0f, 1f), 0f..1f)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        when (mark) {
            TrackDownloadMark.Waiting -> Canvas(Modifier.size(ROW_MARK)) {
                val line = 1.2.dp.toPx()
                drawCircle(Ink.white(0x55), radius = size.minDimension / 2 - line / 2, style = Stroke(line))
            }
            TrackDownloadMark.Preparing -> SmallRing(null)
            is TrackDownloadMark.Arriving -> SmallRing(mark.fraction.toFloat())
            TrackDownloadMark.Done -> BasicText(Glyph.downloaded, style = icon(11f).copy(color = Ink.white(0x77)))
            TrackDownloadMark.Stuck -> BasicText(Glyph.stuck, style = icon(11f).copy(color = Ink.white(0xB3)))
        }
    }
}

/**
 * A row's ring: it fills with [fraction] as a song arrives, or with null a quarter arc turns while the store prepares
 * the song, as on the key. The turn is read in the draw, so it redraws the ring and recomposes nothing.
 */
@Composable
private fun SmallRing(fraction: Float?) {
    val shown by animateFloatAsState((fraction ?: 0f).coerceIn(0.03f, 1f), tween(300, easing = FastOutSlowInEasing), label = "row ring")
    val turn = if (fraction == null) {
        rememberInfiniteTransition(label = "row preparing").animateFloat(
            0f,
            360f,
            infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart),
            label = "row preparing turn",
        )
    } else {
        null
    }
    Canvas(Modifier.size(ROW_MARK)) {
        val line = 1.5.dp.toPx()
        val inset = line / 2
        val arc = Size(size.width - line, size.height - line)
        drawCircle(Ink.white(0x33), radius = size.minDimension / 2 - inset, style = Stroke(line))
        if (turn != null) {
            rotate(turn.value) {
                drawArc(Ink.white(0xB3), -90f, 90f, false, Offset(inset, inset), arc, style = Stroke(line, cap = StrokeCap.Round))
            }
        } else {
            drawArc(Ink.white(0xB3), -90f, 360f * shown, false, Offset(inset, inset), arc, style = Stroke(line, cap = StrokeCap.Round))
        }
    }
}
