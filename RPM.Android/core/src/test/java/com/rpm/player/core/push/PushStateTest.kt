package com.rpm.player.core.push

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The switch and the passes that register and remove the token. It is the iPhone's `PushStateTests`, with the rules
 * that only Android needs. The dispatcher runs a launched pass at once, as the app's main thread scope does.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PushStateTest {

    /** The system and the server, answered by the test. A gate holds a call until the test completes it. */
    private class Fake : PushSystem {
        override var switchOnFor: String? = null
        override var sent: String? = null
        override var authorization = PushAuthorization.Allowed
        override var signedIn: String? = "u-me"

        /** What Android says after the person has answered the prompt. */
        var answer = PushAuthorization.Allowed
        val calls = mutableListOf<String>()
        var promptGate: CompletableDeferred<Unit>? = null
        var registerGate: CompletableDeferred<Unit>? = null
        var removeGate: CompletableDeferred<Unit>? = null
        var registerFails = false
        var removeFails = false

        override suspend fun requestAuthorization() {
            calls += "prompt"
            promptGate?.await()
            authorization = answer
        }

        override fun openSettings() {
            calls += "settings"
        }

        override fun askForToken() {
            calls += "askForToken"
        }

        override suspend fun register(token: String) {
            calls += "register $token"
            registerGate?.await()
            if (registerFails) throw IOException()
        }

        override suspend fun remove(token: String) {
            calls += "remove $token"
            removeGate?.await()
            if (removeFails) throw IOException()
        }
    }

    private fun test(body: suspend TestScope.(Fake) -> Unit) = runTest(UnconfinedTestDispatcher()) { body(Fake()) }

    private fun TestScope.state(fake: Fake) = PushState(fake, this)

    // ── what the switch shows ──

    @Test fun turningOffShowsOffAtOnceAndRemoves() = test { fake ->
        fake.switchOnFor = "u-me"
        fake.sent = "t1"
        fake.removeGate = CompletableDeferred()
        val state = state(fake)
        assertTrue(state.showsOn)

        state.turnOff()

        assertFalse(state.showsOn)
        assertNull(fake.switchOnFor)
        assertEquals(listOf("remove t1"), fake.calls)
        fake.removeGate!!.complete(Unit)
        assertNull(fake.sent)
    }

    @Test fun turningOnWithPermissionShowsOnAtOnce() = test { fake ->
        val state = state(fake)
        assertFalse(state.showsOn)

        state.turnOn()

        assertTrue(state.showsOn)
        assertEquals("u-me", fake.switchOnFor)
        assertEquals(listOf("askForToken"), fake.calls)
    }

    @Test fun theSwitchStaysOnWhileThePromptIsOpenAndAfterAllow() = test { fake ->
        fake.authorization = PushAuthorization.CanAsk
        fake.promptGate = CompletableDeferred()
        val state = state(fake)

        state.turnOn()
        assertTrue(state.showsOn)
        state.refresh()
        assertTrue(state.showsOn)
        fake.promptGate!!.complete(Unit)

        assertTrue(state.showsOn)
        assertEquals(listOf("prompt", "askForToken"), fake.calls)
    }

    /**
     * Refused in the prompt, and Android would ask again. The wish is forgotten: downloads ask for the same
     * permission, and allowing it for them must not turn the Feed's notifications on.
     */
    @Test fun aRefusalForgetsTheWish() = test { fake ->
        fake.authorization = PushAuthorization.CanAsk
        fake.answer = PushAuthorization.CanAsk
        val state = state(fake)

        state.turnOn()

        assertFalse(state.showsOn)
        assertFalse(state.showsDenied)
        assertNull(fake.switchOnFor)

        fake.authorization = PushAuthorization.Allowed
        state.refresh()
        assertFalse(state.showsOn)
        assertEquals(listOf("prompt"), fake.calls)
    }

    /** Android showed no prompt, or it was refused for good. The line shows, and the wish is kept for when the person
     *  comes back from the system settings. */
    @Test fun refusedForGoodShowsTheLineAndKeepsTheWish() = test { fake ->
        fake.authorization = PushAuthorization.CanAsk
        fake.answer = PushAuthorization.Denied
        val state = state(fake)

        state.turnOn()

        assertFalse(state.showsOn)
        assertTrue(state.showsDenied)

        fake.authorization = PushAuthorization.Allowed
        state.refresh()
        assertTrue(state.showsOn)
        assertEquals(listOf("prompt", "askForToken"), fake.calls)
    }

    @Test fun turningOnWhenDeniedOpensTheSettingsAndStaysOff() = test { fake ->
        fake.authorization = PushAuthorization.Denied
        val state = state(fake)

        state.turnOn()

        assertEquals(listOf("settings"), fake.calls)
        assertFalse(state.showsOn)
        assertTrue(state.showsDenied)
    }

    @Test fun nobodySignedInTurnsNothingOn() = test { fake ->
        fake.signedIn = null
        val state = state(fake)

        state.turnOn()

        assertFalse(state.showsOn)
        assertNull(fake.switchOnFor)
        assertEquals(emptyList<String>(), fake.calls)
    }

    /** The account signed out while the prompt was open, and Allow came after it. */
    @Test fun aSignOutWhileThePromptIsOpenWins() = test { fake ->
        fake.authorization = PushAuthorization.CanAsk
        fake.promptGate = CompletableDeferred()
        val state = state(fake)
        state.turnOn()

        state.turnOff()
        fake.signedIn = null
        fake.promptGate!!.complete(Unit)

        assertFalse(state.showsOn)
        assertNull(fake.switchOnFor)
        assertEquals(listOf("prompt"), fake.calls)
    }

    // ── the passes ──

    @Test fun aTokenThatArrivesIsRegisteredAndKept() = test { fake ->
        fake.switchOnFor = "u-me"
        val state = state(fake)

        state.tokenArrived("t1")

        assertEquals(listOf("register t1"), fake.calls)
        assertEquals("t1", fake.sent)
    }

    /** Firebase gives a new token twice: as the answer to the question for it, and as news of a new token. */
    @Test fun theSameTokenTwiceIsRegisteredOnce() = test { fake ->
        fake.switchOnFor = "u-me"
        val state = state(fake)

        state.tokenArrived("t1")
        state.tokenArrived("t1")

        assertEquals(listOf("register t1"), fake.calls)
    }

    /** The key under the line that says notifications are off in the system settings. */
    @Test fun theSystemSettingsOpenWhenAskedFor() = test { fake ->
        state(fake).openSettings()
        assertEquals(listOf("settings"), fake.calls)
    }

    /** The phone can stop the app as soon as the work for a new token returns, so that work waits for the server. */
    @Test fun aNewTokensWorkEndsWhenTheServerHasIt() = test { fake ->
        fake.switchOnFor = "u-me"
        fake.registerGate = CompletableDeferred()

        val work = state(fake).tokenArrived("t1")!!
        assertFalse(work.isCompleted)
        fake.registerGate!!.complete(Unit)

        assertTrue(work.isCompleted)
        assertEquals("t1", fake.sent)
    }

    /** Firebase can give a token at any time, also with the switch off. */
    @Test fun aTokenWithTheSwitchOffIsNotRegistered() = test { fake ->
        state(fake).tokenArrived("t1")
        assertEquals(emptyList<String>(), fake.calls)
    }

    /** A new token during a register makes one more pass, which reads the facts again. */
    @Test fun anAskDuringAPassRunsOneMorePass() = test { fake ->
        fake.switchOnFor = "u-me"
        fake.registerGate = CompletableDeferred()
        val state = state(fake)

        state.tokenArrived("t1")
        state.tokenArrived("t2")
        assertEquals(listOf("register t1"), fake.calls)
        fake.registerGate!!.complete(Unit)

        assertEquals(listOf("register t1", "register t2", "remove t1"), fake.calls)
        assertEquals("t2", fake.sent)
    }

    /** The register is on its way when the account signs out: its token is removed by the pass after it. */
    @Test fun aSignOutDuringARegisterRemovesTheToken() = test { fake ->
        fake.switchOnFor = "u-me"
        fake.registerGate = CompletableDeferred()
        val state = state(fake)
        state.tokenArrived("t1")

        fake.signedIn = null
        state.refresh()
        fake.registerGate!!.complete(Unit)

        assertEquals(listOf("register t1", "remove t1"), fake.calls)
        assertNull(fake.sent)
    }

    /** A removal that finishes after another token was written leaves that token's record alone. */
    @Test fun aRemovalClearsTheSentTokenOnlyWhileItIsStillTheOneRemoved() = test { fake ->
        fake.sent = "t1"
        fake.removeGate = CompletableDeferred()
        val state = state(fake)

        state.refresh()
        fake.sent = "t2"
        fake.removeGate!!.complete(Unit)

        assertEquals("remove t1", fake.calls.first())
        assertEquals("t2", fake.sent)
    }

    @Test fun aRefusedRegisterLeavesNoTokenRecordedAsSent() = test { fake ->
        fake.switchOnFor = "u-me"
        fake.registerFails = true
        val state = state(fake)

        state.tokenArrived("t1")

        assertNull(fake.sent)
        fake.registerFails = false
        state.refresh()
        assertEquals("t1", fake.sent)
    }

    /** With no network the token stays recorded, so the next refresh removes it. */
    @Test fun aFailedRemovalIsTriedAgain() = test { fake ->
        fake.sent = "t1"
        fake.removeFails = true
        val state = state(fake)

        state.refresh()
        assertEquals("t1", fake.sent)

        fake.removeFails = false
        state.refresh()
        assertNull(fake.sent)
    }

    // ── a push that arrives ──

    private fun note(to: String) = PushNote.read("""{"id":"1","kind":"reply","to":"$to","from":"u-ben"}""", name = "Ben")!!

    @Test fun aPushIsTakenOnlyForTheAccountSignedInWithTheSwitchOn() = test { fake ->
        fake.switchOnFor = "u-me"
        val state = state(fake)
        assertTrue(state.takes(note(to = "u-me")))
        assertFalse(state.takes(note(to = "u-other")))

        // The server can still hold the token after the switch was turned off with no network.
        fake.switchOnFor = null
        assertFalse(state.takes(note(to = "u-me")))
    }

    @Test fun aPushForAnAccountThatSignedOutIsNotTaken() = test { fake ->
        fake.switchOnFor = "u-me"
        fake.signedIn = null
        assertFalse(state(fake).takes(note(to = "u-me")))
    }
}
