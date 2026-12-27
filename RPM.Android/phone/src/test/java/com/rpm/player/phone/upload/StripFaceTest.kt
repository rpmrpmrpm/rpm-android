package com.rpm.player.phone.upload

import com.rpm.player.core.R
import com.rpm.player.core.upload.FailReason
import com.rpm.player.core.upload.UploadSnapshot
import com.rpm.player.core.upload.UploadSnapshot.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the upload strip shows in each state, and the welcome's wait for the first song. */
class StripFaceTest {
    private val w = TestWords
    private val song = UploadSnapshot.Current("library:7", "Dancing Queen", "ABBA", sending = true, fraction = 0.5)

    private fun snapshot(
        phase: Phase, total: Int = 1284, uploaded: Int = 400, known: Int = 12, failed: Int = 0,
        current: UploadSnapshot.Current? = null, source: UploadSnapshot.Source = UploadSnapshot.Source.Library,
    ) = UploadSnapshot(
        phase, total, uploaded, known,
        List(failed) { UploadSnapshot.Failed("f$it", "Bad $it", FailReason.Cloud_FailUnreadable, permanent = true) },
        current, source = source,
    )

    private fun of(s: UploadSnapshot, last: UploadSnapshot.Current? = null) = StripFace.of(s, last, w)
    private fun count(through: Int, total: Int) =
        w.of(if (total == 1) R.string.CloudChip_CountUploadOne else R.string.CloudChip_CountUpload, number(through), number(total))

    private val library = w.of(R.string.Upload_NameCount, w.of(R.string.Upload_LibraryTile), number(1284))

    @Test fun starting() = assertEquals(
        StripFace(StripFace.Sleeve.Upload, w.of(R.string.CloudChip_SummaryPreparingUpload), library, StripFace.Key.Pause, StripFace.Band.None, 0.0),
        of(snapshot(Phase.Checking, uploaded = 0, known = 0)),
    )

    @Test fun startingFromFilesNamesTheFiles() = assertEquals(
        w.of(R.string.Upload_NameCountOne, w.of(R.string.Upload_FilesTile)),
        of(snapshot(Phase.Idle, total = 1, uploaded = 0, known = 0, source = UploadSnapshot.Source.Files))?.line2,
    )

    @Test fun uploading() {
        val face = of(snapshot(Phase.Uploading, current = song))!!
        assertEquals(StripFace.Sleeve.Cover("library:7"), face.sleeve)
        assertEquals(count(412, 1284), face.line1)
        assertEquals("Dancing Queen, ABBA", face.line2)
        assertEquals(StripFace.Key.Pause, face.key)
        assertEquals(StripFace.Band.Cyan, face.band)
        assertEquals((412 + 0.5) / 1284, face.fraction, 1e-6)
    }

    @Test fun uploadingBeforeTheFirstTrackShowsTheSource() {
        val face = of(snapshot(Phase.Uploading, uploaded = 0, known = 0))!!
        assertEquals(StripFace.Sleeve.Upload, face.sleeve)
        assertEquals(library, face.line2)
    }

    @Test fun pausedByPerson() {
        val face = of(snapshot(Phase.PausedByPerson, current = song))!!
        assertEquals(StripFace.Sleeve.Pause, face.sleeve)
        assertEquals(w.of(R.string.CloudChip_CountPaused, count(412, 1284)), face.line1)
        assertEquals(w.of(R.string.Upload_TapToContinue), face.line2)
        assertEquals(StripFace.Key.Play, face.key)
        assertEquals(StripFace.Band.Paused, face.band)
    }

    @Test fun waiting() {
        for ((phase, sleeve, line) in listOf(
            Triple(Phase.WaitingWifi, StripFace.Sleeve.Wifi, R.string.Upload_WaitingWifi),
            Triple(Phase.WaitingNetwork, StripFace.Sleeve.Wifi, R.string.Upload_WaitingNetwork),
            Triple(Phase.WaitingListing, StripFace.Sleeve.Upload, R.string.Upload_WaitingService),
            Triple(Phase.WaitingService, StripFace.Sleeve.Upload, R.string.Upload_WaitingService),
        )) {
            val face = of(snapshot(phase))!!
            assertEquals(sleeve, face.sleeve)
            assertEquals(count(412, 1284), face.line1)
            assertEquals(w.of(line), face.line2)
            assertEquals(StripFace.Key.Pause, face.key)
            assertEquals(StripFace.Band.Waiting, face.band)
        }
    }

    @Test fun pausedBySystemAndWaitingForForegroundShowTheTrack() {
        for (phase in listOf(Phase.PausedBySystem, Phase.WaitingForeground)) {
            val face = of(snapshot(phase, current = song))!!
            assertEquals(StripFace.Sleeve.Cover("library:7"), face.sleeve)
            assertEquals("Dancing Queen, ABBA", face.line2)
            assertEquals(StripFace.Band.Cyan, face.band)
        }
    }

    @Test fun storageFull() {
        val face = of(snapshot(Phase.StorageFull))!!
        assertEquals(StripFace.Sleeve.Warning, face.sleeve)
        assertEquals(w.of(R.string.Upload_StorageFullShort), face.line1)
        assertEquals(count(412, 1284), face.line2)
        assertEquals(StripFace.Key.Open, face.key)
        assertEquals(StripFace.Band.Red, face.band)
    }

    @Test fun finished() {
        assertEquals(
            StripFace(StripFace.Sleeve.Check, count(1284, 1284), w.of(R.string.CloudChip_StageDone), StripFace.Key.Dismiss, StripFace.Band.Full, 1.0),
            of(snapshot(Phase.Finished, uploaded = 1270, known = 14)),
        )
        assertEquals(w.of(R.string.Upload_FailedTap, "12"), of(snapshot(Phase.Finished, uploaded = 1260, failed = 12))?.line2)
        assertEquals(w.of(R.string.Upload_FailedTapOne), of(snapshot(Phase.Finished, total = 3, uploaded = 2, known = 0, failed = 1))?.line2)
    }

    @Test fun oneTrackUsesTheOneKey() =
        assertEquals(count(0, 1), of(snapshot(Phase.Uploading, total = 1, uploaded = 0, known = 0, current = song))?.line1)

    @Test fun nothingInThePickShowsNoStrip() {
        assertNull(of(snapshot(Phase.Finished, total = 0, uploaded = 0, known = 0)))
        assertNull(of(UploadSnapshot()))
    }

    @Test fun leavesOnlyWhenFinishedWithoutProblems() {
        assertTrue(StripFace.leavesBySelf(snapshot(Phase.Finished, total = 2, uploaded = 2, known = 0)))
        assertFalse(StripFace.leavesBySelf(snapshot(Phase.Finished, total = 2, uploaded = 1, known = 0, failed = 1)))
        assertFalse(StripFace.leavesBySelf(snapshot(Phase.Uploading)))
        assertFalse(StripFace.leavesBySelf(snapshot(Phase.Finished, total = 0, uploaded = 0, known = 0)))
    }

    @Test fun betweenTwoTracksTheStripKeepsTheLastTrack() {
        assertEquals(StripFace.Sleeve.Cover("library:7"), of(snapshot(Phase.Uploading), last = song)?.sleeve)
        val next = UploadSnapshot.Current("library:8", "SOS", "ABBA", sending = false, fraction = 0.0)
        assertEquals(StripFace.Sleeve.Cover("library:8"), of(snapshot(Phase.Uploading, current = next), last = song)?.sleeve)
    }

    @Test fun theStripTrackIsForgottenWhenTheUploadSettles() {
        val kept = stripTrack(stripTrack(null, snapshot(Phase.Uploading, current = song)), snapshot(Phase.Uploading))
        assertEquals(song, kept)
        assertNull(stripTrack(kept, snapshot(Phase.PausedByPerson)))
    }

    @Test fun aCoverStaysAtLeastTheHold() {
        assertEquals(0L, StripFace.coverWait(null, 10_000))
        assertEquals(StripFace.COVER_HOLD_MS - 300, StripFace.coverWait(9_700, 10_000))
        assertEquals(0L, StripFace.coverWait(5_000, 10_000))
    }

    @Test fun theWaitingRingFollowsTheTrackInProgress() {
        assertEquals(0.5, WelcomeWait.fraction(snapshot(Phase.Uploading, total = 2, failed = 1, current = song))!!, 0.0)
        assertNull(WelcomeWait.fraction(snapshot(Phase.Checking)))
        assertEquals("Dancing Queen, ABBA", WelcomeWait.trackLine(snapshot(Phase.Uploading, current = song)))
        assertNull(WelcomeWait.trackLine(snapshot(Phase.Checking)))
    }

    @Test fun aSongIsOnItsWayUnlessThePickEndedWithNone() {
        assertTrue(WelcomeWait.songComing(snapshot(Phase.Uploading, total = 3, uploaded = 0, known = 0)))
        assertTrue(WelcomeWait.songComing(snapshot(Phase.StorageFull, total = 3, uploaded = 0, known = 0)))
        assertTrue(WelcomeWait.songComing(snapshot(Phase.Finished, total = 3, uploaded = 0, known = 1, failed = 2)))
        assertFalse(WelcomeWait.songComing(snapshot(Phase.Finished, total = 3, uploaded = 0, known = 0, failed = 3)))
        assertFalse(WelcomeWait.songComing(UploadSnapshot()))
    }
}
