package com.rpm.player.core.papers

import com.rpm.player.core.cloud.CloudTrack
import com.rpm.player.core.cloud.CloudTrackTags
import com.rpm.player.core.library.CloudAlbum
import com.rpm.player.core.net.Reply
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/** The iOS app's WorldPlaysTests. */
class WorldPlaysTest {
    private val twentyOne = PlaysRecord("Adele", "21", 11, null)
    private val answer = RecordPlays(
        tracks = listOf(RecordPlays.Track(1, "Rolling in the Deep", "a")),
        plays = listOf(RecordPlays.Plays("a", 9000, 100)),
    )
    private val first = mapOf(TrackPlace(1, 1) to 9000L)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Test fun aRecordIsAskedAboutOnce() = runBlocking {
        val asked = AtomicInteger()
        val store = WorldPlays(scope) { asked.incrementAndGet(); Reply(answer, whole = true, later = null) }
        assertEquals(first, store.plays(twentyOne))
        assertEquals(first, store.plays(twentyOne))
        assertEquals(1, asked.get())
        assertNotNull(store.cached(twentyOne))
    }

    @Test fun noRecordIsKeptAsAnAnswer() = runBlocking {
        val asked = AtomicInteger()
        val store = WorldPlays(scope) { asked.incrementAndGet(); Reply(RecordPlays.EMPTY, whole = true, later = null) }
        assertEquals(emptyMap<TrackPlace, Long>(), store.plays(twentyOne))
        assertEquals(emptyMap<TrackPlace, Long>(), store.plays(twentyOne))
        assertEquals(1, asked.get())
    }

    @Test fun aFailureIsNotKept() = runBlocking {
        val asked = AtomicInteger()
        val store = WorldPlays(scope) { asked.incrementAndGet(); throw IOException("down") }
        assertNull(store.plays(twentyOne))
        assertNull(store.plays(twentyOne))
        assertEquals(2, asked.get())
        assertNull(store.cached(twentyOne))
    }

    @Test fun aPartialAnswerIsNotKept() = runBlocking {
        val asked = AtomicInteger()
        val store = WorldPlays(scope) { asked.incrementAndGet(); Reply(answer, whole = false, later = null) }
        assertNotNull(store.plays(twentyOne))
        assertNull(store.cached(twentyOne))
        store.plays(twentyOne)
        assertEquals(2, asked.get())
    }

    private val more = RecordPlays(
        tracks = listOf(RecordPlays.Track(1, "Rolling in the Deep", "a")),
        plays = listOf(RecordPlays.Plays("a", 9500, 101)),
    )

    /** A re-ask that has already answered [second]. */
    private fun later(second: Reply<RecordPlays>?) = CompletableDeferred(second)

    /** The one re-ask brings the whole answer: it is kept, and the screens are told. */
    @Test fun aWholeReAskIsKeptAndTold() = runBlocking {
        val second = CompletableDeferred<Reply<RecordPlays>?>()
        val store = WorldPlays(scope) { Reply(answer, whole = false, later = second) }
        // Undispatched, so it subscribes now: arrivals has no replay, and the read below can finish
        // without suspending, which would start a plain async only after the arrival was sent.
        val told = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(5_000) { store.arrivals.first() } }

        assertEquals(first, store.plays(twentyOne))
        second.complete(Reply(more, whole = true, later = null))
        assertEquals(twentyOne, told.await())
        assertEquals(mapOf(TrackPlace(1, 1) to 9500L), store.cached(twentyOne))
    }

    /** While the re-ask runs, the part is given again without a second request, and is not kept. */
    @Test fun whileTheReAskRunsThePartIsNotAskedAgain() = runBlocking {
        val asked = AtomicInteger()
        val store = WorldPlays(scope) { asked.incrementAndGet(); Reply(answer, whole = false, later = CompletableDeferred()) }

        store.plays(twentyOne)
        assertEquals(first, store.plays(twentyOne))
        assertEquals(1, asked.get())
        assertNull(store.cached(twentyOne))
    }

    /** A re-ask that is still partial keeps nothing, so the next look asks the API again. */
    @Test fun aReAskThatIsStillPartialKeepsNothing() = runBlocking {
        val asked = AtomicInteger()
        val store = WorldPlays(scope) { asked.incrementAndGet(); Reply(answer, whole = false, later = later(Reply(more, whole = false, later = null))) }

        store.plays(twentyOne)
        withTimeout(5_000) { while (asked.get() < 2) { delay(5); store.plays(twentyOne) } }
        assertNull(store.cached(twentyOne))
    }

    /** A whole answer that arrives after sign-out belongs to the account that left. It is not kept. */
    @Test fun aReAskThatArrivesAfterSignOutIsNotKept() = runBlocking {
        val second = CompletableDeferred<Reply<RecordPlays>?>()
        val store = WorldPlays(scope) { Reply(answer, whole = false, later = second) }

        store.plays(twentyOne)
        store.forget()
        second.complete(Reply(more, whole = true, later = null))
        delay(50)
        assertNull(store.cached(twentyOne))
    }

    @Test fun twoAsksAtOnceMakeOneRequest() = runBlocking {
        val asked = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val store = WorldPlays(scope) { asked.incrementAndGet(); gate.await(); Reply(answer, whole = true, later = null) }
        val a = async { store.plays(twentyOne) }
        val b = async { store.plays(twentyOne) }
        gate.complete(Unit)
        assertEquals(first, a.await())
        assertEquals(first, b.await())
        assertEquals(1, asked.get())
    }

    @Test fun aRecordIsAskedWithItsTaggedRelease() {
        val album = CloudAlbum("k", "21", "Adele", listOf(
            CloudTrack(rpmId = "1", title = "One", tags = CloudTrackTags(trackNumber = 1)),
            CloudTrack(rpmId = "2", title = "Two", tags = CloudTrackTags(trackNumber = 2, musicBrainzReleaseId = "rel-21")),
        ))
        assertEquals(PlaysRecord("Adele", "21", 2, "rel-21"), PlaysRecord.of(album))
    }

    @Test fun signingOutForgetsTheAnswers() = runBlocking {
        val asked = AtomicInteger()
        val store = WorldPlays(scope) { asked.incrementAndGet(); Reply(answer, whole = true, later = null) }
        store.plays(twentyOne)
        store.forget()
        store.plays(twentyOne)
        assertEquals(2, asked.get())
    }

    @Test fun aSecondDiscStartsWhereTheNumberingStartsAgain() {
        val set = RecordPlays(
            tracks = listOf(RecordPlays.Track(1, "a", "x"), RecordPlays.Track(2, "b", "y"), RecordPlays.Track(1, "c", "z")),
            plays = listOf(RecordPlays.Plays("x", 1, 1), RecordPlays.Plays("Z", 3, 1)),
        )
        assertEquals(mapOf(TrackPlace(1, 1) to 1L, TrackPlace(2, 1) to 3L), set.listensByPlace)
    }
}
