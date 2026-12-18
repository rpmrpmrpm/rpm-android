package com.rpm.player.core.papers

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory

class DossiersTest {
    private val record = AlbumSubject("Fleetwood Mac", "Rumours", 11)
    private val found = Dossier(EncyclopediaArticle("en", "Rumours (album)", "Lead.\n\nMore.", "https://en.wikipedia.org/wiki/Rumours_(album)"), listOf("rock"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val day = 24L * 3600 * 1000

    private fun store(
        dir: File?,
        clock: () -> Long = System::currentTimeMillis,
        wait: suspend (Long) -> Unit = { awaitCancellation() },
        fetch: suspend (PaperSubject, List<String>) -> DossierAnswer,
    ) = Dossiers(listOf("en"), dir, scope, clock, wait, fetch)

    @Test fun anAnswerIsKeptAndReadBackWithoutAsking() = runBlocking {
        val dir = createTempDirectory("papers").toFile()
        val asked = AtomicInteger()
        val first = store(dir) { _, _ -> asked.incrementAndGet(); DossierAnswer(found, partial = false) }
        assertEquals(found, first.read(record) {})

        val second = store(dir) { _, _ -> error("asked again") }
        assertEquals(found, second.cached(record))
        assertEquals(1, asked.get())
    }

    /** "Rumours" the act and "Rumours" by Fleetwood Mac are two things to say something about. */
    @Test fun anActAndARecordOfOneNameAreAskedAboutApart() = runBlocking {
        val act = ArtistSubject("Rumours", emptyList())
        val asked = mutableListOf<PaperSubject>()
        val dossiers = store(null) { subject, _ -> asked += subject; DossierAnswer(found, partial = false) }
        dossiers.read(record) {}
        dossiers.read(act) {}
        assertEquals(listOf(record, act), asked)
    }

    @Test fun anActWithNoNameIsNotAskedAbout() = runBlocking {
        val dossiers = store(null) { _, _ -> error("asked") }
        assertNull(dossiers.read(ArtistSubject("  ", emptyList())) {})
    }

    @Test fun aCacheHitDoesNotSayItIsAsking() = runBlocking {
        val dossiers = store(null) { _, _ -> DossierAnswer(found, partial = false) }
        var asking = 0
        dossiers.read(record) { asking++ }
        dossiers.read(record) { asking++ }
        assertEquals(1, asking)
    }

    /** A partial answer is shown, and given again while its re-ask runs, but never written down. */
    @Test fun aPartialAnswerIsShownAndNotKept() = runBlocking {
        val dir = createTempDirectory("papers").toFile()
        val asked = AtomicInteger()
        val dossiers = store(dir) { _, _ -> asked.incrementAndGet(); DossierAnswer(found, partial = true) }
        assertEquals(found, dossiers.read(record) {})
        assertEquals(found, dossiers.read(record) {})
        assertEquals(1, asked.get())
        assertNull(store(dir) { _, _ -> error("asked") }.cached(record))
    }

    /** The one re-ask brings the whole answer: it is kept, and the pages are told. */
    @Test fun aWholeReAskIsKeptAndTold() = runBlocking {
        val asked = AtomicInteger()
        val more = Dossier(found.article, listOf("rock", "pop"))
        val dossiers = store(null, wait = {}) { _, _ ->
            if (asked.incrementAndGet() == 1) DossierAnswer(found, partial = true) else DossierAnswer(more, partial = false)
        }
        // Undispatched, so it subscribes now: arrivals has no replay, and the read below can finish
        // without suspending, which would start a plain async only after the arrival was sent.
        val told = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(5_000) { dossiers.arrivals.first() } }

        assertEquals(found, dossiers.read(record) {})
        assertEquals(record.id, told.await())
        assertEquals(more, dossiers.cached(record))
        assertEquals(2, asked.get())
    }

    /** A re-ask that is still partial keeps nothing: the next read asks the API again. */
    @Test fun aReAskThatIsStillPartialKeepsNothing() = runBlocking {
        val asked = AtomicInteger()
        val dossiers = store(null, wait = {}) { _, _ -> asked.incrementAndGet(); DossierAnswer(found, partial = true) }

        dossiers.read(record) {}
        // The first ask, its re-ask, and a later read that asks again (which starts its own re-ask).
        withTimeout(5_000) { while (asked.get() < 3) { delay(5); dossiers.read(record) {} } }
    }

    @Test fun aFailedRequestIsNullAndNotKept() = runBlocking {
        var fail = true
        val dossiers = store(createTempDirectory("papers").toFile()) { _, _ ->
            if (fail) throw IOException("offline") else DossierAnswer(found, partial = false)
        }
        assertNull(dossiers.read(record) {})
        assertNull(dossiers.cached(record))
        fail = false
        assertEquals(found, dossiers.read(record) {})
    }

    @Test fun twoPagesAskingAboutOneRecordMakeOneRequest() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val asked = AtomicInteger()
        val dossiers = store(null) { _, _ -> asked.incrementAndGet(); gate.await(); DossierAnswer(found, partial = false) }
        val a = async { dossiers.read(record) {} }
        val b = async { dossiers.read(record) {} }
        withTimeout(5_000) { while (asked.get() == 0) kotlinx.coroutines.delay(5) }
        gate.complete(Unit)
        assertEquals(found, a.await())
        assertEquals(found, b.await())
        assertEquals(1, asked.get())
    }

    @Test fun aPageLeftBeforeTheAnswerStillGetsItKept() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val done = CompletableDeferred<Unit>()
        val dossiers = store(null) { _, _ ->
            started.complete(Unit)
            gate.await()
            DossierAnswer(found, partial = false).also { done.complete(Unit) }
        }
        val page = launch(Dispatchers.Default) { dossiers.read(record) {} }
        withTimeout(5_000) { started.await() }
        page.cancelAndJoin()
        gate.complete(Unit)
        withTimeout(5_000) { done.await() }
        withTimeout(5_000) { while (dossiers.cached(record) == null) kotlinx.coroutines.delay(5) }
        assertEquals(found, dossiers.cached(record))
    }

    @Test fun nothingFoundIsKeptForFiveDaysAndAnArticleForThirty() = runBlocking {
        val dir = createTempDirectory("papers").toFile()
        val other = AlbumSubject("Nobody", "Nothing", 3)
        store(dir) { subject, _ -> DossierAnswer(if (subject == record) found else Dossier.NOTHING, partial = false) }.apply {
            read(record) {}
            read(other) {}
        }
        val sixDaysOn = store(dir, clock = { System.currentTimeMillis() + 6 * day }) { _, _ -> error("not asked") }
        assertEquals(found, sixDaysOn.cached(record))
        assertNull(sixDaysOn.cached(other))

        val monthOn = store(dir, clock = { System.currentTimeMillis() + 31 * day }) { _, _ -> error("not asked") }
        assertNull(monthOn.cached(record))
    }

    @Test fun aBlankNameIsNotAskedAbout() = runBlocking {
        val dossiers = store(null) { _, _ -> error("asked") }
        var asking = false
        assertNull(dossiers.read(AlbumSubject(" ", "Rumours", 11)) { asking = true })
        assertNull(dossiers.read(AlbumSubject("Fleetwood Mac", "", 11)) { asking = true })
        assertFalse(asking)
    }

    @Test fun theTrackCountIsNotPartOfWhatARecordIs() {
        assertEquals(AlbumSubject("Fleetwood Mac", "Rumours", 11).id, AlbumSubject(" fleetwood mac", "RUMOURS ", 12).id)
        assertTrue(AlbumSubject("A", "B", 1).id != AlbumSubject("A", "C", 1).id)
    }
}
