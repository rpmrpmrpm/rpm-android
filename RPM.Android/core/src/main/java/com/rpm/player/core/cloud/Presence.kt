package com.rpm.player.core.cloud

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * The online dot by a name on a profile page. A person is online while they are signed in and have rpm open: their app
 * sends a heartbeat ([stampPresence]) every [EVERY_MS], and the server takes one seen in the last five minutes as here.
 */
object Presence {
    /** How often the app says it is here: every two minutes, well inside the server's five. */
    const val EVERY_MS = 2 * 60_000L

    /**
     * Sends [stamp] at once and then every [every] ms, until the caller's coroutine is cancelled. A failed stamp is not
     * tried again before the next one: the dot goes grey on its own if they keep failing.
     */
    suspend fun beat(every: Long = EVERY_MS, stamp: suspend () -> Unit): Nothing {
        while (true) {
            try {
                stamp()
            } catch (stop: CancellationException) {
                throw stop
            } catch (_: Exception) {
                // Silent; the next tick tries again.
            }
            delay(every)
        }
    }

    /**
     * Whether a page shows the dot, and how: true green, false grey, null no dot at all. The reader's own page answers
     * from their own switch ([PersonProfile.sharesPresence]) and not from the server: they are here, so the dot is green
     * at once. Anyone else's page shows what the server says ([PersonProfile.online]).
     */
    fun dot(profile: PersonProfile, isOwn: Boolean): Boolean? =
        if (isOwn) (if (profile.sharesPresence) true else null) else profile.online
}
