package com.rpm.player.phone.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rpm.player.core.R
import com.rpm.player.core.downloads.TrackDownloadMark
import com.rpm.player.core.radio.RadioStation
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.icon
import com.rpm.player.phone.ui.LocalPlayingNow
import com.rpm.player.phone.ui.PLAYING_BARS_TALL
import com.rpm.player.phone.ui.PlayingBars

/**
 * The marks drawn over the cover of a row that has one (search, Quick selection, an artist's popular songs, a
 * playlist's songs), where the other rows have a slot in front ([RowMarkSlot]):
 * - while the song or the station plays, the playing bars in a dark circle in the middle of the cover
 *   ([CoverPlayingMark]);
 * - else, on a song with a download mark, that mark in a small dark circle on the cover's bottom right corner
 *   ([CoverDownloadBadge]): the tick while the song is on the phone, the ring while it arrives.
 *
 * Never both. The rest of the cover is left as it is. A playlist's rows pass no [key]: their download marks stand at
 * the row's end, before the length, as on a record's page. Give it [Modifier.matchParentSize] in a box that holds the
 * cover, and the cover's side as [edge].
 */
@Composable
fun CoverMarks(playing: Boolean, key: DownloadKey?, rpmId: String, edge: Dp, modifier: Modifier = Modifier) {
    Box(modifier) {
        if (playing) {
            CoverPlayingMark(edge, Modifier.align(Alignment.Center))
        } else if (key != null && rpmId.isNotEmpty()) {
            CoverDownloadBadge(key, rpmId, Modifier.align(Alignment.BottomEnd).padding(BADGE_INSET))
        }
    }
}

/**
 * The cover marks of a song's row ([CoverMarks]): the bars while the song plays ([LocalPlayingNow]), else its tick
 * while it is on the phone ([LocalSongDownloads]). It reads both itself, so a change of track recomposes the marks and
 * not the row.
 */
@Composable
fun SongCoverMarks(rpmId: String, edge: Dp, modifier: Modifier = Modifier) {
    val playing = LocalPlayingNow.current.value.song == rpmId
    CoverMarks(playing, LocalSongDownloads.current, rpmId, edge, modifier)
}

/** The cover mark of a station's row: the bars while the station plays ([LocalPlayingNow]), else nothing. */
@Composable
fun StationCoverMark(station: RadioStation, edge: Dp, modifier: Modifier = Modifier) {
    val tuned = LocalPlayingNow.current.value.station
    CoverMarks(tuned != null && station.answersTo(tuned), null, "", edge, modifier)
}

/**
 * The playing bars in the middle of a cover of side [edge], in a circle of black at 40 % ([COVER_DIM]) that is
 * [PLAYING_SHARE] of the cover's side. The bars take [BARS_SHARE] of the circle's height, so a ring of the circle
 * shows around them. They bob and hold still as the bars do everywhere else.
 */
@Composable
fun CoverPlayingMark(edge: Dp, modifier: Modifier = Modifier) {
    val circle = edge * PLAYING_SHARE
    Box(modifier.size(circle).background(COVER_DIM, CircleShape), contentAlignment = Alignment.Center) {
        PlayingBars(Modifier.scale(circle * BARS_SHARE / PLAYING_BARS_TALL))
    }
}

/**
 * A song's download mark as a badge on its cover's corner: a small dark circle ([BADGE_DIM]) with the tick while the
 * song is on the phone, or the row's own mark while it waits, arrives or is stuck ([RowDownloadMark], which decides
 * whether there is one). Nothing at all, not even the circle, where the song has no mark. The song's state is read
 * here, so a song that moves on recomposes this badge alone.
 */
@Composable
fun CoverDownloadBadge(key: DownloadKey, rpmId: String, modifier: Modifier = Modifier) {
    if (TrackDownloadMark.of(key.standing) { key.track(rpmId) } == TrackDownloadMark.Done) {
        val onPhone = stringResource(R.string.Rpm_Download_OnPhone)
        Box(
            modifier.size(BADGE).background(BADGE_DIM, CircleShape).semantics { contentDescription = onPhone },
            contentAlignment = Alignment.Center,
        ) {
            BasicText(Glyph.check, style = icon(8f).copy(color = Ink.white(0xEE)))
        }
    } else {
        // The circle only where the row's mark draws something: it draws nothing for a song with no mark.
        Layout({ RowDownloadMark(key, rpmId) }, modifier.drawBehind { if (size.minDimension > 0f) drawCircle(BADGE_DIM) }) { marks, _ ->
            val placed = marks.map { it.measure(Constraints()) }
            if (placed.none { it.width > 0 && it.height > 0 }) return@Layout layout(0, 0) {}
            val side = BADGE.roundToPx()
            layout(side, side) { placed.forEach { it.place((side - it.width) / 2, (side - it.height) / 2) } }
        }
    }
}

/** The black of the circle the bars stand in over a cover: black at 40 %, which dims the cover under it. */
private val COVER_DIM = Color.Black.copy(alpha = 0.4f)

/** The black of the download badge: a little stronger than [COVER_DIM], so the small tick reads on a light cover. */
private val BADGE_DIM = Color.Black.copy(alpha = 0.55f)

/** How much of the cover's side the bars' circle takes. */
private const val PLAYING_SHARE = 0.6f

/** How much of the circle's height the bars take. */
private const val BARS_SHARE = 0.55f

/** The download badge's side. */
private val BADGE = 16.dp

/** How far the download badge stands in from the cover's bottom and right edges. */
private val BADGE_INSET = 2.dp
