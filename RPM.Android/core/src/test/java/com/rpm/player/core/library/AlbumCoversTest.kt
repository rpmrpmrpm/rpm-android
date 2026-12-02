package com.rpm.player.core.library

import com.rpm.player.core.net.Scripted
import com.rpm.player.core.net.Scripted.Companion.partial
import com.rpm.player.core.net.Scripted.Companion.whole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The cover search: "no cover" is kept only from a whole answer. */
class AlbumCoversTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val found = """{"results":[{"thumbUrl":"https://img.example.com/c.jpg"}]}"""

    /** No cover in a partial answer is not "no cover": the record is asked once more after Retry-After. */
    @Test fun noCoverInAPartialAnswerIsAskedOnceMore() = runBlocking {
        val api = Scripted(partial("""{"results":[]}""", retryAfter = "4"), whole(found))
        val waited = mutableListOf<Long>()
        val covers = AlbumCovers(api.http, scope, { waited += it }) { null }

        assertEquals("https://img.example.com/c.jpg", covers.of("Adele", "21"))
        assertEquals(listOf(4_000L), waited)
        assertEquals("https://img.example.com/c.jpg", covers.of("Adele", "21"))
        assertEquals(2, api.asked.size)
    }

    /** A cover a partial answer names is a real cover, and kept. */
    @Test fun aCoverInAPartialAnswerIsKept() = runBlocking {
        val api = Scripted(partial(found))
        val covers = AlbumCovers(api.http, scope, {}) { null }

        assertEquals("https://img.example.com/c.jpg", covers.of("Adele", "21"))
        assertEquals("https://img.example.com/c.jpg", covers.peek("Adele", "21"))
        assertEquals(1, api.asked.size)
    }

    /** Still no cover after the re-ask is not kept: the next look asks again. */
    @Test fun aRecordStillPartialAfterTheReAskIsNotKept() = runBlocking {
        val api = Scripted(partial("""{"results":[]}"""))
        val covers = AlbumCovers(api.http, scope, {}) { null }

        assertNull(covers.of("Adele", "21"))
        assertNull(covers.of("Adele", "21"))
        assertEquals(4, api.asked.size)
    }

    /** "No cover" from a whole answer is kept. */
    @Test fun noCoverInAWholeAnswerIsKept() = runBlocking {
        val api = Scripted(whole("""{"results":[]}"""))
        val covers = AlbumCovers(api.http, scope, {}) { null }

        assertNull(covers.of("Adele", "21"))
        assertNull(covers.of("Adele", "21"))
        assertEquals(1, api.asked.size)
    }
}
