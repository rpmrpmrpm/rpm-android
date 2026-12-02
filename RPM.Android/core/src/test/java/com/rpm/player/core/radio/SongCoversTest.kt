package com.rpm.player.core.radio

import com.rpm.player.core.net.Scripted
import com.rpm.player.core.net.Scripted.Companion.busy
import com.rpm.player.core.net.Scripted.Companion.partial
import com.rpm.player.core.net.Scripted.Companion.whole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SongCoversTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val cover = """{"cover":"https://img.example.com/c.jpg"}"""

    /** A busy answer (503) is asked once more after the API's own Retry-After, and a cover found then is kept. */
    @Test fun aBusySongIsAskedOnceMoreAfterTheNamedWait() = runBlocking {
        val api = Scripted(busy("9"), whole(cover))
        val waited = mutableListOf<Long>()
        val covers = SongCovers(api.http, scope) { waited += it }

        assertEquals("https://img.example.com/c.jpg", covers.of("Govinda", "Myself"))
        assertEquals(listOf(9_000L), waited)
        assertEquals("https://img.example.com/c.jpg", covers.of("Govinda", "Myself"))
        assertEquals(2, api.asked.size)
    }

    /** No cover in a partial answer is busy too, not "no cover". */
    @Test fun noCoverInAPartialAnswerIsAskedOnceMore() = runBlocking {
        val api = Scripted(partial("""{"cover":null}""", retryAfter = "4"), whole(cover))
        val waited = mutableListOf<Long>()
        val covers = SongCovers(api.http, scope) { waited += it }

        assertEquals("https://img.example.com/c.jpg", covers.of("Govinda", "Myself"))
        assertEquals(listOf(4_000L), waited)
    }

    /** Busy twice is not kept as "no cover": the next play of the song asks again. */
    @Test fun aSongStillBusyAfterTheReAskIsNotKept() = runBlocking {
        val api = Scripted(busy("2"))
        val covers = SongCovers(api.http, scope) {}

        assertNull(covers.of("Govinda", "Myself"))
        assertNull(covers.of("Govinda", "Myself"))
        assertEquals(4, api.asked.size)
    }

    /** "No cover" from a whole answer is kept. */
    @Test fun noCoverInAWholeAnswerIsKept() = runBlocking {
        val api = Scripted(whole("""{"cover":null}"""))
        val covers = SongCovers(api.http, scope) {}

        assertNull(covers.of("Govinda", "Myself"))
        assertNull(covers.of("Govinda", "Myself"))
        assertEquals(1, api.asked.size)
    }

    @Test fun twoSpellingsOfOneAnnouncementShareAKey() {
        assertEquals(SongCovers.keyOf("Beyoncé", "Halo"), SongCovers.keyOf("  BEYONCE ", "halo"))
        assertEquals(SongCovers.keyOf("Daft Punk", "One  More Time"), SongCovers.keyOf("daft punk", "One More Time"))
    }

    @Test fun theArtistAndTitleAreKeptApart() {
        assertNotEquals(SongCovers.keyOf("A B", "C"), SongCovers.keyOf("A", "B C"))
    }
}
