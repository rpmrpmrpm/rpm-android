package com.rpm.player.core.library

import com.rpm.player.core.net.AnswerMarks
import com.rpm.player.core.net.AppKey
import com.rpm.player.core.net.Hosts
import com.rpm.player.core.net.WireJson
import com.rpm.player.core.net.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * The cover of a record the reader does not have, by its artist and title: for a review on a profile page. Asked of the
 * rpm API's cover search (`artwork/search`), the first picture it finds; a record in the reader's own collection shows
 * its own cover and never asks here.
 *
 * One ask per record for the life of the app, and two asks while the first is out share its answer. The ask runs in
 * [scope], so a page that is left does not stop it. A record with no cover found is kept as having none. No cover in a
 * partial answer is not "no cover": the record is asked once more after the API's Retry-After, and still none then is
 * forgotten like a failure. An ask that failed is forgotten, so it is asked again the next time.
 */
class AlbumCovers(
    private val http: OkHttpClient,
    private val scope: CoroutineScope,
    private val wait: suspend (Long) -> Unit = { delay(it) },
    /** The reader's sign-in: the cover search answers a signed-in caller only. */
    private val token: suspend () -> String?,
) {
    private val lock = Mutex()
    private val known = HashMap<String, Deferred<String?>>()
    private val answered = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** The cover already found for this record, without asking. */
    fun peek(artist: String, title: String): String? = answered[keyOf(artist, title)]

    suspend fun of(artist: String, title: String): String? {
        val key = keyOf(artist, title)
        if (key.isBlank()) return null
        val asking = lock.withLock {
            known[key] ?: scope.async(Dispatchers.IO) { settle(key, ask(artist, title)) }.also { known[key] = it }
        }
        return asking.await()
    }

    /** One ask, and the one more after a busy answer. */
    private suspend fun ask(artist: String, title: String): Answer {
        val first = fetch(artist, title)
        if (first !is Answer.Busy) return first
        wait(first.retryAfterMs)
        return fetch(artist, title)
    }

    private suspend fun settle(key: String, answer: Answer): String? {
        when (answer) {
            is Answer.Found -> answered[key] = answer.cover
            Answer.Failed, is Answer.Busy -> lock.withLock { known.remove(key) }
            Answer.None -> {}
        }
        return (answer as? Answer.Found)?.cover
    }

    private sealed interface Answer {
        data class Found(val cover: String) : Answer
        data object None : Answer
        data object Failed : Answer

        /** No cover yet in a partial answer: the search is still running. */
        data class Busy(val retryAfterMs: Long) : Answer
    }

    @Serializable
    private data class Found(val results: List<Candidate> = emptyList())

    @Serializable
    private data class Candidate(val thumbUrl: String = "", val fullUrl: String = "")

    private suspend fun fetch(artist: String, title: String): Answer {
        val url = (Hosts.API + "artwork/search").toHttpUrl().newBuilder()
            .addQueryParameter("artist", artist.trim())
            .addQueryParameter("album", title.trim())
            .addQueryParameter("limit", "1")
            .build()
        val bearer = token()
        val request = Request.Builder().url(url).header(AppKey.HEADER, AppKey.VALUE)
            .apply { if (!bearer.isNullOrEmpty()) header("Authorization", "Bearer $bearer") }
            .build()
        return try {
            http.newCall(request).await().use { response ->
                if (!response.isSuccessful) return Answer.Failed
                val marks = AnswerMarks.of(response)
                val first = WireJson.decodeFromString(Found.serializer(), response.body.string()).results.firstOrNull()
                val cover = first?.thumbUrl?.ifEmpty { first.fullUrl }.orEmpty()
                when {
                    cover.isNotEmpty() -> Answer.Found(cover)
                    marks.partial -> Answer.Busy(marks.retryAfterMs)
                    else -> Answer.None
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Answer.Failed
        }
    }

    private fun keyOf(artist: String, title: String): String = artist.trim().lowercase() + "\u001F" + title.trim().lowercase()
}
