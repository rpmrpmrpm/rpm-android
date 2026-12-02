package com.rpm.player.core.net

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicInteger

/** The marks the rpm API puts on an answer, the one re-ask, and rpm's own ids. RPM.Core's and the iOS app's
 * AnswerMarks tests ask the same. */
class AnswerMarksTest {
    private val now = 1_800_000_000_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun response(headers: Map<String, String>): Response = Response.Builder()
        .request(Request.Builder().url(Hosts.API + "metadata/plays").build())
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("")
        .apply { headers.forEach { (name, value) -> header(name, value) } }
        .body("{}".toResponseBody("application/json".toMediaType()))
        .build()

    // ── the marks ──

    @Test fun retryAfterInSecondsIsTheWait() {
        assertEquals(7_000L, AnswerMarks.waitMs("7", now))
    }

    @Test fun retryAfterAsADateIsTheTimeUntilThen() {
        val date = DateTimeFormatter.RFC_1123_DATE_TIME.format(Instant.ofEpochMilli(now + 12_000).atZone(ZoneOffset.UTC))
        assertEquals(12_000L, AnswerMarks.waitMs(date, now))
    }

    @Test fun aMissingOrUnreadableRetryAfterWaitsFiveSeconds() {
        assertEquals(5_000L, AnswerMarks.waitMs(null, now))
        assertEquals(5_000L, AnswerMarks.waitMs("soon", now))
    }

    /** Zero or a date in the past must not make a loop of requests; a long wait is cut to a minute. */
    @Test fun theWaitIsKeptBetweenOneSecondAndOneMinute() {
        assertEquals(1_000L, AnswerMarks.waitMs("0", now))
        assertEquals(60_000L, AnswerMarks.waitMs("600", now))
        assertEquals(60_000L, AnswerMarks.waitMs("99999999999999999", now))
    }

    /** Partial is the header being there, whatever it says. */
    @Test fun partialIsTheHeaderBeingThere() {
        assertEquals(AnswerMarks(true, 3_000), AnswerMarks.of(response(mapOf(AnswerMarks.PARTIAL_HEADER to "0", "Retry-After" to "3")), now))
        assertEquals(AnswerMarks(false, 5_000), AnswerMarks.of(response(emptyMap()), now))
    }

    // ── the one re-ask ──

    @Test fun theReAskWaitsTheNamedTimeAndCarriesNoReAskOfItsOwn() = runBlocking {
        val waited = mutableListOf<Long>()
        val later = reAsk(scope, AnswerMarks(true, 9_000), { waited += it }) { Reply("whole", whole = true, later = null) }

        val second = later.await()
        assertEquals("whole", second?.value)
        assertTrue(second!!.whole)
        assertNull(second.later)
        assertEquals(listOf(9_000L), waited)
    }

    @Test fun aReAskThatFailsGivesNothing() = runBlocking {
        val asked = AtomicInteger()
        val later = reAsk<String>(scope, AnswerMarks(true, 1_000), {}) { asked.incrementAndGet(); throw IOException("offline") }

        assertNull(later.await())
        assertEquals(1, asked.get())
    }

    // ── rpm's own ids ──

    @Test fun anRpmIdIsNeverAMusicBrainzId() {
        assertTrue(EntryIds.isRpm("rpm-0f3c"))
        assertTrue(EntryIds.isRpm(" RPM-0f3c "))
        assertFalse(EntryIds.isRpm("b1a9c0e9-d987-4042-ae91-78d6a3267d69"))
        assertFalse(EntryIds.isRpm(null))
        assertNull(EntryIds.musicBrainzOnly("rpm-0f3c"))
        assertEquals("b1a9c0e9-d987-4042-ae91-78d6a3267d69", EntryIds.musicBrainzOnly("b1a9c0e9-d987-4042-ae91-78d6a3267d69"))
    }

    /** The API is told the app understands rpm's own ids; other hosts are told nothing. */
    @Test fun onlyTheApiIsSentTheEntriesHeader() {
        val seen = mutableListOf<Request>()
        val http = OkHttpClient.Builder()
            .addInterceptor(entriesHeader())
            .addInterceptor { chain ->
                seen += chain.request()
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("")
                    .body("{}".toResponseBody("application/json".toMediaType())).build()
            }
            .build()

        http.newCall(Request.Builder().url(Hosts.API + "artwork?artist=Adele").build()).execute().close()
        http.newCall(Request.Builder().url("https://en.wikipedia.org/w/api.php").build()).execute().close()

        assertEquals(EntryIds.VALUE, seen[0].header(EntryIds.HEADER))
        assertNull(seen[1].header(EntryIds.HEADER))
    }
}
