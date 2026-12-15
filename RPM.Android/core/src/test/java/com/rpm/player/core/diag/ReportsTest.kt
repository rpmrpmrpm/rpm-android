package com.rpm.player.core.diag

import com.rpm.player.core.R
import com.rpm.player.core.net.WireJson
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportsTest {
    private val facts = DeviceFacts("androidtv", "0.1.0 (2)", "Android 14 (API 34); Google Chromecast", "arm64-v8a")
    private val draft = FeedbackDraft("problem", "playback", "The record keeps spinning.", byteArrayOf(0x89.toByte(), 0x50), "tester@example.com")
    private val crash = CrashDraft("crash_0123456789abcdef01234567", 1_800_000_000_000, "0.1.0 (1)",
        exception = "java.lang.IllegalStateException: boom", systemReportKind = "android-java", recent = "the log")

    private fun json(text: String): JsonObject = WireJson.parseToJsonElement(text).jsonObject

    private val noGets = Getter { throw IOException("no GET in this test") }
    private val ticket = """{"errorId":"t_0123456789abcdef01234567","ticketId":"t_0123456789abcdef01234567","number":12}"""

    /** The scope is for crash reports. Feedback asks for an answer, so a store build sends it whole as well. */
    @Test
    fun feedback_wire_is_full_in_a_store_build() = runTest {
        var posted = ""
        val client = ReportsClient({ path, json -> assertEquals("errors/feedback", path); posted = json; ApiAnswer(200, ticket) }, noGets, facts, "install-1")

        client.sendFeedback(draft, "the log", 0)

        val body = json(posted)
        assertEquals("\"the log\"", body["recent"].toString())
        assertEquals("\"iVA=\"", body["screenshotPng"].toString())
        assertEquals("\"tester@example.com\"", body["replyTo"].toString())
        assertEquals("\"full\"", body["scope"].toString())
        assertEquals("\"install-1\"", body["installId"].toString())
        assertEquals("\"androidtv\"", body["head"].toString())
    }

    @Test
    fun sent_reads_ticket() = runTest {
        suspend fun sent(answer: ApiAnswer) = ReportsClient({ _, _ -> answer }, noGets, facts, "i").sendFeedback(draft, null, 0)

        assertEquals(FeedbackSent.Sent("t_0123456789abcdef01234567", 12), sent(ApiAnswer(200, ticket)))
        // A server without tickets answers only the report's id.
        assertEquals(FeedbackSent.Sent("fb_1", 0), sent(ApiAnswer(200, """{"errorId":"fb_1"}""")))
        assertEquals(FeedbackSent.Failed, sent(ApiAnswer(200, "{}")))
        assertEquals(FeedbackSent.Failed, sent(ApiAnswer(200, "not json")))
        assertEquals(FeedbackSent.Failed, sent(ApiAnswer(500, ticket)))
        assertEquals(FeedbackSent.Failed, ReportsClient({ _, _ -> throw IOException("offline") }, noGets, facts, "i").sendFeedback(draft, null, 0))
    }

    @Test
    fun tickets_read_the_list() = runTest {
        var asked = ""
        val list = """[{"ticketId":"t_0123456789abcdef01234567","number":12,"title":"Can I upload FLAC files?","status":"answered","updatedAt":"2026-12-15T14:00:00+00:00"}]"""
        val client = ReportsClient({ _, _ -> ApiAnswer(200, "") }, { path -> asked = path; ApiAnswer(200, list) }, facts, "i")

        assertEquals(listOf(TicketSummary("t_0123456789abcdef01234567", 12, "Can I upload FLAC files?", "answered", "2026-12-15T14:00:00+00:00")),
            client.tickets())
        assertEquals("tickets", asked)
    }

    /** An error is not "no tickets": the page says the list could not be loaded. */
    @Test
    fun tickets_null_on_failure() = runTest {
        suspend fun tickets(getter: Getter) = ReportsClient({ _, _ -> ApiAnswer(200, "") }, getter, facts, "i").tickets()

        assertNull(tickets { ApiAnswer(500, "[]") })
        assertNull(tickets { ApiAnswer(401, "") })
        assertNull(tickets { throw IOException("offline") })
        assertNull(tickets { ApiAnswer(200, """{"tickets":"no"}""") })
        assertNull(tickets { ApiAnswer(200, """[{"ticketId":"t_1"}]""") })
        assertEquals(emptyList<TicketSummary>(), tickets { ApiAnswer(200, "[]") })
    }

    @Test
    fun a_ticket_status_has_its_string_or_none() {
        fun status(value: String) = TicketSummary("t_1", 1, "", value, "").statusLabel
        assertEquals(R.string.Feedback_TicketNew, status("new"))
        assertEquals(R.string.Feedback_TicketAnswered, status("answered"))
        assertEquals(R.string.Feedback_TicketClosed, status("closed"))
        assertNull(status("merged"))
    }

    /** The server keeps a typed address only when it has this shape, so the page promises an answer by email only
     * then. */
    @Test
    fun a_reply_address_is_kept_only_when_it_looks_like_one() {
        assertEquals("jan@example.com", FeedbackDraft.replyAddress(" jan@example.com "))
        assertEquals("jan.de.vries+rpm@mail.example.nl", FeedbackDraft.replyAddress("jan.de.vries+rpm@mail.example.nl"))
        assertNull(FeedbackDraft.replyAddress(""))
        assertNull(FeedbackDraft.replyAddress("jan"))
        assertNull(FeedbackDraft.replyAddress("jan@example"))
        assertNull(FeedbackDraft.replyAddress("jan@example.c"))
        assertNull(FeedbackDraft.replyAddress("jan de@example.com"))
        assertNull(FeedbackDraft.replyAddress("jan@@example.com"))
        assertNull(FeedbackDraft.replyAddress("a".repeat(243) + "@example.com"))
    }

    /** The names are the server's CrashReportRequest. A name that does not match is dropped without an error. */
    @Test
    fun a_crash_uses_the_servers_names() {
        val body = json(WireJson.encodeToString(CrashWire.serializer(), ReportsClient.crashWire(crash, ReportScope.Full, facts, "install-1")))

        assertEquals(setOf("crashId", "head", "appVersion", "platform", "architecture", "crashedAtUtcTicks", "installId",
            "exception", "systemReportKind", "recent", "scope"), body.keys)
        assertEquals("639355968000000000", body["crashedAtUtcTicks"].toString())
    }

    @Test
    fun crash_wire_stays_anonymous_in_a_store_build() {
        val wire = ReportsClient.crashWire(crash, ReportScope.Anonymous, facts, "install-1")

        assertNull(wire.recent)
        assertNull(wire.scope)
        assertEquals("java.lang.IllegalStateException: boom", wire.exception)
    }

    @Test
    fun a_crash_id_has_the_servers_shape() {
        val id = CrashDraft.newId()

        assertTrue(Regex("crash_[0-9a-f]{24}").matches(id))
        assertFalse(id == CrashDraft.newId())
    }

    @Test
    fun a_status_400_is_refused_and_500_or_no_network_is_later() = runTest {
        suspend fun outcome(poster: Poster) = ReportsClient(poster, noGets, facts, "i").sendCrash(crash, ReportScope.Full)

        assertEquals(SendOutcome.Sent, outcome { _, _ -> ApiAnswer(200, "") })
        assertEquals(SendOutcome.Refused, outcome { _, _ -> ApiAnswer(400, "") })
        assertEquals(SendOutcome.Later, outcome { _, _ -> ApiAnswer(503, "") })
        assertEquals(SendOutcome.Later, outcome { _, _ -> throw IOException("offline") })
    }

    /** A second press of Send while the first is on its way must not file the same words twice. */
    @Test
    fun a_second_send_while_the_first_is_on_its_way_is_busy() = runTest {
        val gate = CompletableDeferred<Unit>()
        var posts = 0
        val client = ReportsClient({ _, _ -> posts++; gate.await(); ApiAnswer(200, ticket) }, noGets, facts, "i")

        val first = async { client.sendFeedback(draft, null, 0) }
        testScheduler.runCurrent()
        assertEquals(FeedbackSent.Busy, client.sendFeedback(draft, null, 0))
        gate.complete(Unit)

        assertEquals(FeedbackSent.Sent("t_0123456789abcdef01234567", 12), first.await())
        assertEquals(1, posts)
    }

    @Test
    fun the_outbox_keeps_a_crash_until_it_is_sent_or_refused() = runTest {
        val box = CrashOutbox(Files.createTempDirectory("crashes").toFile())
        box.put(crash)
        box.put(crash.copy(crashId = CrashDraft.newId(), crashedAtMillis = 2))

        box.send { SendOutcome.Later }
        assertEquals(2, box.pending().size)

        box.send { SendOutcome.Refused }
        assertTrue(box.pending().isEmpty())
    }

    @Test
    fun a_crash_at_every_launch_keeps_only_the_newest() {
        val box = CrashOutbox(Files.createTempDirectory("crashes").toFile())
        repeat(CrashOutbox.MOST_KEPT + 3) { box.put(crash.copy(crashId = CrashDraft.newId(), crashedAtMillis = it.toLong())) }

        val kept = box.pending()
        assertEquals(CrashOutbox.MOST_KEPT, kept.size)
        assertEquals(3L, kept.first().crashedAtMillis)
    }

    @Test
    fun consent_is_asked_once_then_followed() {
        assertEquals(CrashConsent.Step.Ask, CrashConsent.next(CrashConsent.Unasked, 1))
        assertEquals(CrashConsent.Step.Nothing, CrashConsent.next(CrashConsent.Unasked, 0))
        assertEquals(CrashConsent.Step.Send, CrashConsent.next(CrashConsent.Send, 2))
        assertEquals(CrashConsent.Step.Nothing, CrashConsent.next(CrashConsent.DontSend, 2))
    }

    @Test
    fun an_empty_message_cannot_be_sent() {
        assertFalse(FeedbackDraft("problem", "other", " \n ", null, null).isSendable)
        assertTrue(draft.isSendable)
    }
}
