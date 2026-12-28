package com.rpm.player.core.upload

import com.rpm.player.core.cloud.ApiException
import com.rpm.player.core.cloud.ByteRange
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One track through the engine: the web importer's upload sequence, and the phone's own cases. */
class UploadTrackTest {
    private val rig = Rig()
    private val one = "library:1"
    private val two = "library:2"

    @Test fun runsTheStepsInTheDesktopOrderAndCountsTheTrackAtComplete() = onThreads {
        val song = rig.arrival()
        rig.reader.set(song.id) { cover = Picture(byteArrayOf(1, 2), "image/png") }
        rig.queue(song)
        var doneAtArt = false
        rig.cloud.onArtSlot = { doneAtArt = rig.done(one) != null; "https://s/art" }

        rig.run()

        assertEquals(
            listOf(
                "begin", "PUT https://s/sidecar", "PUT https://s/blob sum", "complete", "artSlot", "PUT https://s/art",
            ),
            rig.steps(),
        )
        assertTrue(doneAtArt)
        // The phone encodes nothing, so the server is asked for the 128 kbit/s rendition.
        assertTrue(rig.cloud.completes.single().wantsRendition)
        assertEquals("new-id-1", rig.done(one)?.rpmId)
        assertFalse(rig.done(one)!!.known)
        assertEquals(1, rig.reader.closes.get())
        assertEquals(emptyList<String>(), rig.workFiles())
    }

    @Test fun theRequestsDescribeTheTrack() = onThreads {
        val song = rig.arrival(track = 3)
        rig.reader.set(song.id) { cover = Picture(byteArrayOf(1, 2), "image/png") }
        rig.queue(song)
        rig.run()

        val begun = rig.cloud.inits.single()
        assertEquals("a".repeat(64), begun.sha256)
        assertEquals(3L to 8L, begun.canonicalSize to begun.originalSize)
        assertEquals("ABBA/Arrival/03 - Song.m4a", begun.relativePath)
        val sidecar = Json.parseToJsonElement(rig.transfers.sent["https://s/sidecar"]!!.decodeToString()).jsonObject
        assertEquals("new-id-1", sidecar["RpmId"]?.jsonPrimitive?.content)
        assertEquals("AQI=", sidecar["Art"]?.jsonPrimitive?.content)
        val complete = rig.cloud.completes.single()
        assertEquals(3, complete.tags.trackNumber)
        // Zero: the server stores its own time, so the record shows in Recently added.
        assertEquals(0L, complete.addedAt)
        assertArrayEquals(byteArrayOf(1, 2, 3), rig.transfers.sent["https://s/blob"])
    }

    @Test fun aFileWithNoTitleTagIsListedUnderItsNameAndTheSidecarStaysAsTheFileIs() = onThreads {
        val song = libraryTrack(1, "09 - Winner")
        rig.reader.set(song.id) { tags = TrackTags(TagField.DurationSeconds to TagValue.Real(200.0)) }
        rig.queue(song)
        rig.run()
        assertEquals("09 - Winner", rig.cloud.inits.single().title)
        assertEquals("09 - Winner", rig.cloud.completes.single().title)
        assertEquals("Unknown Artist/09 - Winner.m4a", rig.cloud.completes.single().relativePath)
        assertNull(Json.parseToJsonElement(rig.transfers.sent["https://s/sidecar"]!!.decodeToString()).jsonObject["Title"])
    }

    @Test fun provesPossessionInsteadOfUploadingWhenTheStoreHasTheBytes() = onThreads {
        rig.queue(rig.arrival())
        rig.cloud.onBegin = { challengeSlot(byteArrayOf(7, 7), ByteRange(1, 2)) }
        rig.run()
        assertEquals(listOf(listOf(sha256(byteArrayOf(7, 7, 2, 3)))), rig.cloud.proofs.toList())
        assertEquals(listOf("begin", "PUT https://s/sidecar", "prove", "complete"), rig.steps().take(4))
        assertTrue(rig.done(one) != null)
    }

    @Test fun doesNotStoreAudioTheAccountHoldsOnTheSameRecord() = onThreads {
        rig.queue(rig.arrival())
        rig.cloud.onOwnTracks = { listOf(stored("best-of", "The Best of ABBA", 19), stored("on-arrival")) }
        rig.run()
        assertEquals(listOf("verify on-arrival"), rig.steps())
        assertEquals("on-arrival", rig.done(one)?.rpmId)
        assertTrue(rig.done(one)!!.known)
    }

    @Test fun uploadsWhenTheStoreNoLongerHasIt() = onThreads {
        rig.queue(rig.arrival())
        rig.cloud.onOwnTracks = { listOf(stored("old-id")) }
        rig.cloud.onVerify = { mapOf("old-id" to false) }
        rig.run()
        assertEquals(listOf("verify old-id", "begin"), rig.steps().take(2))
        assertFalse(rig.done(one)!!.known)
    }

    @Test fun theSameAudioOnAnotherRecordIsATrackOfItsOwn() = onThreads {
        rig.queue(rig.arrival())
        rig.cloud.onOwnTracks = { listOf(stored("best-of", "The Best of ABBA", 19)) }
        rig.run()
        assertEquals("new-id-1", rig.cloud.inits.single().rpmId)
    }

    @Test fun countsTheSameSongWithinOneSecondAsAlreadyThere() = onThreads {
        rig.queue(rig.arrival())
        rig.cloud.onOwnTracks = { listOf(stored("desktop", sha256 = "d".repeat(64), seconds = 200.6)) }
        rig.run()
        assertEquals(listOf("verify desktop"), rig.steps())
        assertTrue(rig.done(one)!!.known)
    }

    @Test fun findsTheSameAudioTwiceInOneQueue() = onThreads {
        rig.queue(rig.arrival(1), rig.arrival(2))
        rig.run()
        assertEquals(1, rig.cloud.inits.size)
        assertEquals("new-id-1", rig.done(two)?.rpmId)
        assertTrue(rig.done(two)!!.known)
    }

    @Test fun keepsAnIdAlreadyInTheFileOrChosenBefore() = onThreads {
        val song = rig.arrival()
        rig.reader.set(song.id) { tags = tags.with(TagField.RpmId to TagValue.Text("0F8FAD5B-D9CB-469F-A165-70867728950E")) }
        rig.queue(song)
        var savedAtInit: String? = null
        rig.cloud.onBegin = { savedAtInit = rig.stored().tracks[0].rpmId; uploadSlot() }
        rig.run()
        assertEquals("0f8fad5b-d9cb-469f-a165-70867728950e", rig.cloud.inits.single().rpmId)
        assertEquals("0f8fad5b-d9cb-469f-a165-70867728950e", savedAtInit)

        val again = Rig()
        again.queue(again.arrival().copy(rpmId = "kept-id"))
        again.run()
        assertEquals("kept-id", again.cloud.inits.single().rpmId)
    }

    @Test fun aTrackWhoseCompleteAnsweredBeforeTheAppEndedIsUploadedAndGetsItsCover() = onThreads {
        val song = rig.arrival().copy(rpmId = "mine-1")
        rig.reader.set(song.id) { cover = Picture(byteArrayOf(1, 2), "image/png") }
        rig.queue(song)
        rig.cloud.onOwnTracks = { listOf(stored("mine-1")) }
        rig.run()
        assertEquals("mine-1", rig.done(one)?.rpmId)
        assertFalse(rig.done(one)!!.known)
        assertTrue(rig.cloud.inits.isEmpty())
        assertTrue("PUT https://s/art" in rig.log)
    }

    // ── storage ──

    @Test fun stopsWithStorageFullBeforeInitWhenTheTrackDoesNotFit() = onThreads {
        rig.queue(rig.arrival())
        rig.cloud.onQuota = { used(99_999_999, of = 100_000_000) }
        rig.run()
        assertEquals(emptyList<String>(), rig.steps())
        assertEquals(TrackState.Waiting, rig.state(one))
        assertEquals(3L, rig.stored().neededBytes)
    }

    @Test fun aFullAccountStillFindsATrackItHolds() = onThreads {
        rig.queue(rig.arrival())
        rig.cloud.onOwnTracks = { listOf(stored("there")) }
        rig.cloud.onQuota = { used(100, of = 100) }
        rig.run()
        assertEquals("there", rig.done(one)?.rpmId)
        assertNull(rig.stored().neededBytes)
    }

    @Test fun anUnlimitedAccountHasRoom() = onThreads {
        rig.queue(rig.arrival())
        rig.cloud.onQuota = { used(100, of = 50, unlimited = true) }
        rig.run()
        assertTrue(rig.done(one) != null)
    }

    @Test fun turnsA402IntoStorageFull() = onThreads {
        rig.queue(rig.arrival())
        rig.cloud.onBegin = { throw ApiException.Status(402) }
        val engine = rig.run()
        assertEquals(1, rig.cloud.inits.size)
        assertEquals(UploadSnapshot.Phase.StorageFull, engine.snapshot().phase)
        assertEquals(3L, rig.stored().neededBytes)
    }

    // ── failures ──

    @Test fun failsAnUnreadableFileAtOnceWithoutRetrying() = onThreads {
        rig.queue(rig.arrival())
        rig.media.failure = MediaFailure("Invalid data found when processing input")
        rig.run()
        assertEquals(TrackState.Failed(FailReason.Cloud_FailUnreadable, true), rig.state(one))
        assertEquals(1, rig.media.canonicalCalls.get())
        assertEquals(emptyList<String>(), rig.workFiles())
    }

    @Test fun triesADroppedUploadAgain() = onThreads {
        rig.queue(rig.arrival())
        val drops = AtomicInteger()
        rig.transfers.on = { if (isBlob(it) && drops.getAndIncrement() == 0) throw IOException("The network connection was lost.") }
        rig.run()
        assertEquals(2, rig.cloud.inits.size)
        assertTrue(rig.done(one) != null)
    }

    @Test fun failsATrackWhoseSourceIsGoneAfterThreeTriesAndGoesOn() = onThreads {
        val gone = rig.arrival(1)
        rig.reader.set(gone.id) { failure = SourceUnreadable("gone") }
        rig.queue(gone, rig.song(2))
        rig.run()
        assertEquals(TrackState.Failed(FailReason.Cloud_FailUnknown, false), rig.state(one))
        assertEquals(3, rig.reader.prepares.count { it == gone.id })
        assertTrue(rig.done(two) != null)
    }

    @Test fun asksForANewAddressWhenTheOldOneHasExpired() = onThreads {
        rig.queue(rig.arrival())
        val calls = AtomicInteger()
        rig.cloud.onBegin = {
            val call = calls.incrementAndGet()
            if (call == 1) rig.clock.addAndGet(900_000)
            uploadSlot("$call")
        }
        rig.run()
        assertEquals(listOf("PUT https://s/sidecar2", "PUT https://s/blob2 sum"), rig.steps().filter { "sidecar" in it || "blob" in it })
    }

    @Test fun asksForANewAddressWhenAWaitForWifiOutlastedIt() = onThreads {
        rig.queue(rig.arrival())
        val calls = AtomicInteger()
        rig.cloud.onBegin = { uploadSlot("${calls.incrementAndGet()}") }
        rig.transfers.on = { if (it == "https://s/sidecar1") rig.reach.value = MOBILE }
        val engine = rig.engine()
        engine.setPermit(true)
        engine.start()
        until(engine) { it.phase == UploadSnapshot.Phase.WaitingWifi }
        rig.clock.addAndGet(900_000)
        rig.reach.value = FREELY
        engine.settled()
        assertEquals(listOf("PUT https://s/blob2 sum"), rig.steps().filter { "blob" in it })
        assertTrue(rig.done(one) != null)
    }

    // ── what follows complete ──

    @Test fun aCoverTheServerDoesNotSignForIsSentAsAJpegOrNotAtAll() = onThreads {
        val song = rig.arrival()
        rig.reader.set(song.id) { cover = Picture(byteArrayOf(1), "image/gif") }
        rig.queue(song)
        rig.run()
        assertFalse("artSlot" in rig.log)
        assertTrue(rig.done(one) != null)

        val other = Rig()
        val gif = other.arrival()
        other.reader.set(gif.id) { cover = Picture(byteArrayOf(1, 2), "image/gif") }
        other.queue(gif)
        other.run()
        assertArrayEquals(byteArrayOf(-1, -40, -1), other.transfers.sent["https://s/art"])
    }

    @Test fun countsATrackAsUploadedEvenIfItsTailFails() = onThreads {
        val song = rig.arrival()
        rig.reader.set(song.id) { cover = Picture(byteArrayOf(1), "image/jpeg") }
        rig.queue(song)
        rig.cloud.onArtSlot = { throw ApiException.Status(500) }
        rig.media.onFingerprint = { throw MediaFailure("Invalid data found when processing input") }
        rig.run()
        assertTrue(rig.done(one) != null)
        assertEquals(1, rig.cloud.inits.size)
    }

    @Test fun sendsTheCoverOncePerRecordAndAgainWhenItWasNotSent() = onThreads {
        val songs = listOf(rig.song(1), rig.song(2), rig.song(3))
        for (song in songs) rig.reader.set(song.id) { cover = Picture(byteArrayOf(1, 2), "image/png") }
        rig.queue(*songs.toTypedArray())
        val puts = AtomicInteger()
        rig.transfers.on = { if (it.endsWith("/art") && puts.incrementAndGet() == 1) throw TransferRefused(500) }
        rig.run()
        assertEquals(2, rig.log.count { it == "artSlot" })
    }

    @Test fun nothingOverTwelveMebibytesIsSentAsACover() = onThreads {
        val song = rig.arrival()
        rig.reader.set(song.id) { cover = Picture(ByteArray(12 * 1024 * 1024 + 1), "image/jpeg") }
        rig.queue(song)
        rig.run()
        assertFalse("artSlot" in rig.log)
    }

    @Test fun clearsWorkFilesAnEarlierLaunchLeft() = onThreads {
        val left = File(rig.work, "0011").apply { mkdirs() }
        File(left, "canonical.m4a").writeBytes(byteArrayOf(1))
        rig.queue(rig.arrival())
        rig.run()
        assertFalse(left.exists())
    }
}
