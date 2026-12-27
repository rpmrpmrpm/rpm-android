package com.rpm.player.core.playback

import com.rpm.player.core.cloud.ApiException
import com.rpm.player.core.net.OutsideReach
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** A record that failed, from the failure to what the player is asked to do, with the clock turned by the test. */
@OptIn(ExperimentalCoroutinesApi::class)
class RecordRecoveryTest {

    private class FakeDeck(val ids: List<String>, val now: () -> Long) : Deck {
        override var index = 0
        override val mediaId get() = ids.getOrNull(index)
        override var positionMs = 60_000L
        override var wanted = true
        val opened = mutableListOf<Long>()

        /** What happens when the record is opened: nothing, or a failure. */
        var onOpen: () -> Unit = {}
        override fun after(index: Int) = (index + 1).takeIf { it < ids.size }
        override fun moveTo(index: Int) { this.index = index; positionMs = 0 }
        override fun reopen() { opened += now(); onOpen() }
        override fun letGo() = Unit
        override fun pause() { wanted = false }
    }

    private class Rig(test: TestScope, ids: List<String> = listOf("a", "b")) {
        val deck = FakeDeck(ids) { test.currentTime }
        var network = true
        var answers = true
        var measured = 0
        var healthy = false
        var healthAsked = 0
        var awake = false
        var others = false
        val recovery = RecordRecovery(
            deck,
            hasNetwork = { network },
            OutsideReach({ measured++; answers }, test.backgroundScope) { test.currentTime },
            { healthAsked++; healthy },
            test.backgroundScope,
            awake = { awake = it },
            othersPlay = { others },
            said = {},
            clock = { test.currentTime },
        )

        /** Every open fails with [error]. */
        fun keepsFailing(error: Throwable) { deck.onOpen = { recovery.failed(error) } }
    }

    private val lost = IOException("lost")
    private val broken = IOException(ApiException.Status(503))

    private fun TestScope.pass(ms: Long) {
        testScheduler.advanceTimeBy(ms)
        testScheduler.runCurrent()
    }

    @Test fun oneBadConnectionIsTriedAgainAtOnce() = runTest {
        val rig = Rig(this)
        rig.recovery.failed(lost)
        assertEquals(PlaybackFailure.Dropped, rig.recovery.failure)
        assertTrue(rig.awake)
        pass(1)
        assertEquals(1, rig.deck.opened.size)
        assertTrue(rig.recovery.trying)
        rig.recovery.plays()
        assertEquals(PlaybackFailure.None, rig.recovery.failure)
        assertFalse(rig.awake)
        assertFalse(rig.recovery.trying)
    }

    @Test fun aRecordWaitsForTheNetworkAndPicksUpWhereItStopped() = runTest {
        val rig = Rig(this)
        rig.answers = false
        rig.recovery.failed(lost)
        pass(60_000)
        assertEquals(PlaybackFailure.Offline, rig.recovery.failure)
        assertEquals(0, rig.deck.opened.size)
        assertTrue(rig.measured > 5)
        assertTrue(rig.awake)
        rig.answers = true
        pass(5_001)
        assertEquals(1, rig.deck.opened.size)
        assertEquals(0, rig.deck.index)
        assertEquals(60_000, rig.deck.positionMs)
        assertEquals(0, rig.healthAsked)
    }

    @Test fun theNetworkComingBackIsMeasuredAtOnce() = runTest {
        val rig = Rig(this)
        rig.network = false
        rig.recovery.standOffline()
        pass(11_000)
        rig.network = true
        rig.recovery.askNow()
        pass(1)
        assertEquals(1, rig.deck.opened.size)
    }

    @Test fun aPauseEndsTheWait() = runTest {
        val rig = Rig(this)
        rig.answers = false
        rig.recovery.failed(lost)
        pass(3_000)
        rig.recovery.paused()
        assertFalse(rig.awake)
        rig.answers = true
        pass(60_000)
        assertEquals(0, rig.deck.opened.size)
    }

    @Test fun aFailureWhilePausedStartsNothing() = runTest {
        val rig = Rig(this)
        rig.deck.wanted = false
        rig.recovery.failed(lost)
        pass(60_000)
        assertEquals(0, rig.deck.opened.size)
        assertFalse(rig.awake)
    }

    @Test fun anotherRecordEndsTheWaitAndHasToBeOpened() = runTest {
        val rig = Rig(this)
        rig.answers = false
        rig.recovery.failed(lost)
        pass(1)
        rig.deck.moveTo(1)
        assertTrue(rig.recovery.movedTo("b"))
        assertEquals(PlaybackFailure.None, rig.recovery.failure)
        rig.answers = true
        pass(60_000)
        assertEquals(0, rig.deck.opened.size)
    }

    @Test fun anotherAppPlayingEndsTheWait() = runTest {
        val rig = Rig(this)
        rig.answers = false
        rig.recovery.failed(lost)
        rig.others = true
        rig.answers = true
        pass(1)
        // The first try is made at once, before anybody can have turned to another app.
        assertEquals(1, rig.deck.opened.size)
        rig.answers = false
        rig.recovery.failed(lost)
        pass(60_000)
        assertFalse(rig.awake)
        assertFalse(rig.deck.wanted)
    }

    @Test fun aWaitEndsAfterTenMinutes() = runTest {
        val rig = Rig(this)
        rig.answers = false
        rig.recovery.failed(lost)
        pass(RecordRecovery.STILL_WAITING_MS + 6_000)
        assertEquals(PlaybackFailure.Offline, rig.recovery.failure)
        assertFalse(rig.awake)
        assertFalse(rig.deck.wanted)
        rig.answers = true
        pass(60_000)
        assertEquals(0, rig.deck.opened.size)
    }

    /** Three tries at 0, 1 and 2 seconds, two trials ten seconds apart, and then a sentence. The next record is not
     * started, because it would fail the same way. */
    @Test fun rpmFailingStopsAfterHalfAMinuteOnTheSameRecord() = runTest {
        val rig = Rig(this)
        rig.keepsFailing(broken)
        rig.recovery.failed(broken)
        pass(120_000)
        assertEquals(listOf(0L, 1_000L, 3_000L, 13_000L, 23_000L), rig.deck.opened)
        assertEquals(PlaybackFailure.StoppedTrying, rig.recovery.failure)
        assertEquals(0, rig.deck.index)
        assertEquals(3, rig.healthAsked)
        assertFalse(rig.awake)
    }

    @Test fun rpmComingBackPicksTheRecordUp() = runTest {
        val rig = Rig(this)
        rig.keepsFailing(broken)
        rig.recovery.failed(broken)
        pass(5_000)
        assertEquals(PlaybackFailure.ServerFault, rig.recovery.failure)
        rig.deck.onOpen = { rig.recovery.plays() }
        pass(60_000)
        assertEquals(4, rig.deck.opened.size)
        assertEquals(PlaybackFailure.None, rig.recovery.failure)
        assertEquals(60_000, rig.deck.positionMs)
    }

    @Test fun aRecordThatFailsWhileRpmAnswersIsPassedOver() = runTest {
        val rig = Rig(this)
        rig.healthy = true
        rig.deck.onOpen = { if (rig.deck.index == 0) rig.recovery.failed(broken) else rig.recovery.plays() }
        rig.recovery.failed(broken)
        pass(60_000)
        assertEquals(1, rig.deck.index)
        assertEquals(1, rig.healthAsked)
        assertEquals(PlaybackFailure.None, rig.recovery.failure)
    }

    @Test fun theLastRecordThatFailsWhileRpmAnswersStands() = runTest {
        val rig = Rig(this, listOf("a"))
        rig.healthy = true
        rig.keepsFailing(broken)
        rig.recovery.failed(broken)
        pass(60_000)
        assertEquals(3, rig.deck.opened.size)
        assertEquals(PlaybackFailure.None, rig.recovery.failure)
        assertFalse(rig.awake)
    }

    /** A broken place in a file lets the record play a moment after every try. That is no progress. */
    @Test fun playingAMomentDoesNotGiveAFreshCount() = runTest {
        val rig = Rig(this)
        rig.deck.onOpen = {
            rig.recovery.plays()
            rig.deck.positionMs += 100
            rig.recovery.failed(broken)
        }
        rig.recovery.failed(broken)
        pass(120_000)
        assertEquals(5, rig.deck.opened.size)
        assertEquals(PlaybackFailure.StoppedTrying, rig.recovery.failure)
    }

    @Test fun theNextRecordFailingIsTheOneShown() = runTest {
        val rig = Rig(this)
        rig.recovery.failed(lost, index = 1)
        pass(1)
        assertEquals(1, rig.deck.index)
        assertEquals(1, rig.deck.opened.size)
    }

    @Test fun aFileNoDecoderReadsIsNotTriedAgain() = runTest {
        val rig = Rig(this)
        rig.recovery.failed(IllegalStateException("decoder"))
        pass(60_000)
        assertEquals(0, rig.deck.opened.size)
        assertEquals(0, rig.measured)
    }
}
