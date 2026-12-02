package com.rpm.player.core.papers

import com.rpm.player.core.cloud.ApiException
import com.rpm.player.core.library.CloudAlbum
import com.rpm.player.core.net.AnswerMarks
import com.rpm.player.core.net.AppKey
import com.rpm.player.core.net.Hosts
import com.rpm.player.core.net.Reply
import com.rpm.player.core.net.WireJson
import com.rpm.player.core.net.await
import com.rpm.player.core.net.reAsk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** A song's place on its record: the disc, counted from 1, and the position on it. */
data class TrackPlace(val disc: Int, val position: Int)

/**
 * What `metadata/plays` returns for one record: its track list as the catalogue has it, and how often each
 * recording has been listened to across all listeners. It matches the iOS app's `RecordPlays`. Every field is optional.
 */
@Serializable
data class RecordPlays(val tracks: List<Track> = emptyList(), val plays: List<Plays> = emptyList()) {
    @Serializable
    data class Track(val position: Int = 0, val title: String = "", val recordingMbid: String = "")

    @Serializable
    data class Plays(val recordingMbid: String = "", val listens: Long = 0, val listeners: Int = 0)

    /** The listens by place on the record. A track list whose numbering starts again is the next disc,
     * because the catalogue lists a set one disc after another. */
    val listensByPlace: Map<TrackPlace, Long>
        get() {
            val byRecording = plays.associate { it.recordingMbid.lowercase() to it.listens }
            val places = HashMap<TrackPlace, Long>()
            var disc = 1
            var last = 0
            for (track in tracks) {
                if (track.position <= 0) continue
                if (track.position <= last) disc++
                last = track.position
                byRecording[track.recordingMbid.lowercase()]?.let { places[TrackPlace(disc, track.position)] = it }
            }
            return places
        }

    companion object {
        val EMPTY = RecordPlays()
    }
}

/** A record as the plays are asked for: who, what, how many songs (to tell an album from its single), and the
 * MusicBrainz release that a song of it is tagged with, where there is one. */
data class PlaysRecord(val artist: String, val album: String, val tracks: Int, val release: String?) {
    companion object {
        fun of(album: CloudAlbum) = PlaysRecord(
            album.artist,
            album.album,
            album.tracks.size,
            album.tracks.firstNotNullOfOrNull { it.tags?.musicBrainzReleaseId?.takeIf { id -> id.isNotBlank() } },
        )
    }
}

/**
 * How often each song of a record has been listened to across all listeners, for an artist's popular
 * songs. It matches the iOS app's `WorldPlays`. Asked once per record for the life of the app and kept
 * in memory. A record that the catalogue does not know is kept as an answer (no plays). A failure is
 * not kept, and neither is an answer that the API marked partial, because the API finishes it in the
 * background. A partial answer is asked once more after the wait the API names ([Reply.later]); while
 * that re-ask runs, the partial plays are given out again without a request. A whole re-ask is kept and
 * its record is sent on [arrivals], so a page that ranked the part can rank again. Two asks for one record
 * at once make one request. The request runs in [scope], so a page that is left before the answer arrives
 * does not cancel it, and the answer is kept for the next ask.
 *
 * Thread-safe: the maps are touched under [lock] only, and nothing waits while holding it.
 */
class WorldPlays(private val scope: CoroutineScope, private val fetch: suspend (PlaysRecord) -> Reply<RecordPlays>) {
    constructor(http: OkHttpClient, scope: CoroutineScope, wait: suspend (Long) -> Unit = { delay(it) }) :
        this(scope, { record -> ask(http, scope, wait, record, second = false) })

    private val lock = Any()
    private val known = HashMap<PlaysRecord, Map<TrackPlace, Long>>()
    private val running = HashMap<PlaysRecord, Deferred<Reply<RecordPlays>>>()

    /** Partial plays, held only while their re-ask runs. */
    private val settling = HashMap<PlaysRecord, Map<TrackPlace, Long>>()

    /** Raised by [forget]. A re-ask started before it belongs to the account that signed out. */
    private var account = 0

    private val arrived = MutableSharedFlow<PlaysRecord>(extraBufferCapacity = 64)

    /** The records whose whole plays arrived after partial ones were given out. */
    val arrivals: SharedFlow<PlaysRecord> = arrived

    /** The plays if they are already known, without asking. */
    fun cached(record: PlaysRecord): Map<TrackPlace, Long>? = synchronized(lock) { known[record] }

    /** The plays by place, from memory or from the API; null when the request failed. */
    suspend fun plays(record: PlaysRecord): Map<TrackPlace, Long>? {
        val asking = synchronized(lock) {
            known[record]?.let { return it }
            settling[record]?.let { return it }
            running[record] ?: scope.async(Dispatchers.IO) {
                try {
                    fetch(record).also { answer ->
                        val places = answer.value.listensByPlace
                        synchronized(lock) {
                            if (answer.whole) known[record] = places else answer.later?.let { settle(record, places, it) }
                        }
                    }
                } finally {
                    synchronized(lock) { running.remove(record) }
                }
            }.also { running[record] = it }
        }
        return try {
            asking.await().value.listensByPlace
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            null
        } catch (_: Exception) {
            null
        }
    }

    /** Holds the partial plays while the re-ask runs, and keeps the re-ask's answer when it is whole. Called under
     * [lock]. */
    private fun settle(record: PlaysRecord, places: Map<TrackPlace, Long>, later: Deferred<Reply<RecordPlays>?>) {
        settling[record] = places
        val account = this.account
        scope.launch {
            val second = try { later.await() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            synchronized(lock) {
                if (account != this@WorldPlays.account) return@launch
                settling.remove(record)
                if (second == null || !second.whole) return@launch
                known[record] = second.value.listensByPlace
            }
            arrived.tryEmit(record)
        }
    }

    /** Forgets every answer. Called on sign-out. */
    fun forget() = synchronized(lock) {
        known.clear()
        settling.clear()
        account++
    }

    companion object {
        private suspend fun ask(
            http: OkHttpClient,
            scope: CoroutineScope,
            wait: suspend (Long) -> Unit,
            record: PlaysRecord,
            second: Boolean,
        ): Reply<RecordPlays> {
            if (record.artist.isBlank() || record.album.isBlank()) return Reply(RecordPlays.EMPTY, whole = true, later = null)
            val url = (Hosts.API + "metadata/plays").toHttpUrl().newBuilder()
                .addQueryParameter("artist", record.artist)
                .addQueryParameter("album", record.album)
                .apply { if (record.tracks > 0) addQueryParameter("tracks", record.tracks.toString()) }
                .apply { if (!record.release.isNullOrBlank()) addQueryParameter("release", record.release) }
                .build()
            val request = Request.Builder().url(url).header(AppKey.HEADER, AppKey.VALUE).build()
            return http.newCall(request).await().use { response ->
                if (response.code !in 200..299) throw ApiException.Status(response.code)
                val plays = WireJson.decodeFromString(RecordPlays.serializer(), response.body.string())
                val marks = AnswerMarks.of(response)
                when {
                    !marks.partial -> Reply(plays, whole = true, later = null)
                    second -> Reply(plays, whole = false, later = null)
                    else -> Reply(plays, whole = false, later = reAsk(scope, marks, wait) { ask(http, scope, wait, record, second = true) })
                }
            }
        }
    }
}
