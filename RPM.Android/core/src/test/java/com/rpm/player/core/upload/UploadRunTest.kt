package com.rpm.player.core.upload

import com.rpm.player.core.cloud.ApiException
import com.rpm.player.core.cloud.ByteRange
import com.rpm.player.core.cloud.CloudPlaylist
import com.rpm.player.core.cloud.CloudQuota
import com.rpm.player.core.cloud.PlaylistPut
import com.rpm.player.core.cloud.TrackPlaysEntry
import com.rpm.player.core.upload.UploadSnapshot.Phase
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The run around the tracks: the listing, a full store, pause and stop, the network and the permit, sign-out, the
 * lanes, play counts, reports, playlists and the picks the screens count. */
class UploadRunTest {
    private val rig = Rig()
    private val one = "library:1"
    private val two = "library:2"

    private fun allDone() = rig.stored().tracks.all { it.state is TrackState.Done }
    private fun blobs() = rig.log.count { it.startsWith("PUT https://s/blob") }

    /** An engine that is in the foreground and started. */
    private suspend fun started(engine: UploadEngine = rig.engine()): UploadEngine {
        engine.setPermit(true)
        engine.start()
        return engine
    }

    private suspend fun pick(engine: UploadEngine, vararg tracks: QueuedTrack, playlists: List<QueuedPlaylist> = emptyList()) {
        engine.add(tracks.toList(), playlists)
        engine.settled()
    }

    // ── the listing and the quota ──

    @Test fun asksAgainWhenTheListingCannotBeRead() = onThreads {
        rig.queue(rig.song(1))
        val engine = rig.engine()
        val asks = AtomicInteger()
        val phases = CopyOnWriteArrayList<Phase>()
        rig.cloud.onOwnTracks = {
            val ask = asks.incrementAndGet()
            if (ask > 1) phases += engine.snapshot().phase
            if (ask <= 2) throw ApiException.Status(503)
            emptyList()
        }
        rig.run(engine)
        assertEquals(listOf(Phase.WaitingListing, Phase.WaitingListing), phases.toList())
        assertEquals(listOf(5_000L, 10_000L), rig.sleeps.toList())
        assertTrue(allDone())
    }

    @Test fun aFullStoreStopsTheRunAndRoomStartsItAgain() = onThreads {
        rig.queue(rig.song(1), rig.song(2))
        rig.cloud.onQuota = { used(100, of = 100) }
        val engine = rig.run()
        assertEquals(Phase.StorageFull, engine.snapshot().phase)
        assertEquals(1L, rig.stored().neededBytes)
        assertTrue(rig.cloud.inits.isEmpty())

        engine.quotaChanged(used(100, of = 100))
        engine.settled()
        assertEquals(Phase.StorageFull, engine.snapshot().phase)

        rig.cloud.onQuota = { ROOM }
        engine.quotaChanged(ROOM)
        engine.settled()
        assertTrue(allDone())
        assertNull(rig.stored().neededBytes)
        assertEquals(Phase.Finished, engine.snapshot().phase)
    }

    @Test fun aRunSoonAfterTheLastDoesNotReadTheListingAgain() = onThreads {
        rig.queue(rig.song(1))
        val engine = rig.run()
        rig.clock.addAndGet(10 * 60_000)
        pick(engine, rig.song(2))
        assertEquals(1, rig.log.count { it == "ownTracks" })
        rig.clock.addAndGet(31 * 60_000)
        pick(engine, rig.song(3))
        assertEquals(2, rig.log.count { it == "ownTracks" })
        assertTrue(allDone())
    }

    @Test fun aQuotaReadThatFailsKeepsTheQuotaTheUploadKnew() = onThreads {
        rig.queue(rig.song(1))
        val engine = rig.engine()
        engine.quotaChanged(used(5, of = 100))
        rig.cloud.onQuota = { throw ApiException.Status(503) }
        var shown: CloudQuota? = null
        rig.cloud.onBegin = { shown = engine.snapshot().quota; uploadSlot() }
        rig.run(engine)
        assertEquals(used(5, of = 100), shown)
    }

    // ── pause, stop and sign-out ──

    @Test fun pauseCancelsTheBlobPutAndKeepsTheTrackWaiting() = onThreads {
        rig.queue(rig.song(1))
        val engine = rig.engine()
        val paused = AtomicBoolean()
        rig.transfers.on = { if (isBlob(it) && !paused.getAndSet(true)) { engine.pause(); delay(30_000) } }
        rig.run(engine)
        assertEquals(Phase.PausedByPerson, engine.snapshot().phase)
        assertEquals(TrackState.Waiting, rig.state(one))
        assertTrue(rig.cloud.completes.isEmpty())
        assertTrue(rig.stored().pausedByPerson)

        engine.resume()
        engine.settled()
        assertTrue(allDone())
        assertEquals(1, blobs())
        assertFalse(rig.stored().pausedByPerson)
        // A pause uses no try.
        assertTrue(rig.sleeps.isEmpty())
    }

    @Test fun aPauseShowsAtOnceWhileTheStepInProgressFinishes() = onThreads {
        rig.queue(rig.song(1))
        val release = AtomicBoolean()
        rig.cloud.onBegin = { while (!release.get()) delay(2); uploadSlot() }
        val engine = started()
        waitUntil { rig.cloud.inits.isNotEmpty() }
        engine.pause()
        assertEquals(Phase.PausedByPerson, engine.snapshot().phase)
        release.set(true)
        engine.settled()
        assertEquals(TrackState.Waiting, rig.state(one))
    }

    @Test fun aCompleteThatAnsweredIsKeptWhenPauseArrivesDuringIt() = onThreads {
        rig.queue(rig.song(1), rig.song(2))
        val engine = rig.engine()
        rig.cloud.onComplete = { engine.pause(); ROOM }
        rig.run(engine)
        assertTrue(rig.done(one) != null)
        assertEquals(TrackState.Waiting, rig.state(two))
        assertEquals(1, rig.cloud.inits.size)
        assertEquals(Phase.PausedByPerson, engine.snapshot().phase)
        assertEquals(emptyList<String>(), rig.workFiles())
    }

    @Test fun aResumeWhileThePausedRunEndsStartsItAgain() = onThreads {
        rig.queue(rig.song(1, plays = 4), rig.song(2))
        val engine = rig.engine()
        val paused = AtomicBoolean()
        rig.transfers.on = { if (isBlob(it) && rig.cloud.completes.size == 1 && !paused.getAndSet(true)) { engine.pause(); delay(30_000) } }
        // The paused run sends the play counts on its way out; the person resumes during that call.
        rig.cloud.onPlays = { engine.resume() }
        rig.run(engine)
        assertTrue(allDone())
        assertEquals(Phase.Finished, engine.snapshot().phase)
    }

    @Test fun aSystemPauseResumesByItselfInTheForeground() = onThreads {
        rig.queue(rig.song(1))
        val engine = rig.engine()
        val paused = AtomicBoolean()
        rig.transfers.on = { if (isBlob(it) && !paused.getAndSet(true)) { engine.systemPause(); delay(30_000) } }
        rig.run(engine)
        assertEquals(Phase.PausedBySystem, engine.snapshot().phase)
        assertFalse(rig.stored().pausedByPerson)
        engine.setPermit(false)
        engine.setPermit(true)
        engine.settled()
        assertTrue(allDone())
    }

    @Test fun stopDropsWhatHasNotStartedAndKeepsWhatIsInTheCloud() = onThreads {
        rig.queue(rig.song(1), rig.song(2), rig.song(3))
        val engine = rig.engine()
        val sends = AtomicInteger()
        rig.transfers.on = { if (isBlob(it) && sends.incrementAndGet() == 2) { engine.stop(); delay(30_000) } }
        rig.run(engine)
        assertEquals(listOf(one), rig.stored().tracks.map { it.id })
        assertEquals(1, rig.cloud.completes.size)
        assertEquals(Phase.Finished, engine.snapshot().phase)
        assertEquals(emptyList<String>(), rig.workFiles())
    }

    @Test fun endStopsTheCallInFlightAndNothingIsSentAfterIt() = onThreads {
        rig.queue(rig.song(1), rig.song(2))
        val engine = rig.engine()
        var ending: Job? = null
        rig.cloud.onComplete = { ending = CoroutineScope(Dispatchers.Default).launch { engine.end() }; delay(30_000); ROOM }
        started(engine)
        waitUntil { ending != null }
        ending!!.join()
        val sent = rig.log.size
        engine.start()
        engine.resume()
        engine.tryAgain()
        engine.add(listOf(rig.song(3)))
        delay(50)
        assertEquals(sent, rig.log.size)
        assertEquals(listOf(one, two), rig.stored().tracks.map { it.id })
        assertTrue(rig.stored().tracks.all { it.state == TrackState.Waiting })
        // The id is kept, so the next launch sends the track under it again.
        assertEquals("new-id-1", rig.stored().tracks[0].rpmId)
        rig.cloud.onComplete = { ROOM }
        rig.cloud.onBegin = { challengeSlot(byteArrayOf(1), ByteRange(0, 1)) }
        rig.run()
        assertEquals("new-id-1", rig.done(one)?.rpmId)
    }

    /** One track that is uploaded with plays to send and one that fails. The first send of plays fails, so they are
     * sent again at the end of the run, where [atTheEnd] runs inside that last send. */
    private suspend fun runEndingWith(atTheEnd: suspend (UploadEngine) -> Unit): UploadEngine {
        val second = rig.song(2)
        rig.reader.set(second.id) { failure = SourceUnreadable("gone") }
        rig.queue(rig.song(1, plays = 3), second)
        val engine = rig.engine()
        val sends = AtomicInteger()
        rig.cloud.onPlays = {
            when (sends.incrementAndGet()) {
                1 -> throw ApiException.Status(500)
                2 -> atTheEnd(engine)
            }
        }
        rig.run(engine)
        assertEquals(2, sends.get())
        return engine
    }

    @Test fun aStopDuringTheRunsLastSendsDoesNotLeaveTheQueueStuck() = onThreads {
        val engine = runEndingWith { it.stop() }
        assertNotEquals(Phase.Uploading, engine.snapshot().phase)
        rig.reader.set(two) { failure = null }
        engine.tryAgain()
        engine.settled()
        assertTrue(rig.done(two) != null)
    }

    @Test fun aPauseDuringTheRunsLastSendsShowsPaused() = onThreads {
        assertEquals(Phase.PausedByPerson, runEndingWith { it.pause() }.snapshot().phase)
    }

    // ── the network and the permit ──

    @Test fun waitsForWifiWhenMobileDataIsOff() = onThreads {
        rig.queue(rig.song(1))
        rig.reach.value = MOBILE
        val engine = started()
        until(engine) { it.phase == Phase.WaitingWifi }
        assertTrue(rig.cloud.inits.isEmpty())
        rig.reach.value = FREELY
        engine.settled()
        assertTrue(allDone())
    }

    @Test fun goesOnMobileDataWhenTheSwitchIsOn() = onThreads {
        rig.queue(rig.song(1))
        rig.reach.value = MOBILE
        val engine = started()
        until(engine) { it.phase == Phase.WaitingWifi }
        assertFalse(engine.snapshot().overMobileData)
        engine.setOverMobileData(true)
        engine.settled()
        assertTrue(allDone())
        assertTrue(rig.stored().overMobileData)
        assertTrue(engine.snapshot().overMobileData)
    }

    @Test fun turningMobileDataOffStopsTheFileSendingOverIt() = onThreads {
        rig.queue(rig.song(1))
        rig.reach.value = MOBILE
        val engine = rig.engine()
        engine.setOverMobileData(true)
        val off = AtomicBoolean()
        rig.transfers.on = { if (isBlob(it) && !off.getAndSet(true)) { engine.setOverMobileData(false); delay(30_000) } }
        started(engine)
        until(engine) { it.phase == Phase.WaitingWifi }
        assertEquals(0, blobs())
        rig.reach.value = FREELY
        engine.settled()
        assertTrue(allDone())
        assertEquals(1, blobs())
    }

    @Test fun aLostLineCancelsTheFileThatIsSending() = onThreads {
        rig.queue(rig.song(1))
        val first = AtomicBoolean(true)
        rig.transfers.on = { if (isBlob(it) && first.getAndSet(false)) { rig.reach.value = AWAY; delay(30_000) } }
        val engine = started()
        until(engine) { it.phase == Phase.WaitingNetwork }
        rig.reach.value = FREELY
        engine.settled()
        assertTrue(allDone())
        assertTrue(rig.sleeps.isEmpty())
    }

    @Test fun waitsBeforeEachNewTry() = onThreads {
        rig.queue(rig.song(1))
        val refusals = AtomicInteger()
        rig.cloud.onBegin = { if (refusals.incrementAndGet() <= 2) throw ApiException.Status(400) else uploadSlot() }
        rig.run()
        assertTrue(allDone())
        assertEquals(listOf(5_000L, 15_000L), rig.sleeps.toList())
    }

    @Test fun waitsForTheServiceWhenItDoesNotAnswerInsteadOfFailingTheTrack() = onThreads {
        rig.queue(rig.song(1))
        val inits = AtomicInteger()
        rig.cloud.onBegin = { if (inits.incrementAndGet() <= 3) throw ApiException.Status(503) else uploadSlot() }
        // The first ask is the run's own, before the tracks. The next two find the service still down.
        val asks = AtomicInteger()
        rig.cloud.onQuota = { if (asks.incrementAndGet() in 2..3) throw ApiException.Status(503) else ROOM }
        rig.run()
        assertTrue(allDone())
        assertEquals(listOf(5_000L, 15_000L, 5_000L, 10_000L), rig.sleeps.toList())
    }

    @Test fun failsATrackTheServiceRefusesWhileItAnswersOtherCalls() = onThreads {
        rig.queue(rig.song(1), rig.song(2))
        rig.cloud.onBegin = { if (it.title == "Song 1") throw ApiException.Status(500) else uploadSlot() }
        rig.run()
        assertEquals(TrackState.Failed(FailReason.Cloud_FailUnknown, false), rig.state(one))
        assertTrue(rig.done(two) != null)
    }

    @Test fun theseFailuresAreTheServicesNotTheTracks() {
        for (e in listOf(ApiException.Status(503), ApiException.Status(429), ApiException.Unauthorized(), TransferRefused(503), IOException("timed out"))) {
            assertTrue("$e", Faults.isService(e))
        }
        for (e in listOf(ApiException.Status(400), TransferRefused(403), IncompleteAnswer("x"))) assertFalse("$e", Faults.isService(e))
    }

    @Test fun doesNotSpendATryWhileOffline() = onThreads {
        rig.queue(rig.song(1))
        val engine = rig.engine()
        val drops = AtomicInteger()
        rig.transfers.on = {
            if (isBlob(it) && drops.get() < 3) {
                rig.reach.value = AWAY
                drops.incrementAndGet()
                throw IOException("The network connection was lost.")
            }
        }
        started(engine)
        for (drop in 1..3) {
            // The drop first: a snapshot from the wait before it would pass for this one's.
            waitUntil { drops.get() == drop }
            until(engine) { it.phase == Phase.WaitingNetwork }
            rig.reach.value = FREELY
        }
        engine.settled()
        assertTrue(allDone())
        assertTrue(rig.sleeps.isEmpty())
    }

    @Test fun aTrackInTheCloudIsNoLongerInProgressWhileItWaitsForTheTails() = onThreads {
        val songs = (1L..6L).map { rig.song(it) }
        rig.queue(*songs.toTypedArray())
        val release = AtomicBoolean()
        rig.media.onFingerprint = { while (!release.get()) delay(2) }
        val engine = started()
        // The first track's fingerprint is held, so the third is done and waits to hand its own over.
        val stuck = until(engine) { it.uploaded == TAILS_KEPT + 1 && it.current == null }
        delay(50)
        assertEquals(stuck.uploaded, engine.snapshot().uploaded)
        assertEquals(stuck.uploaded * 1000L, engine.snapshot().units.first)
        release.set(true)
        engine.settled()
        assertTrue(allDone())
    }

    @Test fun finishesTheCurrentTrackWithoutAPermitButStartsNoOther() = onThreads {
        rig.queue(rig.song(1), rig.song(2))
        val engine = rig.engine()
        rig.reader.onPrepare = { if (it == one) engine.setPermit(false) }
        started(engine)
        until(engine) { it.phase == Phase.WaitingForeground && !it.finishing }
        assertTrue(rig.done(one) != null)
        assertEquals(1, rig.media.fingerprints.get())
        assertEquals(listOf(one), rig.reader.prepares.toList())
        engine.setPermit(true)
        engine.settled()
        assertTrue(allDone())
    }

    // ── the lanes ──

    @Test fun theNextTrackIsPreparedWhileTheCurrentOneSends() = onThreads {
        rig.queue(rig.song(1), rig.song(2))
        val first = AtomicBoolean(true)
        rig.transfers.on = { if (isBlob(it) && first.getAndSet(false)) waitUntil { two in rig.reader.prepares } }
        rig.run()
        assertTrue(allDone())
        assertEquals(listOf(one, two), rig.reader.prepares.toList())
    }

    @Test fun atMostTwoTailsWaitSoFewWorkFilesAreKept() = onThreads {
        rig.queue(*(1L..5L).map { rig.song(it) }.toTypedArray())
        val open = AtomicBoolean()
        rig.media.onFingerprint = { while (!open.get()) delay(2) }
        val engine = started()
        waitUntil { rig.cloud.completes.size == 3 }
        delay(50)
        assertEquals(3, rig.cloud.inits.size)
        assertEquals(0, rig.media.fingerprints.get())
        assertNotEquals(Phase.Finished, engine.snapshot().phase)
        open.set(true)
        engine.settled()
        assertTrue(allDone())
        assertEquals(5, rig.media.fingerprints.get())
        assertEquals(emptyList<String>(), rig.workFiles())
    }

    @Test fun theRunShowsTheNetworkWaitOfItsLastTail() = onThreads {
        val song = rig.song(1)
        rig.reader.set(song.id) { cover = Picture(byteArrayOf(1, 2), "image/png") }
        rig.queue(song)
        val open = AtomicBoolean()
        rig.cloud.onArtSlot = { while (!open.get()) delay(2); "https://s/art" }
        val engine = started()
        until(engine) { it.finishing && it.current == null }
        rig.reach.value = AWAY
        open.set(true)
        until(engine) { it.phase == Phase.WaitingNetwork && it.finishing }
        rig.reach.value = FREELY
        engine.settled()
        assertTrue("PUT https://s/art" in rig.log)
        assertEquals(Phase.Finished, engine.snapshot().phase)
    }

    @Test fun aTrackPreparedAheadThatFailsFailsWithItsOwnReason() = onThreads {
        val second = rig.song(2)
        rig.reader.set(second.id) { failure = MediaFailure("Invalid data found when processing input") }
        rig.queue(rig.song(1), second)
        rig.run()
        assertTrue(rig.done(one) != null)
        assertEquals(TrackState.Failed(FailReason.Cloud_FailUnreadable, true), rig.state(two))
        assertEquals(emptyList<String>(), rig.workFiles())
    }

    @Test fun sendsTheReportsEightToARequestWithoutHoldingUpTheTracks() = onThreads {
        rig.queue(*(1L..10L).map { rig.song(it) }.toTypedArray())
        rig.media.print = Fingerprint(List(420) { 1 }, 200.0)
        val open = AtomicBoolean()
        rig.cloud.onReports = { while (!open.get()) delay(2) }
        val engine = started()
        waitUntil { rig.cloud.completes.size == 10 }
        assertTrue(rig.cloud.reports.isEmpty())
        open.set(true)
        engine.settled()
        assertEquals(listOf(8, 2), rig.cloud.reports.map { it.size })
    }

    // ── what goes along with the tracks ──

    @Test fun sendsThePlayCountsInTheTagsAfterEachRecord() = onThreads {
        rig.queue(rig.song(1, plays = 5), rig.song(2, plays = 2), rig.song(3, "Voulez-Vous", 1, plays = 7), rig.song(4, "Voulez-Vous", 2))
        rig.run()
        assertEquals(
            listOf(
                "import:file-tags:phone" to listOf(TrackPlaysEntry("new-id-1", 5, 0), TrackPlaysEntry("new-id-2", 2, 0)),
                "import:file-tags:phone" to listOf(TrackPlaysEntry("new-id-3", 7, 0)),
            ),
            rig.cloud.plays.toList(),
        )
        assertTrue(rig.stored().tracks.all { t -> (t.state as TrackState.Done).track.let { it.plays == 0 || it.playsSent } })
    }

    private fun finished(id: Long, rpmId: String) = rig.song(id).copy(
        rpmId = rpmId,
        state = TrackState.Done(DoneTrack(rpmId, "f".repeat(64), false, StoredCopy(rpmId, "abba|arrival", id.toInt(), 0))),
    )

    @Test fun createsEachPlaylistWithTheTracksThatMadeIt() = onThreads {
        val songs = listOf(rig.song(1), rig.song(2), rig.song(3))
        rig.reader.set(two) { failure = MediaFailure("Invalid data found when processing input") }
        rig.queue(
            *songs.toTypedArray(),
            playlists = listOf(
                QueuedPlaylist("p1", "Road", listOf(one, two, one)),
                QueuedPlaylist("p2", "Kitchen", listOf("library:3")),
                QueuedPlaylist("p3", "Party", listOf("library:3", one)),
            ),
        )
        rig.cloud.onOwnPlaylists = {
            listOf(CloudPlaylist("twin", "kitchen (this phone)", listOf("new-id-2"), updatedAt = 3), CloudPlaylist("mine", "Party", listOf("x"), updatedAt = 4))
        }
        rig.run()
        val puts = rig.cloud.playlistsPut
        assertEquals(listOf("Road", "Party (this phone)"), puts.map { it.second.name })
        assertEquals(listOf(listOf("new-id-1", "new-id-1"), listOf("new-id-2", "new-id-1")), puts.map { it.second.trackIds })
        assertEquals(listOf(0L, 0L), puts.map { it.second.ifUnchangedSince })
        assertEquals(listOf(puts[0].first, "twin", puts[1].first), rig.stored().playlists.map { it.playlistId })
    }

    @Test fun makesAPlaylistOnlyOnceOneOfItsTracksIsInTheCloud() = onThreads {
        val song = rig.song(1)
        rig.reader.set(song.id) { failure = SourceUnreadable("gone") }
        rig.queue(song, playlists = listOf(QueuedPlaylist("p1", "Road", listOf(song.id))))
        val engine = rig.run()
        assertTrue(rig.cloud.playlistsPut.isEmpty())
        rig.reader.set(song.id) { failure = null }
        engine.tryAgain()
        engine.settled()
        assertEquals(listOf(rig.done(one)?.rpmId), rig.cloud.playlistsPut.single().second.trackIds)
    }

    private fun halfMade() = rig.queue(
        finished(1, "r1"), rig.song(2),
        playlists = listOf(QueuedPlaylist("p1", "Road", listOf(two, one), playlistId = "pl-1", entries = listOf("r1"))),
    )

    @Test fun fillsInAPlaylistItMadeWhileNobodyChangedIt() = onThreads {
        halfMade()
        rig.cloud.onOwnPlaylists = { listOf(CloudPlaylist("pl-1", "Road trip", listOf("r1"), listOf("Cars"), 5)) }
        rig.run()
        val put = rig.cloud.playlistsPut.single().second
        assertEquals(listOf("new-id-1", "r1"), put.trackIds)
        assertEquals("Road trip" to listOf("Cars"), put.name to put.folder)
        assertEquals(5L, put.ifUnchangedSince)
        assertEquals(listOf("new-id-1", "r1"), rig.stored().playlists.single().entries)
    }

    @Test fun appendsToAPlaylistThePersonChanged() = onThreads {
        halfMade()
        rig.cloud.onOwnPlaylists = { listOf(CloudPlaylist("pl-1", "Road", listOf("r1", "x"), updatedAt = 5)) }
        rig.run()
        assertEquals(listOf("r1", "x", "new-id-1"), rig.cloud.playlistsPut.single().second.trackIds)
        assertEquals(listOf("r1", "new-id-1"), rig.stored().playlists.single().entries)
    }

    @Test fun writesAPlaylistAgainOverAChangeMadeMeanwhile() = onThreads {
        halfMade()
        rig.cloud.onOwnPlaylists = { listOf(CloudPlaylist("pl-1", "Road", listOf("r1"), updatedAt = 5)) }
        val writes = AtomicInteger()
        rig.cloud.onPutPlaylist = { _, _ ->
            if (writes.incrementAndGet() == 1) PlaylistPut.Conflict(CloudPlaylist("pl-1", "Road", listOf("r1", "y"), updatedAt = 9)) else PlaylistPut.Written(10)
        }
        rig.run()
        assertEquals(listOf(listOf("new-id-1", "r1"), listOf("r1", "y", "new-id-1")), rig.cloud.playlistsPut.map { it.second.trackIds })
        assertEquals(listOf(5L, 9L), rig.cloud.playlistsPut.map { it.second.ifUnchangedSince })
    }

    // ── the picks ──

    @Test fun aNewPickCountsOnlyItsOwnTracks() = onThreads {
        val engine = rig.engine()
        engine.setPermit(true)
        pick(engine, rig.song(1), rig.song(2), rig.song(3))
        assertEquals(3, engine.snapshot().total)
        pick(engine, rig.song(4), rig.song(5))
        val now = engine.snapshot()
        assertEquals(listOf(2, 2, 0), listOf(now.total, now.uploaded, now.known))
        assertEquals(Phase.Finished, now.phase)
        assertEquals(listOf("library:5", "library:4"), engine.doneRows().map { it.trackId })
        assertEquals(5, rig.stored().tracks.size)
    }

    @Test fun tracksAddedWhileARunGoesJoinItsPickOnce() = onThreads {
        rig.queue(rig.song(1), rig.song(2))
        val engine = rig.engine()
        // Without the permit the run waits before its first track, so these tracks are still waiting.
        engine.start()
        engine.add(listOf(rig.song(1), rig.song(3)))
        assertEquals(3, engine.snapshot().total)
        assertEquals(listOf(one, two, "library:3"), engine.waitingTracks().map { it.id })
        val waiting = engine.waitingRows(2)
        assertEquals(listOf(one, two) to 3, waiting.rows.map { it.trackId } to waiting.count)
        engine.setPermit(true)
        engine.settled()
        assertEquals(3, engine.snapshot().uploaded)
        assertEquals(UploadWaiting(), engine.waitingRows(50))
    }

    @Test fun aTrackOfAnEarlierPickIsQueuedAgain() = onThreads {
        val engine = rig.engine()
        engine.setPermit(true)
        pick(engine, rig.song(1), rig.song(2))
        val rpmId = rig.done(one)!!.rpmId
        pick(engine, rig.song(1))
        assertEquals(listOf(two, one), rig.stored().tracks.map { it.id })
        assertEquals(rpmId, rig.done(one)?.rpmId)
        assertTrue(rig.done(one)!!.known)
        assertEquals(1 to 1, engine.snapshot().let { it.total to it.known })
        assertEquals(2, rig.cloud.inits.size)
    }

    @Test fun endPickClearsTheCountsAndKeepsTheTracks() = onThreads {
        val engine = rig.engine()
        engine.setPermit(true)
        pick(engine, rig.song(1), rig.song(2), playlists = listOf(QueuedPlaylist("p", "Mix", listOf(one, two))))
        engine.endPick()
        assertEquals(0, engine.snapshot().total)
        assertEquals(2, rig.stored().tracks.size)
        // The playlist still finds its tracks: a later pick does not write it again.
        pick(engine, rig.song(3))
        assertEquals(1, rig.cloud.playlistsPut.size)
    }

    @Test fun endPickDoesNothingWhileTracksWait() = onThreads {
        rig.queue(rig.song(1), rig.song(2))
        val engine = rig.engine()
        engine.start()
        engine.endPick()
        assertEquals(2, engine.snapshot().total)
        engine.end()
    }

    @Test fun aFinishedPickIsShownAgainAfterARelaunch() = onThreads {
        val engine = rig.engine()
        engine.setPermit(true)
        pick(engine, rig.song(1))
        engine.endPick()
        val broken = rig.song(3)
        rig.reader.set(broken.id) { failure = MediaFailure("Invalid data found when processing input") }
        pick(engine, rig.song(2), broken)
        val again = rig.engine().snapshot()
        assertEquals(Phase.Finished, again.phase)
        assertEquals(2 to 1, again.total to again.uploaded)
        assertEquals(engine.snapshot().failed, again.failed)
        // A new launch counts its own sent audio from 0, and the pick's as before.
        assertEquals(0L to 3L, again.sentBytes to again.pickSentBytes)
    }

    @Test fun tryAgainTakesOnlyThisPicksPassingFailures() = onThreads {
        val mayPass = TrackState.Failed(FailReason.Cloud_FailUnknown, false)
        val never = TrackState.Failed(FailReason.Cloud_FailUnreadable, true)
        val tracks = listOf(rig.song(1).copy(state = mayPass), rig.song(2).copy(state = mayPass), rig.song(3).copy(state = never))
        rig.store.save(UploadQueue("acc-1", tracks, pickStart = 1))
        val engine = rig.run()
        assertTrue(rig.cloud.inits.isEmpty())
        engine.tryAgain()
        engine.settled()
        assertEquals(mayPass, rig.state(one))
        assertTrue(rig.done(two) != null)
        assertEquals(never, rig.state("library:3"))
    }

    @Test fun chooseDropsWaitingTracksAndTheRoomTheyWaitedFor() = onThreads {
        rig.queue(rig.song(1), rig.song(2), rig.song(3))
        rig.cloud.onQuota = { used(100, of = 100) }
        val engine = rig.run()
        assertTrue(rig.stored().neededBytes != null)
        engine.choose(listOf(rig.song(2), rig.song(4)))
        engine.settled()
        assertEquals(listOf(two, "library:4"), rig.stored().tracks.map { it.id })
        assertEquals(Phase.StorageFull, engine.snapshot().phase)
        assertEquals(2, rig.log.count { it == "quota" })
    }

    @Test fun theSnapshotNamesTheSource() = onThreads {
        val file = QueuedTrack(TrackOrigin.File("content://a"), "a.mp3", null)
        val cases = listOf(
            emptyList<QueuedTrack>() to UploadSnapshot.Source.None, listOf(libraryTrack(1)) to UploadSnapshot.Source.Library,
            listOf(file) to UploadSnapshot.Source.Files, listOf(libraryTrack(1), file) to UploadSnapshot.Source.Both,
        )
        for ((tracks, source) in cases) {
            val rig = Rig()
            rig.queue(*tracks.toTypedArray())
            assertEquals(source, rig.engine().snapshot().source)
        }
    }

    @Test fun theSnapshotShowsTheRunAsSoonAsItStarts() = onThreads {
        rig.queue(rig.song(1))
        val engine = rig.run()
        val open = AtomicBoolean()
        rig.transfers.on = { while (!open.get()) delay(2) }
        engine.add(listOf(rig.song(2)))
        assertFalse(engine.snapshot().phase.settled)
        assertTrue(engine.snapshot().wantsBackground)
        open.set(true)
        engine.settled()
        assertEquals(Phase.Finished, engine.snapshot().phase)
        assertFalse(engine.snapshot().wantsBackground)
    }
}
