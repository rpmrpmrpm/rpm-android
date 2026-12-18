package com.rpm.player.core.library

import com.rpm.player.core.net.Scripted
import com.rpm.player.core.net.Scripted.Companion.partial
import com.rpm.player.core.net.Scripted.Companion.whole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.io.path.createTempDirectory

/** Artist photos from the rpm API: a part is shown, never kept, and asked once more. */
class ArtworkTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The one re-ask brings the whole answer: it is kept, written to the file, and the screens are told. */
    @Test fun aWholeReAskIsKeptAndTold() = runBlocking {
        val api = Scripted(partial("""{"backgrounds":["a"]}""", retryAfter = "7"), whole("""{"backgrounds":["a","b"]}"""))
        val file = createTempDirectory("art").toFile().resolve("artist-artwork.json")
        val waited = mutableListOf<Long>()
        val artwork = Artwork(api.http, file, scope) { waited += it }
        // Undispatched, so it subscribes now: arrivals has no replay, and the read below can finish
        // without suspending, which would start a plain async only after the arrival was sent.
        val told = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(5_000) { artwork.arrivals.first() } }

        val first = artwork.said("Adele", "21")
        assertEquals(listOf("a"), first?.art?.backgrounds)
        assertFalse(first!!.whole)
        assertEquals("adele", told.await())
        assertEquals(listOf("a", "b"), artwork.peek("Adele")?.backgrounds)
        assertEquals(listOf(7_000L), waited)
        artwork.save()
        assertTrue(file.readText().contains("\"b\""))
    }

    /** While the re-ask runs, the part is given again without a second request, and is not kept. */
    @Test fun whileTheReAskRunsThePartIsNotAskedAgain() = runBlocking {
        val api = Scripted(partial("""{"backgrounds":["a"]}"""))
        val artwork = Artwork(api.http, null, scope) { awaitCancellation() }

        artwork.of("Adele", "21")
        assertEquals(listOf("a"), artwork.of("Adele", "21")?.backgrounds)
        assertEquals(1, api.asked.size)
        assertNull(artwork.peek("Adele"))
    }

    /** A re-ask that is still partial keeps nothing, so the next look asks the API again. */
    @Test fun aReAskThatIsStillPartialKeepsNothing() = runBlocking {
        val api = Scripted(partial("""{"backgrounds":["a"]}"""))
        val artwork = Artwork(api.http, null, scope) {}

        artwork.of("Adele", "21")
        withTimeout(5_000) { while (api.asked.size < 3) { delay(5); artwork.of("Adele", "21") } }
        assertNull(artwork.peek("Adele"))
    }
}
