package com.rpm.player.phone.profile

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalFocusManager

/**
 * Where a page's post box stands and whether it holds the keyboard, so that a touch anywhere else on the page lets go
 * of it: the keyboard goes down and the box is at rest again, with what was typed still in it. The page makes one and
 * hands it to its box ([PostBox]), which keeps it up to date. Plain fields, not state: only touches read them, and
 * nothing is drawn from them.
 */
internal class PostBoxHold {
    /** The box, in the root's coordinates; null while it is not on screen. */
    var bounds: Rect? = null

    /** Whether the box's text field has the focus. */
    var focused = false
}

/**
 * Lets go of the post box when a finger comes down anywhere on this element outside the box: a tap on the feed, the
 * page around it or the header, and the start of a drag. The touch is only watched, never taken, so what is under it
 * still gets it, as a tap outside a text field does elsewhere on Android.
 */
internal fun Modifier.letsGoOfPostBox(hold: PostBoxHold): Modifier = composed {
    val focus = LocalFocusManager.current
    val origin = remember { arrayOf(Offset.Zero) }
    onGloballyPositioned { origin[0] = it.positionInRoot() }
        .pointerInput(hold, focus) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (hold.focused && hold.bounds?.contains(down.position + origin[0]) != true) focus.clearFocus()
            }
        }
}

/** Lets go of the post box when the reader starts to scroll the list ([scrolls] is the list's own interactions). */
@Composable
internal fun LetGoOnScroll(hold: PostBoxHold, scrolls: InteractionSource) {
    val focus = LocalFocusManager.current
    LaunchedEffect(hold, scrolls) {
        scrolls.interactions.collect { if (it is DragInteraction.Start && hold.focused) focus.clearFocus() }
    }
}
