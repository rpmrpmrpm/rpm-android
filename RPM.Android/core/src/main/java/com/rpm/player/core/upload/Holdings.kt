package com.rpm.player.core.upload

import com.rpm.player.core.cloud.CloudTrack
import kotlin.math.abs
import kotlinx.serialization.Serializable

/** A song by its name and length in seconds, to find a track the account holds under another hash. */
@Serializable
data class SongKey(val title: String, val artist: String, val album: String, val duration: Double)

/**
 * What the account holds: every stored copy by the hash of its audio, and every stored track by its name. A run builds
 * it once from the listing and adds each track it completes, so the same audio twice in one queue is found the second
 * time. Not safe to change from two threads; the engine keeps it on its own.
 */
class Holdings(tracks: List<CloudTrack> = emptyList()) {
    private class Song(val rpmId: String, val duration: Double, val track: Int, val disc: Int)

    private val copiesByHash = HashMap<String, MutableList<StoredCopy>>()

    /** Title, artist and album, trimmed and lower-cased, to the tracks with that name. */
    private val songs = HashMap<List<String>, MutableList<Song>>()

    init {
        for (track in tracks) {
            // A linked track is in the person's own storage: cloud/verify answers for stored files only.
            if (track.isLinked) continue
            val copy = Release.copy(track)
            copiesByHash.getOrPut(track.sha256) { mutableListOf() } += copy
            addSong(copy, track.title, track.artist, track.album, track.tags?.durationSeconds ?: 0.0)
        }
    }

    fun add(sha256: String, copy: StoredCopy, song: SongKey?) {
        copiesByHash.getOrPut(sha256) { mutableListOf() } += copy
        if (song != null) addSong(copy, song.title, song.artist, song.album, song.duration)
    }

    /** Every copy the account stores of this audio, with the record each is on. Empty when it holds none. */
    fun copies(sha256: String): List<StoredCopy> = copiesByHash[sha256].orEmpty()

    /**
     * A stored track with the same title, artist and album (trimmed, any case, none of them blank), a length within
     * 1 second, and the same track and disc number where both state one; or null. It keeps a song from showing twice
     * when the phone's copy of the audio is not byte for byte the copy a desktop stored. The numbers keep apart two
     * tracks of one record with the same name, such as two interludes of the same length.
     */
    fun sameSong(title: String?, artist: String?, album: String?, duration: Double, track: Int, disc: Int): String? {
        if (duration <= 0) return null
        return songs[key(title, artist, album) ?: return null]?.firstOrNull {
            abs(it.duration - duration) <= 1 && Release.agrees(it.track, track) && Release.agrees(it.disc, disc)
        }?.rpmId
    }

    private fun addSong(copy: StoredCopy, title: String?, artist: String?, album: String?, duration: Double) {
        if (duration <= 0) return
        songs.getOrPut(key(title, artist, album) ?: return) { mutableListOf() } += Song(copy.rpmId, duration, copy.track, copy.disc)
    }

    private fun key(vararg names: String?): List<String>? =
        names.map { it.orEmpty().trim().lowercase() }.takeIf { parts -> parts.none { it.isEmpty() } }
}
