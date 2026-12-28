package com.rpm.player.core.push

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.rpm.player.core.diag.Diag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What [PushState] needs from the system and the server. The app passes the real ones; the tests pass a fake. */
interface PushSystem {
    /** The account that turned the switch on, on this phone. Kept while the app is closed. */
    var switchOnFor: String?

    /** The token the server was last told about. Kept while the app is closed. */
    var sent: String?

    val authorization: PushAuthorization

    /** The account signed in now. Null when nobody is signed in. The session must have been read before [PushState] is
     *  made: "nobody" removes the token. */
    val signedIn: String?

    /** Shows the system prompt and returns when the person has answered it. */
    suspend fun requestAuthorization()

    /** Opens this app's notification settings in the system settings. */
    fun openSettings()

    /** Asks Firebase for a device token. It arrives later, in [PushState.tokenArrived]. */
    fun askForToken()

    suspend fun register(token: String)

    suspend fun remove(token: String)
}

/**
 * Whether this phone receives push notifications for the Feed, and the only path to registering and removing its device
 * token. It is the iPhone's `PushState`.
 *
 * It keeps no flag for "registered". Each pass reads the facts when it runs ([PushFacts]) and carries out what
 * [PushPlan] says for them. **Every trigger only asks for a refresh**: one pass runs at a time, and an ask during a pass
 * makes one more pass after it, which reads the facts again. So the order in which a sign-out, a new token or a change
 * in the system settings arrive does not matter.
 *
 * Every call is made on the main thread, and [scope] runs on it.
 */
class PushState(private val system: PushSystem, private val scope: CoroutineScope) {
    /** The device token of this run of the app. Null until Firebase gives one. */
    private var token: String? = null

    /** The facts the switch is drawn from, read at the last refresh. */
    private var facts by mutableStateOf(readFacts())

    /** Whether the system prompt is open. The switch is drawn on meanwhile, so it does not jump back and forth. */
    private var prompting by mutableStateOf(false)

    private var running = false
    private var again = false

    val showsOn: Boolean get() = prompting || PushPlan.switchShowsOn(facts)
    val showsDenied: Boolean get() = !prompting && PushPlan.showsDenied(facts)

    /**
     * The switch turned on. It records the wish for the account signed in, then asks the system when it can. When only
     * the system settings can allow it, they open, and the line under the switch says why.
     *
     * The wish is written before the prompt, so a sign-out while the prompt is open clears it after. A refusal that
     * Android would ask about again clears it too: downloads and uploads ask for the same permission, and allowing it
     * for them must not turn this on.
     */
    fun turnOn() {
        system.switchOnFor = system.signedIn ?: return
        when (system.authorization) {
            PushAuthorization.Allowed -> refresh()
            PushAuthorization.Denied -> {
                system.openSettings()
                refresh()
            }
            PushAuthorization.CanAsk -> {
                prompting = true
                scope.launch {
                    try {
                        system.requestAuthorization()
                        if (system.authorization == PushAuthorization.CanAsk) system.switchOnFor = null
                    } finally {
                        prompting = false
                        refresh()
                    }
                }
            }
        }
    }

    /** The switch turned off, or the account signed out by the person. The switch is drawn off at once. */
    fun turnOff() {
        system.switchOnFor = null
        refresh()
    }

    /** Opens the system settings, for the key under the line that says notifications are off there. */
    fun openSettings() = system.openSettings()

    /** Firebase gives a new token twice: as the answer to [PushSystem.askForToken], and as news of a new token. Returns
     *  the pass it asked for, as [refresh] does, or null when the token is known already. */
    fun tokenArrived(token: String): Job? {
        if (token == this.token) return null
        this.token = token
        return refresh()
    }

    /** Whether a push that has arrived is shown: the switch is on and the push is for the account signed in. The server
     *  can still hold this phone's token when it was turned off with no network. */
    fun takes(note: PushNote): Boolean = readFacts().let { PushPlan.switchShowsOn(it) && it.signedIn == note.to }

    /** Reads the facts again and carries out what they ask for. Returns the pass, which ends at once when another pass is
     *  running: that one goes round once more. */
    fun refresh(): Job {
        facts = readFacts()
        return scope.launch { pass() }
    }

    private suspend fun pass() {
        if (running) {
            again = true
            return
        }
        running = true
        try {
            do {
                again = false
                for (step in PushPlan.steps(readFacts())) carryOut(step)
            } while (again)
        } finally {
            running = false
        }
    }

    private fun readFacts() = PushFacts(system.switchOnFor, system.signedIn, system.authorization, token, system.sent)

    private suspend fun carryOut(step: PushStep) {
        try {
            when (step) {
                PushStep.AskForToken -> system.askForToken()
                is PushStep.Register -> {
                    system.register(step.token)
                    system.sent = step.token
                }
                is PushStep.Remove -> {
                    system.remove(step.token)
                    if (system.sent == step.token) system.sent = null
                }
            }
        } catch (stopped: CancellationException) {
            throw stopped
        } catch (failed: Exception) {
            // The next refresh reads the same facts and tries again.
            Diag.w(TAG, "a push step failed: ${step::class.simpleName}", failed)
        }
    }

    private companion object {
        const val TAG = "rpm.push"
    }
}
