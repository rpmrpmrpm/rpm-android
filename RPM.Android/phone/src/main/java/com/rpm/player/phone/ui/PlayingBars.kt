package com.rpm.player.phone.ui

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.PI
import kotlin.math.sin

/**
 * Whether the music moves: true while it plays, false while it is paused. The playing bars ([PlayingBars]) bob while it
 * is true and hold still while it is false. A [State] and not a value, so a pause redraws the bars alone and recomposes
 * nothing. Without a provider the bars bob.
 */
val LocalPlaybackMoving = staticCompositionLocalOf<State<Boolean>> { Moving }

private object Moving : State<Boolean> {
    override val value = true
}

/**
 * What has the playing mark: the song playing, by its rpmId, or the station playing, by the id the player gives it. A
 * [State] read where the mark is drawn, so a change of track recomposes the marks and not the pages that hold them.
 * Without a provider nothing has the mark.
 */
val LocalPlayingNow = staticCompositionLocalOf<State<PlayingNow>> { NothingPlays }

/** The song or the station playing. Both are null while nothing plays. */
data class PlayingNow(val song: String? = null, val station: String? = null)

private object NothingPlays : State<PlayingNow> {
    override val value = PlayingNow()
}

/**
 * One bar: its height at the tallest and at the shortest, in dp, the period of its bob in seconds, and where in the
 * cycle it starts. The desktop's `PlayingBars.Shape`: three periods that do not divide into one another, a third of a
 * turn apart, so the group never falls into step and reads as sound, not as a metronome.
 */
private class Bar(val full: Float, val period: Double, val least: Float, val phase: Double)

private val BARS = listOf(
    Bar(13f, 1.28, 4f, 0.0),
    Bar(12f, 0.96, 5f, 2 * PI / 3),
    Bar(10f, 1.52, 4f, 4 * PI / 3),
)

/** The desktop's sizes: 2.5 wide, 2 apart, rounded by 1. */
private const val BAR_WIDE = 2.5f
private const val BAR_GAP = 2f
private const val BAR_ROUND = 1f
private val TALLEST = BARS.maxOf { it.full }

/** How often the bars move: the desktop's beat. Smooth enough for a mark this small, and it lets the phone rest between. */
private const val BEAT_MS = 50L

/** One clock for every mark, so two marks of the same song (a row and its record) bob in step: it is the same sound. */
private val ORIGIN = SystemClock.uptimeMillis()

/** The desktop's ink for the mark: white at 0xEE, the row's own text. */
val BARS_INK = Color(0xEEFFFFFF)

/** The width the bars take: three bars and the two gaps between them. */
val PLAYING_BARS_WIDE = (BAR_WIDE * BARS.size + BAR_GAP * (BARS.size - 1)).dp

/** The height the bars take: the tallest bar's. */
val PLAYING_BARS_TALL = TALLEST.dp

/**
 * The playing mark: three bars standing on a common foot that bob at different rates, as the desktop's `PlayingBars`.
 * They bob while the music plays ([LocalPlaybackMoving]) and hold still where they are while it is paused. The bob is
 * read in the draw, so it redraws the bars and recomposes nothing; and it moves at the desktop's beat, not every frame.
 */
@Composable
fun PlayingBars(modifier: Modifier = Modifier, ink: Color = BARS_INK) {
    val moving = LocalPlaybackMoving.current
    val clock = remember { mutableLongStateOf(SystemClock.uptimeMillis() - ORIGIN) }
    LaunchedEffect(moving) {
        snapshotFlow { moving.value }.collectLatest { on ->
            while (on) {
                clock.longValue = SystemClock.uptimeMillis() - ORIGIN
                delay(BEAT_MS)
            }
        }
    }
    Canvas(modifier.size(PLAYING_BARS_WIDE, TALLEST.dp)) {
        val seconds = clock.longValue / 1000.0
        val wide = BAR_WIDE.dp.toPx()
        val gap = BAR_GAP.dp.toPx()
        val round = CornerRadius(BAR_ROUND.dp.toPx())
        BARS.forEachIndexed { at, bar ->
            val tall = height(bar, seconds).dp.toPx()
            drawRoundRect(ink, Offset(at * (wide + gap), size.height - tall), Size(wide, tall), round)
        }
    }
}

/** A bar's height at [seconds]: a sine between its shortest and its tallest, as the desktop's `Wave`. */
private fun height(bar: Bar, seconds: Double): Float {
    val middle = (bar.least + bar.full) / 2
    val swing = (bar.full - bar.least) / 2
    return (middle + swing * sin(2 * PI * seconds / bar.period + bar.phase)).toFloat()
}
