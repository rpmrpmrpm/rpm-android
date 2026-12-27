package com.rpm.player.phone.upload

import com.rpm.player.phone.upload.WallRefresh.Next
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** When the wall is read again while an upload lands tracks, and the time left. */
class PaceTest {
    private val wall = WallRefresh()

    @Test fun theFirstTrackReadsTheWallAtOnceAndOnlyOneReadRuns() {
        assertEquals(Next.Read, wall.landed(false, 0))
        assertEquals(Next.None, wall.landed(false, 1_000))
        assertEquals(Next.None, wall.landed(true, 2_000))
    }

    @Test fun aTrackThatLandedDuringTheReadIsReadAfterTheGap() {
        wall.landed(false, 0)
        wall.landed(false, 1_000)
        assertEquals(Next.Wait(57_000), wall.readEnded(3_000))
        assertEquals(Next.Read, wall.waited(60_000))
    }

    @Test fun nothingLandedDuringTheReadGivesNothing() {
        wall.landed(false, 0)
        assertEquals(Next.None, wall.readEnded(3_000))
    }

    @Test fun tracksInsideTheGapShareOneWait() {
        wall.landed(false, 0)
        wall.readEnded(1_000)
        assertEquals(Next.Wait(55_000), wall.landed(false, 5_000))
        assertEquals(Next.None, wall.landed(false, 6_000))
        assertEquals(Next.Read, wall.waited(60_000))
    }

    @Test fun theEndIsNotHeldBackByTheGap() {
        wall.landed(false, 0)
        wall.readEnded(1_000)
        wall.landed(false, 2_000)
        assertEquals(Next.Read, wall.landed(true, 3_000))
        assertEquals(Next.None, wall.readEnded(4_000))
        assertEquals(Next.None, wall.waited(61_000))
    }

    @Test fun theEndDuringAReadIsReadWhenItEnds() {
        wall.landed(false, 0)
        wall.landed(true, 1_000)
        assertEquals(Next.Read, wall.readEnded(2_000))
    }

    private fun meter(vararg notes: Pair<Long, Long>) = RateMeter().apply { for ((sent, second) in notes) note(sent, second * 1_000) }

    @Test fun noRateUntilTenSecondsOfSending() {
        assertNull(meter(0L to 0, 1_000L to 5).secondsLeft(1_000))
        assertEquals(5.0, meter(0L to 0, 1_000L to 5, 2_000L to 10).secondsLeft(1_000)!!, 1e-9)
    }

    @Test fun theRateIsOverTheLastSixtySeconds() =
        assertEquals(60.0, meter(0L to 0, 300_000L to 30, 600_000L to 60, 630_000L to 90, 660_000L to 120).secondsLeft(60_000)!!, 1e-9)

    @Test fun aPauseDoesNotCountAsSlow() =
        assertEquals(10.0, meter(0L to 0, 100_000L to 10, 100_000L to 50, 200_000L to 60).secondsLeft(100_000)!!, 1e-9)

    @Test fun aNewRunStartsTheMeterAgain() = assertNull(meter(0L to 0, 100_000L to 20, 0L to 25).secondsLeft(100))

    @Test fun nothingLeftIsNoTime() = assertNull(meter(0L to 0, 100_000L to 20).secondsLeft(0))
}
