package com.rpm.player.core.upload

import com.rpm.player.core.cloud.CloudTrack
import kotlinx.serialization.Serializable

/**
 * One copy of a recording that the account stores, with where it sits on its record.
 *
 * @property release the record, as [Release.of] gives it. Null when the copy has no album name.
 * @property track 0 is "not known", as for [disc].
 */
@Serializable
data class StoredCopy(val rpmId: String, val release: String? = null, val track: Int = 0, val disc: Int = 0)

/**
 * Which record a track is on, to compare two copies of the same audio. These are the desktop's CloudAdoption rules, as
 * the web has them.
 */
object Release {
    /** The desktop's own pattern: it strips "Album (Disc 2)" and the like, so a set groups as one record. */
    private val DISC_SUFFIX = Regex("[\\s\\-\u2013\u2014_:,]*[(\\[]?\\s*(cd|disc|disk)\\s*[-_ ]?\\d+\\s*[)\\]]?$", RegexOption.IGNORE_CASE)

    /** The album name without its disc decoration. A name that is nothing but a decoration keeps it: an album called
     * "Disc 2" would otherwise become the empty string and join every untitled record. */
    fun normalizedAlbumName(album: String): String {
        val trimmed = album.trim()
        return trimmed.replace(DISC_SUFFIX, "").trim().ifEmpty { trimmed }
    }

    /**
     * The record as a key: its album artist (the artist when there is none) and its album name without the disc
     * decoration. The path is not used, because two machines may file one record differently. Null when there is no
     * album name, because then nothing shows that two files are on one record.
     */
    fun of(albumArtist: String?, artist: String?, album: String?): String? {
        if (album.isNullOrBlank()) return null
        val owner = if (albumArtist.isNullOrBlank()) artist else albumArtist
        return "tags:${norm(owner)}|${norm(normalizedAlbumName(album))}"
    }

    /** A stored copy as its catalogue row describes it. */
    fun copy(track: CloudTrack): StoredCopy = StoredCopy(
        rpmId = track.rpmId,
        release = of(track.tags?.albumArtist, track.artist, track.album),
        track = maxOf(0, track.tags?.trackNumber ?: 0),
        disc = maxOf(0, track.tags?.discNumber ?: 0),
    )

    /** Whether two copies of the same audio are one track: the same record, and the same track and disc number where
     * both sides state one. A side with no record is never the same release. The ids are not compared. */
    fun same(a: StoredCopy, b: StoredCopy): Boolean =
        a.release != null && a.release == b.release && agrees(a.track, b.track) && agrees(a.disc, b.disc)

    /**
     * The id a track about to be uploaded should take: a stored copy of the same audio on the same record, or null when
     * there is none. One master on an album and on a compilation is the same audio, and each is a track of its own.
     * When the track's own id ([ownId], any case) is one of the copies, that copy wins: it is this file's earlier
     * upload.
     */
    fun sameReleaseCopy(copies: List<StoredCopy>, track: StoredCopy, ownId: String?): String? =
        (copies.firstOrNull { ownId != null && it.rpmId.equals(ownId, ignoreCase = true) } ?: copies.firstOrNull { same(it, track) })?.rpmId

    /** Two track or disc numbers agree when they are equal or either is unknown (0 or less). */
    internal fun agrees(a: Int, b: Int): Boolean = a <= 0 || b <= 0 || a == b

    private fun norm(text: String?): String = text.orEmpty().trim().lowercase()
}
