package com.rpm.player.core.net

import com.rpm.player.core.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The key this app sends to the RPM API. The source holds none: it comes from the build (`rpm.appKey` or
 * `RPM_APP_KEY`, see core/build.gradle.kts). A release build carries the official key, and a contributor's
 * build their own developer key from rpmrpmrpm.com/developer. The key ships inside the app and can be read
 * back out of it, so it filters casual traffic and says whose build is asking; it does not protect anything.
 * The same key is `AppKey` in the iOS app and `RpmApi` in RPM.Core. The server accepts the current and the
 * previous official key.
 */
object AppKey {
    const val HEADER = "X-RPM-Key"
    const val VALUE: String = BuildConfig.RPM_APP_KEY
}

object Hosts {
    const val ACCOUNTS = "https://accounts.rpmrpmrpm.com/"
    const val API = "https://api.rpmrpmrpm.com/"
}

/** The one JSON configuration that every wire type is read with. Unknown fields are ignored, and a null
 * where a default exists reads as the default, because rows uploaded by older desktop versions lack fields. */
val WireJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

/**
 * The client that every cloud request goes through. It allows up to [PER_HOST] requests to one host at
 * a time, where the OkHttp limit is 5. A cover that is not cached costs one request to the API for a
 * signed address and one to the store for the picture. With a limit of 5, a wall row of six new covers
 * plus the row decoded ahead queued behind each other on each host and filled in over several seconds.
 * A request to play waited in the same queue.
 */
fun httpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .dispatcher(Dispatcher().apply { maxRequestsPerHost = PER_HOST })
    .addInterceptor(entriesHeader())
    .build()

/** Tells the rpm API that this app understands rpm's own ids ([EntryIds]). Sent to the API's host only. */
internal fun entriesHeader(): Interceptor {
    val api = Hosts.API.toHttpUrl().host
    return Interceptor { chain ->
        val request = chain.request()
        if (request.url.host != api || request.header(EntryIds.HEADER) != null) {
            chain.proceed(request)
        } else {
            chain.proceed(request.newBuilder().header(EntryIds.HEADER, EntryIds.VALUE).build())
        }
    }
}

/**
 * What the rpm API says about an answer: whether it is only part of one, and how long to wait before asking again.
 *
 * A partial answer carries `X-RPM-Partial` and `Retry-After`; a whole answer carries neither. The API also lists the
 * pending parts in the body (`pending`). It sets that list exactly when it sets the header, so the header alone is read.
 * The matching code on the other heads is `AnswerMarks` in RPM.Core and in the iOS app's RPMKit.
 */
data class AnswerMarks(val partial: Boolean, val retryAfterMs: Long) {
    companion object {
        const val PARTIAL_HEADER = "X-RPM-Partial"

        /** The wait when the API names none, or names one that cannot be read. */
        const val DEFAULT_WAIT_MS = 5_000L

        /** The shortest wait: a zero or a date in the past must not make a loop of requests. */
        const val MIN_WAIT_MS = 1_000L

        /** The longest wait. Play counts say 31 seconds; nothing the API asks takes longer. */
        const val MAX_WAIT_MS = 60_000L

        fun of(response: Response, now: Long = System.currentTimeMillis()) =
            AnswerMarks(response.header(PARTIAL_HEADER) != null, waitMs(response.header("Retry-After"), now))

        /** The Retry-After header as a wait in milliseconds: seconds, or an HTTP date. Kept between [MIN_WAIT_MS] and
         * [MAX_WAIT_MS]. */
        fun waitMs(header: String?, now: Long): Long {
            val text = header?.trim().orEmpty()
            val named = text.toLongOrNull()?.let { minOf(it, MAX_WAIT_MS / 1000) * 1000 }
                ?: runCatching { ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() - now }
                    .getOrNull()
            return (named ?: DEFAULT_WAIT_MS).coerceIn(MIN_WAIT_MS, MAX_WAIT_MS)
        }
    }
}

/**
 * An answer from the rpm API that may be only part of one.
 *
 * Show [value] at once. Keep it (in memory, on disk) only when [whole]: a partial answer kept as whole would hide the
 * rest for as long as it is kept. [later] is the one re-ask after the wait the API names ([reAsk]). It runs in the app's
 * scope, so a screen that closes does not stop it, and its answer can be kept for the next screen. It gives null when the
 * re-ask was not answered. It is null for a whole answer and for the re-ask's own answer: there is only one re-ask.
 */
class Reply<out T>(val value: T, val whole: Boolean, val later: Deferred<Reply<T>?>?)

/**
 * The one re-ask after a partial answer: [ask] again after the wait [marks] name, in [scope], which lives as long as
 * the app. Its answer carries no re-ask of its own. Null when it fails.
 */
fun <T> reAsk(scope: CoroutineScope, marks: AnswerMarks, wait: suspend (Long) -> Unit, ask: suspend () -> Reply<T>): Deferred<Reply<T>?> =
    scope.async(Dispatchers.IO) {
        wait(marks.retryAfterMs)
        try {
            ask().let { Reply(it.value, it.whole, later = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

/**
 * Ids of rpm's own records. The API gives them only to an app that sends [HEADER]. They start with [RPM_PREFIX] and are
 * not MusicBrainz ids: they never go into a MusicBrainz tag or field. They may be sent back to the rpm API, which knows
 * them.
 */
object EntryIds {
    const val HEADER = "X-RPM-Entries"
    const val VALUE = "rpm"
    const val RPM_PREFIX = "rpm-"

    fun isRpm(id: String?): Boolean = id?.trim()?.startsWith(RPM_PREFIX, ignoreCase = true) == true

    /** [id] where it may stand in a MusicBrainz field, else null. */
    fun musicBrainzOnly(id: String?): String? = if (isRpm(id)) null else id
}

/**
 * The client the image loader fetches with: [base] with the app key on every request to the API's own host. The API's
 * pictures (a person's photo and banner) are public reads, and a public read without the key is refused (401), so the
 * loader showed only the initial where a photo was. Other hosts (cover stores, logos) are not given the key.
 */
fun pictureClient(base: OkHttpClient): OkHttpClient {
    val api = Hosts.API.toHttpUrl().host
    return base.newBuilder()
        .addInterceptor { chain ->
            val request = chain.request()
            if (request.url.host != api || request.header(AppKey.HEADER) != null) {
                chain.proceed(request)
            } else {
                chain.proceed(request.newBuilder().header(AppKey.HEADER, AppKey.VALUE).build())
            }
        }
        .build()
}

/** How many requests the cloud client sends to one host at once. */
private const val PER_HOST = 16

/** Runs the call without blocking a thread, and cancels it when the coroutine is cancelled. */
suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) = continuation.resume(response)
        override fun onFailure(call: Call, e: IOException) {
            if (!continuation.isCancelled) continuation.resumeWithException(e)
        }
    })
}

/** Escapes a path segment so a name that holds a slash stays one segment. Everything outside
 * `A-Z a-z 0-9 - . _ ~` is percent-encoded from its UTF-8 bytes. */
fun escapeSegment(text: String): String = buildString {
    for (byte in text.toByteArray(Charsets.UTF_8)) {
        val c = byte.toInt().toChar()
        if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '.' || c == '_' || c == '~') {
            append(c)
        } else {
            append('%').append("%02X".format(byte.toInt() and 0xFF))
        }
    }
}
