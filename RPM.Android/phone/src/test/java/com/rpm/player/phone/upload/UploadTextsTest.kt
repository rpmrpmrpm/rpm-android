package com.rpm.player.phone.upload

import com.rpm.player.core.R
import com.rpm.player.core.cloud.CloudQuota
import com.rpm.player.core.upload.FailReason
import com.rpm.player.core.upload.QueuedTrack
import com.rpm.player.core.upload.TrackOrigin
import com.rpm.player.core.upload.UploadSnapshot
import com.rpm.player.core.upload.UploadSnapshot.Phase
import com.rpm.player.phone.settings.bytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The texts of the upload sheet, the welcome's music step and the Add music sheet. */
class UploadTextsTest {
    private val w = TestWords
    private fun failed(n: Int, reason: FailReason, permanent: Boolean) = List(n) { UploadSnapshot.Failed("$reason$it", "$reason $it", reason, permanent) }
    private fun quota(used: Long, of: Long, unlimited: Boolean = false) = CloudQuota(usedBytes = used, quotaBytes = of, fileCount = 0, unlimited = unlimited)

    @Test fun sizes() {
        val s = UploadSnapshot(Phase.Uploading, total = 10, pickSentBytes = 100, bytesLeft = 200)
        assertEquals(w.of(R.string.Upload_SizeOf, bytes(100), bytes(300)), SheetText.sizes(s, null, w))
        assertEquals(w.of(R.string.Upload_SizeLeft, bytes(100), bytes(300), "35 min"), SheetText.sizes(s, 2_100.0 - 59, w))
        assertEquals(w.of(R.string.Upload_SizeLeft, bytes(100), bytes(300), "1 min"), SheetText.sizes(s, 10.0, w))
    }

    @Test fun failuresGroupByReasonPermanentFirst() {
        val groups = SheetText.groups(
            failed(2, FailReason.Cloud_FailUnknown, false) + failed(7, FailReason.Cloud_FailUnreadable, true) + failed(3, FailReason.Cloud_FailChannels, true), w,
        )
        assertEquals(listOf(FailReason.Cloud_FailUnreadable, FailReason.Cloud_FailChannels, FailReason.Cloud_FailUnknown), groups.map { it.reason })
        assertEquals(w.of(R.string.Upload_ReasonCount, w.of(R.string.Cloud_FailUnreadable), "7"), groups[0].title)
        assertEquals(listOf("Cloud_FailUnreadable 0", "Cloud_FailUnreadable 1"), groups[0].titles)
        assertEquals(w.of(R.string.Upload_AndMore, "5"), groups[0].more)
        assertNull(groups[0].line)
        assertEquals(w.of(R.string.Upload_ChannelsLine), groups[1].line)
        assertFalse(groups[1].tryAgain)
        assertEquals(w.of(R.string.Upload_TryAgainLine), groups[2].line)
        assertTrue(groups[2].tryAgain)
        assertNull(groups[2].more)
    }

    @Test fun aFullStoreShowsTheUploadsQuotaBeforeTheAccounts() {
        val account = quota(400, 100_000)
        val upload = quota(100_000, 100_000)
        assertEquals(account, SheetText.storeQuota(UploadSnapshot(Phase.StorageFull), account))
        assertEquals(upload, SheetText.storeQuota(UploadSnapshot(Phase.StorageFull, quota = upload), account))
    }

    @Test fun theSheetSaysWhyNothingIsSent() {
        fun status(phase: Phase) = SheetText.status(UploadSnapshot(phase, total = 10), w)
        assertEquals(w.of(R.string.CloudChip_SummaryPreparingUpload), status(Phase.Checking))
        assertEquals(w.of(R.string.Upload_WaitingWifi), status(Phase.WaitingWifi))
        assertEquals(w.of(R.string.Upload_WaitingNetwork), status(Phase.WaitingNetwork))
        assertEquals(w.of(R.string.Upload_WaitingService), status(Phase.WaitingListing))
        assertEquals(w.of(R.string.Upload_WaitingService), status(Phase.WaitingService))
        assertNull(status(Phase.Uploading))
        assertNull(status(Phase.PausedByPerson))
    }

    @Test fun theLibraryTileSaysWhatCanBeUploaded() {
        assertEquals(listOf(w.of(R.string.Upload_LibraryAccess)), SetupText.libraryLines(null, MusicAccess.NotAsked, w))
        assertEquals(listOf(w.of(R.string.Upload_LibraryAccess)), SetupText.libraryLines(null, MusicAccess.Refused, w))
        assertEquals(emptyList<String>(), SetupText.libraryLines(null, MusicAccess.Granted, w))
        assertEquals(listOf(w.of(R.string.Upload_TracksSize, number(1284), bytes(5_000_000))), SetupText.libraryLines(LibraryCount(1284, 5_000_000), MusicAccess.Granted, w))
    }

    @Test fun filesLine() {
        assertNull(SetupText.filesLine(null, w))
        assertNull(SetupText.filesLine(FilePickResult(emptyList(), 2, emptyMap()), w))
        val track = QueuedTrack(TrackOrigin.File("content://a"), "a.flac", null)
        assertEquals(w.of(R.string.Upload_TracksSizeOne, bytes(2_000_000)), SetupText.filesLine(FilePickResult(listOf(track), 0, mapOf(track.id to 2_000_000L)), w))
    }

    @Test fun usedAfterAddsThePick() {
        assertEquals(w.of(R.string.Upload_UsedAfter, bytes(1_500), bytes(25_000)), SetupText.usedAfter(quota(1_000, 25_000), 500, w))
        assertNull(SetupText.usedAfter(null, 500, w))
        assertNull(SetupText.usedAfter(quota(1_000, 0, unlimited = true), 500, w))
    }

    @Test fun theUploadKeyCounts() {
        assertEquals(w.of(R.string.Upload_UploadCount, "0"), SetupText.uploadKey(0, w))
        assertEquals(w.of(R.string.Upload_UploadCountOne), SetupText.uploadKey(1, w))
        assertEquals(w.of(R.string.Upload_UploadCount, number(1284)), SetupText.uploadKey(1284, w))
    }
}
