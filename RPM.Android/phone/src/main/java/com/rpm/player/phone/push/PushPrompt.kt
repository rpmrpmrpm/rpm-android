package com.rpm.player.phone.push

import kotlinx.coroutines.CompletableDeferred

/**
 * The system's question whether rpm may show notifications. Only a screen can ask it, and the answer comes back to the
 * screen; [ask] lets the push switch wait for that answer. Every call is made on the main thread.
 *
 * The system can take the screen away while the question is open and make it again under it. The answer then comes to the
 * new screen, so the wait belongs to the app and not to a screen.
 */
class PushPrompt {
    /** What the app's activity does for the question. */
    interface Screen {
        /** The person refused once, and Android would show the question again. */
        val refusedOnce: Boolean

        /** Shows the question. The answer comes in [answered]. */
        fun ask()
    }

    private var screen: Screen? = null
    private var waiting: CompletableDeferred<Unit>? = null

    val refusedOnce: Boolean get() = screen?.refusedOnce == true

    /** A screen is there. [restored]: the system made it again, so an answer still open comes to it. The answer to a
     *  question of an earlier screen never comes to a screen that is new, so the wait ends. */
    fun opened(screen: Screen, restored: Boolean) {
        this.screen = screen
        if (!restored) answered()
    }

    /** [screen] is gone. A newer one, which Android can open first, stays. */
    fun closed(screen: Screen) {
        if (this.screen === screen) this.screen = null
    }

    /** The question is closed. What the answer is, is read from the system ([LivePushSystem.authorization]). */
    fun answered() {
        waiting?.complete(Unit)
        waiting = null
    }

    /** Asks, and returns when the question is closed. With no screen there is no question, and it returns at once. */
    suspend fun ask() {
        val screen = screen ?: return
        answered()
        val answer = CompletableDeferred<Unit>().also { waiting = it }
        screen.ask()
        answer.await()
    }
}
