package com.rpm.player.core.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When this phone receives push notifications, from the facts alone. It is the iPhone's `PushTests`. */
class PushPlanTest {

    private fun facts(
        on: String? = "u-me",
        signedIn: String? = "u-me",
        authorization: PushAuthorization = PushAuthorization.Allowed,
        token: String? = null,
        sent: String? = null,
    ) = PushFacts(on, signedIn, authorization, token, sent)

    @Test fun offWithNothingSentDoesNothing() {
        assertEquals(emptyList<PushStep>(), PushPlan.steps(facts(on = null)))
    }

    @Test fun onAndAllowedWithoutATokenAsksForOne() {
        val f = facts()
        assertEquals(listOf(PushStep.AskForToken), PushPlan.steps(f))
        assertTrue(PushPlan.switchShowsOn(f))
    }

    /** The server keeps a token by when it was last written, so it is written again on every start. */
    @Test fun onAndAllowedRegistersATokenAlreadySent() {
        assertEquals(listOf(PushStep.Register("t1")), PushPlan.steps(facts(token = "t1", sent = "t1")))
    }

    @Test fun aNewTokenIsRegisteredAndTheOldOneRemoved() {
        assertEquals(listOf(PushStep.Register("t2"), PushStep.Remove("t1")), PushPlan.steps(facts(token = "t2", sent = "t1")))
    }

    @Test fun turnedOffRemovesTheSentToken() {
        val f = facts(on = null, token = "t1", sent = "t1")
        assertEquals(listOf(PushStep.Remove("t1")), PushPlan.steps(f))
        assertFalse(PushPlan.switchShowsOn(f))
    }

    @Test fun signedOutRemovesTheSentToken() {
        val f = facts(signedIn = null, token = "t1", sent = "t1")
        assertEquals(listOf(PushStep.Remove("t1")), PushPlan.steps(f))
        assertFalse(PushPlan.switchShowsOn(f))
    }

    /** The switch was turned on by another account on this phone. Its token must not bring that account's
     *  notifications to the person signed in now. */
    @Test fun aTokenLeftByAnotherAccountIsRemoved() {
        val f = facts(on = "u-a", signedIn = "u-b", token = "t1", sent = "t1")
        assertEquals(listOf(PushStep.Remove("t1")), PushPlan.steps(f))
        assertFalse(PushPlan.switchShowsOn(f))
    }

    @Test fun deniedBySystemReadsOffAndRemoves() {
        val f = facts(authorization = PushAuthorization.Denied, token = "t1", sent = "t1")
        assertFalse(PushPlan.switchShowsOn(f))
        assertTrue(PushPlan.showsDenied(f))
        assertEquals(listOf(PushStep.Remove("t1")), PushPlan.steps(f))
    }

    @Test fun notAllowedYetReadsOff() {
        val f = facts(authorization = PushAuthorization.CanAsk)
        assertFalse(PushPlan.switchShowsOn(f))
        assertFalse(PushPlan.showsDenied(f))
        assertEquals(emptyList<PushStep>(), PushPlan.steps(f))
    }

    /** The line shows whenever the system says no, also with the switch off. Turning the switch on then opens the
     *  system settings, and the line says why. */
    @Test fun deniedWithTheSwitchOffStillShowsTheLine() {
        assertTrue(PushPlan.showsDenied(facts(on = null, authorization = PushAuthorization.Denied)))
    }

    @Test fun signedOutShowsNoDeniedLine() {
        assertFalse(PushPlan.showsDenied(facts(on = null, signedIn = null, authorization = PushAuthorization.Denied)))
    }

    // ── what Android says ──

    private fun android(
        app: Boolean = false,
        channel: Boolean = true,
        hasPrompt: Boolean = true,
        refusedOnce: Boolean = false,
        prompted: Boolean = false,
    ) = PushAuthorization.of(app, channel, hasPrompt, refusedOnce, prompted)

    @Test fun allowedWhenTheAppAndTheChannelAre() {
        assertEquals(PushAuthorization.Allowed, android(app = true))
    }

    /** No prompt turns a channel on again; only the system settings do. */
    @Test fun aChannelTurnedOffIsDenied() {
        assertEquals(PushAuthorization.Denied, android(app = true, channel = false))
    }

    @Test fun neverPromptedCanAsk() {
        assertEquals(PushAuthorization.CanAsk, android())
    }

    /** Android shows its prompt a second time after one refusal. */
    @Test fun refusedOnceCanAskAgain() {
        assertEquals(PushAuthorization.CanAsk, android(refusedOnce = true, prompted = true))
    }

    /** Prompted, not allowed, and Android does not report a first refusal: it shows no prompt any more. */
    @Test fun refusedForGoodIsDenied() {
        assertEquals(PushAuthorization.Denied, android(prompted = true))
    }

    /** Before Android 13 there is no prompt: notifications are on until the person turns them off. */
    @Test fun turnedOffOnAnAndroidWithoutThePromptIsDenied() {
        assertEquals(PushAuthorization.Denied, android(hasPrompt = false))
    }
}
