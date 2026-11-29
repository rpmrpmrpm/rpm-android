package com.rpm.player.phone.profile

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rpm.player.core.R
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.display
import com.rpm.player.phone.design.system
import kotlinx.coroutines.delay

/**
 * The small bar at the foot of the Feed tab that says what the reader just did there: a report sent, a person seen less
 * of or blocked, a post sent, the profile set up. A block and a "show less" carry Undo.
 *
 * One note shows at a time; a new one takes the place of the one showing.
 */
@Stable
class FeedNotes {
    class Note(val id: Long, @StringRes val text: Int, val args: List<String>, val undo: (() -> Unit)?)

    var shown by mutableStateOf<Note?>(null)
        private set
    private var count = 0L

    fun say(@StringRes text: Int, vararg args: String, undo: (() -> Unit)? = null) {
        shown = Note(++count, text, args.toList(), undo)
    }

    fun dismiss(id: Long) {
        if (shown?.id == id) shown = null
    }
}

/** How long a note stays: longer when it has Undo, so there is time to reach for it. */
private const val NOTE_MS = 3_500L
private const val NOTE_WITH_UNDO_MS = 6_000L

/** The bar itself, standing [bottomRoom] above the foot of the screen, over the tab bar and the mini player. */
@Composable
internal fun FeedNoteBar(notes: FeedNotes, bottomRoom: Dp) {
    val note = notes.shown
    LaunchedEffect(note?.id) {
        val showing = note ?: return@LaunchedEffect
        delay(if (showing.undo != null) NOTE_WITH_UNDO_MS else NOTE_MS)
        notes.dismiss(showing.id)
    }
    Box(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = bottomRoom + 12.dp), contentAlignment = Alignment.BottomCenter) {
        // The last note stays drawn while it slides away.
        val last = remember { mutableStateOf<FeedNotes.Note?>(null) }
        note?.let { last.value = it }
        AnimatedVisibility(
            note != null,
            enter = slideInVertically(tween(260)) { it / 2 } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(220)) { it / 2 } + fadeOut(tween(180)),
        ) {
            last.value?.let { shown -> Bar(shown) { notes.dismiss(shown.id) } }
        }
    }
}

@Composable
private fun Bar(note: FeedNotes.Note, onGone: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xF2222227))
            .border(1.dp, Ink.white(0x22), shape)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicText(
            stringResource(note.text, *note.args.toTypedArray()),
            Modifier.weight(1f).padding(vertical = 10.dp),
            style = display(14f).copy(color = Color.White),
        )
        note.undo?.let { undo ->
            BasicText(
                stringResource(R.string.Feed_Undo),
                Modifier
                    .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                        undo()
                        onGone()
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                style = system(14f, FontWeight.SemiBold).copy(color = Color(0xFF04C8FF)),
            )
        }
    }
}
