package com.rpm.player.core.diag

import com.rpm.player.core.R
import com.rpm.player.core.auth.AuthClient
import com.rpm.player.core.net.AppKey
import com.rpm.player.core.net.Hosts
import com.rpm.player.core.net.WireJson
import com.rpm.player.core.net.await
import java.io.IOException
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** What a person wrote in the Send feedback screen, before it is sent. */
class FeedbackDraft(
    /** "problem", "idea" or "question" ([FeedbackChoices.kinds]). */
    val kind: String,
    val area: String,
    val message: String,
    /** The screen as it was when the screen opened, PNG. Null when the person turned it off. */
    val screenshotPng: ByteArray?,
    /** The address an answer goes to, when the person is signed out and typed one ([replyAddress]). */
    val replyTo: String?,
) {
    /** Only a report with words in it can be sent: the server refuses an empty one. */
    val isSendable: Boolean get() = message.isNotBlank()

    companion object {
        /** The server's own rule (`ReplyAddress.Clean`). The server drops an address without this shape, and then
         * nobody can answer by email. */
        private val ADDRESS = Regex("""[^\s@]+@[^\s@]+\.[^\s@]{2,}""")

        /** The typed address trimmed, or null when it is not one. */
        fun replyAddress(typed: String): String? =
            typed.trim().takeIf { it.isNotEmpty() && it.length <= 254 && ADDRESS.matches(it) }
    }
}

/** One crashed run, kept on disk by [CrashOutbox] until it is sent. */
@Serializable
data class CrashDraft(
    /** "crash_" and 24 hex digits, the server's shape, made when the crash is recorded, so a second send of the same
     * crash is filed as a duplicate. */
    val crashId: String,
    val crashedAtMillis: Long,
    /** The build that crashed, which may not be the build that sends the report. */
    val appVersion: String,
    val exception: String? = null,
    val systemReport: String? = null,
    /** "android-java", "android-tombstone" (base64) or "android-anr". */
    val systemReportKind: String? = null,
    /** The crashed run's log. */
    val recent: String? = null,
) {
    companion object {
        private val random = SecureRandom()

        fun newId(): String {
            val bytes = ByteArray(12).also(random::nextBytes)
            return "crash_" + bytes.joinToString("") { "%02x".format(it) }
        }
    }
}

/** The server's `FeedbackReportRequest`. A null field is left out of the JSON ([WireJson]). Feedback is always
 * "full": it asks for an answer. [scope] has no default value because [WireJson] leaves default values out, and a
 * report without "full" is stored anonymously. */
@Serializable
data class FeedbackWire(
    val kind: String, val area: String, val message: String, val head: String, val appVersion: String,
    val platform: String, val architecture: String, val installId: String,
    val recent: String? = null, val screenshotPng: String? = null, val atUtcTicks: Long,
    val replyTo: String? = null, val scope: String,
)

/** The server's answer to `POST /errors/feedback`. A server without tickets sends only [errorId]. */
@Serializable
private data class FeedbackAnswer(val errorId: String? = null, val ticketId: String? = null, val number: Int? = null)

/** One of the signed-in person's tickets, from `GET /tickets`, newest first. The ticket page is [page]. */
@Serializable
data class TicketSummary(
    val ticketId: String,
    val number: Int,
    val title: String,
    /** "new", "answered" or "closed". */
    val status: String,
    /** ISO 8601, as the server sends it. The list shows the status, not the time. */
    val updatedAt: String,
) {
    val page: String get() = ticketPage(ticketId)

    /** The string for the status, or null for a status this build does not know. The list then shows the ticket
     * without one. */
    val statusLabel: Int? get() = when (status) {
        "new" -> R.string.Feedback_TicketNew
        "answered" -> R.string.Feedback_TicketAnswered
        "closed" -> R.string.Feedback_TicketClosed
        else -> null
    }
}

/** The page of a ticket, on the site. The id is the ticket's secret: the page has no other sign-in. */
fun ticketPage(ticketId: String) = "https://rpmrpmrpm.com/tickets/$ticketId"

/** The server's `CrashReportRequest`. */
@Serializable
data class CrashWire(
    val crashId: String, val head: String, val appVersion: String, val platform: String, val architecture: String,
    val crashedAtUtcTicks: Long, val installId: String,
    val exception: String? = null, val systemReport: String? = null, val systemReportKind: String? = null,
    val recent: String? = null, val scope: String? = null,
)

/** The API's answer: the status and the body. */
class ApiAnswer(val status: Int, val body: String) {
    val ok: Boolean get() = status in 200..299
}

/** Posts JSON to the API. Throws [IOException] when there is no answer at all. */
fun interface Poster {
    suspend fun post(path: String, json: String): ApiAnswer
}

/** Reads from the API. Throws [IOException] when there is no answer at all. */
fun interface Getter {
    suspend fun get(path: String): ApiAnswer
}

/** The production [Poster]: the app key always, the token when signed in, so a person whose sign-in is the broken
 * thing can still report it. */
fun apiPoster(http: OkHttpClient, auth: AuthClient) = Poster { path, json ->
    call(http, auth, Request.Builder().url(Hosts.API + path).post(json.toRequestBody("application/json".toMediaType())))
}

/** The production [Getter], with the same headers as [apiPoster]. */
fun apiGetter(http: OkHttpClient, auth: AuthClient) = Getter { path ->
    call(http, auth, Request.Builder().url(Hosts.API + path).get())
}

private suspend fun call(http: OkHttpClient, auth: AuthClient, builder: Request.Builder): ApiAnswer {
    val token = auth.accessToken()
    val request = builder
        .header(AppKey.HEADER, AppKey.VALUE)
        .apply { if (!token.isNullOrEmpty()) header("Authorization", "Bearer $token") }
        .build()
    return http.newCall(request).await().use { ApiAnswer(it.code, it.body.string()) }
}

/** How a send ended, grouped by what the caller does next. */
enum class SendOutcome {
    Sent,
    /** 4xx: the server would refuse it again. A crash file is removed. */
    Refused,
    /** No answer, or a 5xx: try again at the next launch. */
    Later,
}

sealed interface FeedbackSent {
    /** The ticket the report became. [number] is 0 when the server did not send one. */
    data class Sent(val ticketId: String, val number: Int) : FeedbackSent {
        val page: String get() = ticketPage(ticketId)
    }
    data object Failed : FeedbackSent
    data object Busy : FeedbackSent
}

/**
 * `POST /errors/feedback`, `POST /errors/crash` and `GET /tickets`.
 *
 * Feedback asks for an answer, so it is always sent whole: log, screenshot and reply address. A crash takes the
 * [ReportScope], and an anonymous crash has its log removed here, before anything is encoded.
 */
class ReportsClient(
    private val poster: Poster,
    private val getter: Getter,
    private val facts: DeviceFacts,
    private val installId: String,
) {
    private val sendingFeedback = AtomicBoolean(false)

    /** Sends one feedback report and answers the ticket it became. [FeedbackSent.Busy] while another is on its way, so
     * a second press of Send does not file the same words twice. */
    suspend fun sendFeedback(draft: FeedbackDraft, recent: String?, atMillis: Long): FeedbackSent {
        if (!sendingFeedback.compareAndSet(false, true)) return FeedbackSent.Busy
        try {
            val json = WireJson.encodeToString(FeedbackWire.serializer(), feedbackWire(draft, recent, atMillis, facts, installId))
            val answer = try { poster.post("errors/feedback", json) } catch (_: IOException) { return FeedbackSent.Failed }
            if (!answer.ok) return FeedbackSent.Failed
            val read = try {
                WireJson.decodeFromString(FeedbackAnswer.serializer(), answer.body)
            } catch (_: SerializationException) {
                return FeedbackSent.Failed
            } catch (_: IllegalArgumentException) {
                return FeedbackSent.Failed
            }
            val id = read.ticketId?.takeIf { it.isNotEmpty() } ?: read.errorId?.takeIf { it.isNotEmpty() } ?: return FeedbackSent.Failed
            return FeedbackSent.Sent(id, read.number ?: 0)
        } finally {
            sendingFeedback.set(false)
        }
    }

    /** The signed-in person's tickets. Null when they could not be read, which the page shows as an error and not as
     * an empty list. */
    suspend fun tickets(): List<TicketSummary>? {
        val answer = try { getter.get("tickets") } catch (_: IOException) { return null }
        if (!answer.ok) return null
        return try {
            WireJson.decodeFromString(ListSerializer(TicketSummary.serializer()), answer.body)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    suspend fun sendCrash(crash: CrashDraft, scope: ReportScope): SendOutcome {
        val json = WireJson.encodeToString(CrashWire.serializer(), crashWire(crash, scope, facts, installId))
        val status = try { poster.post("errors/crash", json).status } catch (_: IOException) { return SendOutcome.Later }
        return when (status) {
            in 200..299 -> SendOutcome.Sent
            in 400..499 -> SendOutcome.Refused
            else -> SendOutcome.Later
        }
    }

    companion object {
        fun feedbackWire(d: FeedbackDraft, recent: String?, atMillis: Long, facts: DeviceFacts, installId: String) = FeedbackWire(
            kind = d.kind, area = d.area, message = d.message, head = facts.head, appVersion = facts.appVersion,
            platform = facts.platform, architecture = facts.architecture, installId = installId,
            recent = recent,
            screenshotPng = d.screenshotPng?.let { Base64.getEncoder().encodeToString(it) },
            atUtcTicks = ticks(atMillis),
            replyTo = d.replyTo,
            scope = "full",
        )

        fun crashWire(c: CrashDraft, scope: ReportScope, facts: DeviceFacts, installId: String) = CrashWire(
            crashId = c.crashId, head = facts.head, appVersion = c.appVersion, platform = facts.platform,
            architecture = facts.architecture, crashedAtUtcTicks = ticks(c.crashedAtMillis), installId = installId,
            exception = c.exception, systemReport = c.systemReport, systemReportKind = c.systemReportKind,
            recent = if (scope.isFull) c.recent else null, scope = scope.wire,
        )

        /** .NET ticks (100 ns since 0001-01-01 UTC), which is how the server reads times from clients. */
        fun ticks(millis: Long): Long = millis * 10_000 + 621_355_968_000_000_000
    }
}
