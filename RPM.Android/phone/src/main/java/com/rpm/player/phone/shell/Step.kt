package com.rpm.player.phone.shell

import androidx.compose.runtime.saveable.Saver

/**
 * One page pushed on a tab's stack: a record by its album key, a playlist by its id, an artist by name, a
 * genre by name, the queue, or the marked songs. A step stores a name, not the data, so the page is drawn
 * from the collection on every pass. When the collection is read again, the page redraws with the new rows.
 * The iPhone app has the same `LibraryStep`.
 */
sealed interface Step {
    /** The step as text. The stack is saved as this text, and the page's saved state is kept under the same key. */
    val saved: String

    data class Record(val key: String) : Step {
        override val saved get() = RECORD + key
    }

    data class Playlist(val id: String) : Step {
        override val saved get() = PLAYLIST + id
    }

    data class Artist(val name: String) : Step {
        override val saved get() = ARTIST + name
    }

    data class Genre(val name: String) : Step {
        override val saved get() = GENRE + name
    }

    /** The queue. There is only one, so it needs no name. */
    data object Queue : Step {
        override val saved get() = QUEUE
    }

    /** The marked songs. There is only one such list, so it needs no name. */
    data object Marked : Step {
        override val saved get() = MARKED
    }

    /** The songs played lately, newest first. There is only one such list, so it needs no name. */
    data object History : Step {
        override val saved get() = HISTORY
    }

    companion object {
        private const val RECORD = "record:"
        private const val PLAYLIST = "list:"
        private const val ARTIST = "artist:"
        private const val GENRE = "genre:"
        private const val QUEUE = "queue"
        private const val MARKED = "marked"
        private const val HISTORY = "history"

        fun of(saved: String): Step? = when {
            saved.startsWith(RECORD) -> Record(saved.removePrefix(RECORD))
            saved.startsWith(PLAYLIST) -> Playlist(saved.removePrefix(PLAYLIST))
            saved.startsWith(ARTIST) -> Artist(saved.removePrefix(ARTIST))
            saved.startsWith(GENRE) -> Genre(saved.removePrefix(GENRE))
            saved == QUEUE -> Queue
            saved == MARKED -> Marked
            saved == HISTORY -> History
            else -> null
        }

        /**
         * The key the page on top of [stack] keeps its saved state under. It is made from every step of the stack,
         * after [root], and not from the top step alone.
         *
         * The stacks are drawn in AnimatedContent, which composes the stack going away and the stack coming in at the
         * same time. Two stacks can have the same page on top: a record tapped twice gives [R] and then [R, R], and
         * opening a record from the player turns [A, R] into [R]. Both pages would then ask the one
         * SaveableStateHolder for the same key at once, and Compose throws "Key ... was used multiple times".
         * AnimatedContent keeps one content for each distinct stack, so a key made from the whole stack is never in
         * use twice. The steps are joined with NUL, which no path or name holds, so two stacks never share a key.
         */
        fun stateKey(root: String, stack: List<Step>): String =
            stack.joinToString(separator = "", prefix = root) { SEPARATOR + it.saved }

        private const val SEPARATOR = "\u0000"

        /** A whole stack, saved as the steps' text. It survives the activity being recreated. */
        val stack: Saver<List<Step>, ArrayList<String>> = Saver(
            save = { steps -> ArrayList(steps.map { it.saved }) },
            restore = { saved -> saved.mapNotNull(::of) },
        )
    }
}

/**
 * The stack with [step] pushed on top, or the stack as it is when [step] is already on top. A record tapped twice
 * during the slide would otherwise open twice, and need two presses of back.
 */
fun List<Step>.pushed(step: Step): List<Step> = if (lastOrNull() == step) this else this + step

/**
 * Back from a page of [stack]: the stack without its top page, or the stack as it is when it is no longer [stack]. A
 * page stays on the screen and takes taps while it slides away, so its back key can be pressed again after the first
 * press closed it. That second press must not close the page under it.
 */
fun <T> List<T>.backFrom(stack: List<T>): List<T> = if (this == stack) dropLast(1) else this
