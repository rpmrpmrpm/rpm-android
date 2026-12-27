package com.rpm.player.core.upload

import com.rpm.player.core.library.CloudAlbum
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The queue's file, the order it is uploaded in, and the albums that are still coming in. */
class UploadQueueTest {
    private val folder: File = Files.createTempDirectory("uploads").toFile()
    private val uploads = File(folder, "uploads")
    private val file = File(uploads, "acc-1.json")
    private val changes = File(uploads, "acc-1.changes")

    private fun store(limit: Int = 1000) = UploadStore(folder, "acc-1", limit)
    private fun picked(uri: String) = QueuedTrack(TrackOrigin.File(uri), uri, null)
    private fun two() = UploadQueue("acc-1", listOf(libraryTrack(1, "Jóga"), libraryTrack(2, "Hunter")))
    private fun done(id: String) = TrackState.Done(DoneTrack(id, "a".repeat(64), known = false, copy = StoredCopy(id)))
    private fun UploadQueue.changed(at: Int, body: (QueuedTrack) -> QueuedTrack) = copy(tracks = tracks.mapIndexed { i, t -> if (i == at) body(t) else t })

    // ── the file ──

    @Test fun keepsTheQueueAcrossLaunches() {
        val first = libraryTrack(Long.MAX_VALUE - 5, "Jóga", "Homogenic", 3).copy(
            rpmId = "r1",
            state = TrackState.Done(DoneTrack("r1", "abc", false, StoredCopy("r1", "tags:björk|homogenic", 3, 1), SongKey("Jóga", "Björk", "Homogenic", 305.0), plays = 3)),
        )
        val queue = UploadQueue(
            "acc-1",
            listOf(first, picked("content://a"), libraryTrack(7, "Hunter").copy(state = TrackState.Failed(FailReason.Cloud_FailUnreadable, true))),
            listOf(QueuedPlaylist("p1", "Mix", listOf(first.id, first.id))),
            overMobileData = true, neededBytes = 12_000_000,
        )
        store().save(queue)
        assertEquals(queue, store().load())
    }

    @Test fun anEmptyQueueBeforeAnyUploadIsNotWritten() {
        store().save(UploadQueue("acc-1"))
        assertFalse(UploadStore.exists(folder, "acc-1"))
        store().save(two())
        assertTrue(UploadStore.exists(folder, "acc-1"))
        assertFalse(UploadStore.exists(folder, "acc-2"))
        // Cleared, the account still has an upload from this phone.
        store().apply { load() }.save(UploadQueue("acc-1"))
        assertTrue(UploadStore.exists(folder, "acc-1"))
    }

    @Test fun movesAnUnreadableFileAside() {
        uploads.mkdirs()
        file.writeText("not json")
        assertEquals(UploadQueue("acc-1"), store().load())
        assertEquals("not json", File(file.path + ".unread").readText())
    }

    @Test fun refusesAQueueOfAnotherAccount() {
        UploadStore(folder, "acc-2").save(UploadQueue("acc-2", listOf(libraryTrack(1))))
        File(uploads, "acc-2.json").copyTo(file)
        assertEquals(UploadQueue("acc-1"), store().load())
        assertTrue(File(file.path + ".unread").exists())
    }

    @Test fun aQueueANewerAppWroteIsLeftAlone() {
        uploads.mkdirs()
        val newer = """{"version":2,"account":"acc-1","shelves":[]}"""
        file.writeText(newer)
        val store = store()
        assertEquals(UploadQueue("acc-1"), store.load())
        store.save(two())
        assertEquals(newer, file.readText())
    }

    @Test fun aQueueWithoutTheLaterFieldsAndWithUnknownOnesIsRead() {
        uploads.mkdirs()
        file.writeText("""{"account":"acc-1","tracks":[],"other":1}""")
        assertEquals(UploadQueue("acc-1"), store().load())
        assertFalse(File(file.path + ".unread").exists())
    }

    @Test fun aTrackChangeIsKeptWithoutWritingTheWholeQueue() {
        val store = store()
        var queue = two()
        store.save(queue)
        val written = file.readBytes()
        queue = queue.changed(0) { it.copy(rpmId = "r1") }
        store.save(queue, queue.tracks[0])
        queue = queue.changed(0) { it.copy(state = done("r1")) }
        store.save(queue, queue.tracks[0])
        assertArrayEquals(written, file.readBytes())
        assertEquals(queue, store().load())
    }

    @Test fun aChangeCutShortIsLeftOutAndTheNextOneIsKept() {
        val store = store()
        var queue = two()
        store.save(queue)
        queue = queue.changed(0) { it.copy(rpmId = "r1") }
        store.save(queue, queue.tracks[0])
        changes.appendText("\n" + """{"id":"library:2","ori""")
        val again = store()
        assertEquals(queue, again.load())
        queue = queue.changed(1) { it.copy(rpmId = "r2") }
        again.save(queue, queue.tracks[1])
        assertEquals(queue, store().load())
    }

    @Test fun changesOfAnEarlierQueueFileAreNotApplied() {
        val store = store()
        val queue = two()
        store.save(queue)
        val landed = queue.changed(0) { it.copy(state = done("r1")) }
        store.save(landed, landed.tracks[0])
        val earlier = changes.readBytes()
        store.save(queue)
        changes.writeBytes(earlier)
        assertEquals(queue, store().load())
    }

    @Test fun theWholeQueueIsWrittenAgainAfterTheChangeLimit() {
        val store = store(limit = 2)
        var queue = two()
        store.save(queue)
        for ((at, id) in listOf("r1", "r2", "r3").withIndex()) {
            queue = queue.changed(at % 2) { it.copy(rpmId = id) }
            store.save(queue, queue.tracks[at % 2])
        }
        assertFalse(changes.exists())
        assertEquals(queue, store().load())
    }

    // ── the ids and the order ──

    @Test fun idsNameWhereATrackComesFrom() {
        assertEquals("library:42", libraryTrack(42).id)
        assertEquals(42L, QueuedTrack.libraryId("library:42"))
        assertNull(QueuedTrack.libraryId(picked("a").id))
        assertNull(QueuedTrack.libraryId("library:x"))
        assertEquals(picked("a").id, picked("a").id)
        assertNotEquals(picked("a").id, picked("b").id)
    }

    @Test fun recordsAreWholeAndInTheSourcesOrder() {
        val tracks = listOf(
            libraryTrack(1, "B2", "B", 2), libraryTrack(2, "A1", "A", 1), libraryTrack(3, "B1", "B", 1),
            libraryTrack(4, "Loose", null, 0), libraryTrack(5, "B0", "B", 0), picked("c.flac"), picked("a.flac"),
        )
        assertEquals(listOf("B1.m4a", "B2.m4a", "B0.m4a", "A1.m4a", "Loose.m4a", "c.flac", "a.flac"), UploadOrder.arrange(tracks).map { it.name })
    }

    // ── the albums still coming in ──

    private fun track(id: Long, state: TrackState = TrackState.Waiting, album: String = "Arrival") = libraryTrack(id, "Song $id", album, id.toInt()).copy(state = state)
    private fun wall(vararg ids: String, album: String = "Arrival") = CloudAlbum("abba|$album", album, "ABBA", ids.map { stored(it, album) })

    @Test fun anAlbumShowsItsCountWhileTracksWait() {
        val failed = TrackState.Failed(FailReason.Cloud_FailUnreadable, true)
        assertEquals(1 to 3, UploadAlbums(listOf(track(1, done("a")), track(2), track(3, failed))).progress(wall("a")))
        assertNull(UploadAlbums(listOf(track(1, done("a")), track(2, done("b")))).progress(wall("a", "b")))
        assertNull(UploadAlbums(listOf(track(1, done("a")), track(2), track(9, album = "Voulez-Vous"))).progress(wall("x", album = "Voulez-Vous")))
        assertNull(UploadAlbums(listOf(picked("f").copy(state = done("f")), picked("g"))).progress(wall("f")))
    }

    @Test fun progressCountsTracksAndTheCurrentFraction() {
        val now = UploadSnapshot.Current("c", null, null, sending = true, fraction = 0.5)
        val failed = UploadSnapshot.Failed("f", null, FailReason.Cloud_FailUnknown, false)
        assertEquals(5500L to 10000L, UploadSnapshot(UploadSnapshot.Phase.Uploading, total = 10, uploaded = 3, known = 1, failed = listOf(failed), current = now).units)
    }

    @Test fun theTrackInProgressIsNotAmongTheWaitingRows() {
        val a = UploadWaiting.Row("a", "A", null, 1)
        val b = UploadWaiting.Row("b", "B", null, 1)
        val waiting = UploadWaiting(listOf(a, b), 5)
        assertEquals(UploadWaiting(listOf(b), 4), waiting.without("a"))
        assertEquals(waiting, waiting.without(null))
    }
}
