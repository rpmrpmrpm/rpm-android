package com.rpm.player.core.radio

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
import java.text.Normalizer

/**
 * The cover of the song a station says it is playing, so the player and the mini player can show the song
 * rather than only the station's logo. Asked of the rpm API (`metadata/song`), which looks the song up and keeps
 * the answer for every listener; a station repeats its songs, so most asks are answered from there at once.
 *
 * One ask per song for the life of the app, keyed on the artist and title folded (case, accents, spacing), and two
 * asks while the first is running share its answer. The ask runs in [scope], so a screen that is left does not stop it.
 * A song the API found no cover for is kept as having none; an ask that failed (offline, refused) is forgotten, so the
 * song is asked again the next time it plays. A busy answer (503, or no cover in a partial answer) is asked once more
 * after the API's Retry-After; still busy then, it is forgotten like a failure.
 */
class SongCovers(
    private val http: OkHttpClient,
    private val scope: CoroutineScope,
    private val wait: suspend (Long) -> Unit = { delay(it) },
) {
    private val lock = Mutex()
    private val known = HashMap<String, Deferred<String?>>()

    /** The covers found so far, by the same key as [known], for [peek]: read on the main thread. */
    private val answered = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** The cover already found for this song, without asking. */
    fun peek(artist: String, title: String): String? = answered[keyOf(artist, title)]

    /** The address of this song's cover, or null where there is none or it could not be asked. */
    suspend fun of(artist: String, title: String): String? {
        val key = keyOf(artist, title)
        if (key.isBlank()) return null
        val asking = lock.withLock {
            known[key] ?: scope.async(Dispatchers.IO) { settle(key, ask(artist, title)) }.also { known[key] = it }
        }
        return asking.await()
    }

    /** One ask, and the one more after a busy answer. A song nobody has asked about is looked up while the ask waits;
     * one that takes longer than the API waits comes back busy, and is asked once more after the wait it names. */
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
        data class Busy(val retryAfterMs: Long) : Answer
    }

    private suspend fun fetch(artist: String, title: String): Answer {
        val url = (Hosts.API + "metadata/song").toHttpUrl().newBuilder()
            .addQueryParameter("artist", artist.trim())
            .addQueryParameter("title", title.trim())
            .addQueryParameter("size", COVER_SIZE.toString())
            .build()
        val request = Request.Builder().url(url).header(AppKey.HEADER, AppKey.VALUE).build()
        return try {
            http.newCall(request).await().use { response ->
                val marks = AnswerMarks.of(response)
                if (response.code == 503) return Answer.Busy(marks.retryAfterMs)
                if (!response.isSuccessful) return Answer.Failed
                val song = WireJson.decodeFromString(SongCover.serializer(), response.body.string())
                song.cover?.takeIf { it.startsWith("https://") }?.let { Answer.Found(it) }
                    ?: if (marks.partial) Answer.Busy(marks.retryAfterMs) else Answer.None
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Answer.Failed
        }
    }

    /** What the API answers: the cover and what it matched, all null for a song it could not find. */
    @Serializable
    private data class SongCover(val cover: String? = null, val album: String? = null, val artist: String? = null, val title: String? = null)

    companion object {
        /** The size the cover is asked for: the player's sleeve on a 1080p screen, which the mini player shares. */
        const val COVER_SIZE = 600

        /** The artist and title folded, so two spellings of one announcement share an answer. */
        fun keyOf(artist: String, title: String): String = fold(artist) + "\u0000" + fold(title)

        private fun fold(text: String): String =
            Normalizer.normalize(text.trim().lowercase(), Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "")
                .replace(Regex("\\s+"), " ")
    }
}
