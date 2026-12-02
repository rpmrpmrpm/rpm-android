package com.rpm.player.phone.profile

import android.content.SharedPreferences
import com.rpm.player.core.cloud.CloudTrack
import com.rpm.player.core.cloud.CommunityClient
import com.rpm.player.core.cloud.FavoriteChange
import com.rpm.player.core.cloud.PersonProfile
import com.rpm.player.core.cloud.sendFavorites
import com.rpm.player.core.library.CloudAlbum
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Publishes what the reader hearts to the Favourites tab of their page, while they show their favourites there
 * ([PersonProfile.sharesFavorites]). Nothing is sent while they are off.
 *
 * - **First publish.** The phone keeps the [PersonProfile.favoritesSince] it last published everything under. When the
 *   profile names another (the switch was turned on, here or on another device), every hearted song and record is sent,
 *   [FavoriteChange.MOST] at a time, and the new value is kept.
 * - **After that,** each heart given or taken on this phone is sent as one change: the hearted set is compared with the
 *   one seen before. Changes made on other devices are theirs to send. A send that fails is kept and tried again.
 *
 * Every call runs on the main thread.
 */
class FavoritesPublisher(
    private val community: CommunityClient,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** The hearted songs and records last seen, by [FavoriteChange.key]; null until the first look. */
    private var seen: Map<String, FavoriteChange>? = null
    private var seenFor: String? = null
    private val waiting = LinkedHashMap<String, FavoriteChange>()
    private var sending: Job? = null

    /**
     * What the reader hearts now ([hearted], every item `on`), for [userId], whose own profile is [profile]. Sends the
     * first publish or the changes since the last look, as the profile allows.
     */
    fun follow(userId: String, profile: PersonProfile?, hearted: List<FavoriteChange>) {
        val now = hearted.associateBy { it.key }
        if (seenFor != userId) {
            seen = null
            waiting.clear()
            seenFor = userId
        }
        if (profile == null || profile.userId != userId || !profile.sharesFavorites) {
            // Off: nothing is sent. Turning it on starts with a first publish, so nothing seen now needs keeping.
            seen = null
            waiting.clear()
            return
        }
        val before = seen
        seen = now
        if (publishedFor(userId) != profile.favoritesSince) {
            publishAll(userId, profile.favoritesSince, hearted)
            return
        }
        if (before == null) return
        val at = clock()
        for ((key, item) in now) if (key !in before) waiting[key] = item.copy(changedAt = at)
        for ((key, item) in before) if (key !in now) waiting[key] = item.copy(on = false, changedAt = at, addedAt = 0)
        if (waiting.isNotEmpty()) sendWaiting()
    }

    /** Sends everything hearted now, the first publish under [since], from the switch on the reader's own page. */
    suspend fun publishNow(userId: String, since: Long, hearted: List<FavoriteChange>) {
        seenFor = userId
        seen = hearted.associateBy { it.key }
        sendAll(userId, since, hearted)
    }

    private fun publishAll(userId: String, since: Long, hearted: List<FavoriteChange>) {
        if (sending?.isActive == true) return
        sending = scope.launch { sendAll(userId, since, hearted) }
    }

    private suspend fun sendAll(userId: String, since: Long, hearted: List<FavoriteChange>) {
        val at = clock()
        try {
            for (batch in hearted.map { it.copy(changedAt = at) }.chunked(FavoriteChange.MOST)) community.sendFavorites(batch)
            prefs.edit().putLong(KEY + userId, since).apply()
        } catch (stop: CancellationException) {
            throw stop
        } catch (_: Exception) {
            // Not kept as published: the next look tries the whole of it again.
        }
    }

    private fun sendWaiting() {
        if (sending?.isActive == true) return
        sending = scope.launch {
            var tries = 0
            while (waiting.isNotEmpty() && tries < 5) {
                val batch = waiting.values.take(FavoriteChange.MOST)
                try {
                    community.sendFavorites(batch)
                    // Only what went: a newer change to the same item made while it was on its way stays.
                    for (item in batch) if (waiting[item.key] == item) waiting.remove(item.key)
                    tries = 0
                } catch (stop: CancellationException) {
                    throw stop
                } catch (_: Exception) {
                    tries++
                    delay(RETRY_MS * tries)
                }
            }
        }
    }

    private fun publishedFor(userId: String): Long = prefs.getLong(KEY + userId, 0)

    companion object {
        private const val KEY = "favorites.publishedFor."
        private const val RETRY_MS = 30_000L

        /** .NET ticks of 1970-01-01, the zero of the favourite marks' [CloudTrack] times. */
        private const val EPOCH_TICKS = 621_355_968_000_000_000L

        /** A hearted song as the page shows it. */
        fun of(track: CloudTrack, now: Long): FavoriteChange? {
            val title = track.title?.trim().orEmpty()
            val artist = track.artist?.trim().orEmpty()
            if (title.isEmpty() || artist.isEmpty()) return null
            val ticks = track.tags?.favoritedAt ?: 0
            val added = if (ticks > EPOCH_TICKS) (ticks - EPOCH_TICKS) / 10_000 else now
            return FavoriteChange(FavoriteChange.SONG, on = true, changedAt = now, addedAt = added, artist = artist, title = title, album = track.album?.trim().orEmpty())
        }

        /** A hearted record, by its album artist. */
        fun of(album: CloudAlbum, now: Long): FavoriteChange? {
            if (album.album.isBlank() || album.artist.isBlank()) return null
            val year = album.tracks.firstNotNullOfOrNull { it.tags?.year?.takeIf { y -> y > 0 } }
            return FavoriteChange(FavoriteChange.ALBUM, on = true, changedAt = now, addedAt = now, artist = album.artist.trim(), title = album.album.trim(), year = year)
        }
    }
}
