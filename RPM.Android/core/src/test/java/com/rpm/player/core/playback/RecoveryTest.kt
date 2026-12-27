package com.rpm.player.core.playback

import com.rpm.player.core.cloud.ApiException
import com.rpm.player.core.playback.Recovery.AfterTheTries
import com.rpm.player.core.playback.Recovery.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketTimeoutException

class RecoveryTest {

    private fun step(canFix: Boolean = true, network: Boolean = true, answered: Boolean = true, tries: Int = 1) =
        Recovery.step(canFix, network, answered, tries)

    @Test fun aFailureTheNetworkCannotFixGivesUp() = assertEquals(Step.GiveUp, step(canFix = false))

    @Test fun noNetworkWaitsForIt() = assertEquals(Step.WaitForTheNetwork, step(network = false, answered = false))

    @Test fun nobodyOutsideAnsweringWaitsForTheNetwork() = assertEquals(Step.WaitForTheNetwork, step(answered = false))

    @Test fun waitingForTheNetworkDoesNotDependOnTheTries() = assertEquals(Step.WaitForTheNetwork, step(answered = false, tries = 9))

    @Test fun theTriesWaitLongerEachTime() =
        assertEquals(listOf(Step.TryAgain(0), Step.TryAgain(1_000), Step.TryAgain(2_000)), (1..3).map { step(tries = it) })

    @Test fun rpmIsAskedAfterThreeTries() = assertEquals(Step.AskRpm, step(tries = 4))

    @Test fun aRecordThatFailsWhileRpmAnswersFailsOnItsOwn() {
        for (made in 0..Recovery.RPM_TRIALS) assertEquals(AfterTheTries.PassOver, Recovery.afterTheTries(true, made))
    }

    @Test fun aRecordIsTriedTwiceMoreWhileRpmDoesNotAnswer() = assertEquals(
        listOf(AfterTheTries.Trial, AfterTheTries.Trial, AfterTheTries.Stop),
        (0..2).map { Recovery.afterTheTries(false, it) },
    )

    @Test fun theWaitGrowsByASecondUpToFive() =
        assertEquals(listOf(0L, 1, 2, 3, 4, 5, 5, 5).map { it * 1_000 }, (1..8).map(Recovery::waitMs))

    @Test fun theNetworkIsMeasuredSoonAndThenEveryFiveSeconds() =
        assertEquals(listOf(1L, 2, 3, 4, 5, 5, 5, 5).map { it * 1_000 }, (0..7).map(Recovery::probeWaitMs))

    @Test fun aLostConnectionAndABrokenServerCanBeFixed() {
        assertTrue(Recovery.networkCanFix(SocketTimeoutException()))
        assertTrue(Recovery.networkCanFix(IOException("wrapped", ApiException.Status(503))))
        assertTrue(Recovery.networkCanFix(ApiException.Status(429)))
        assertEquals(503, Recovery.statusOf(RuntimeException(IOException(ApiException.Status(503)))))
    }

    @Test fun whatIsTheSameTheNextTimeCannot() {
        assertFalse(Recovery.networkCanFix(ApiException.NotFound()))
        assertFalse(Recovery.networkCanFix(IOException(ApiException.Unauthorized())))
        assertFalse(Recovery.networkCanFix(ApiException.Status(410)))
        assertFalse(Recovery.networkCanFix(FileNotFoundException()))
        assertFalse(Recovery.networkCanFix(IllegalStateException("decoder")))
    }
}
