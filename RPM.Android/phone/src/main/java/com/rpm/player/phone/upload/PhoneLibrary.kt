package com.rpm.player.phone.upload

import com.rpm.player.core.upload.LibraryFacts
import com.rpm.player.core.upload.QueuedTrack
import com.rpm.player.core.upload.TrackOrigin

/**
 * What rpm reads from one song of the phone's music library (MediaStore).
 *
 * @property fileName the song's file name. A song without a title of its own is shown by it.
 * @property folder the folder the file is in. A record without a name of its own is shown by it, as MediaStore does.
 */
data class LibraryItem(val id: Long, val albumId: Long, val facts: LibraryFacts, val fileName: String = "", val folder: String = "") {
    val title: String get() = facts.title?.ifBlank { null } ?: fileName.substringBeforeLast('.')

    /** The album artist, else the artist, or empty when neither is known. */
    val owner: String get() = facts.albumArtist?.ifBlank { null } ?: facts.artist.orEmpty()

    val album: String get() = facts.album?.ifBlank { null } ?: folder

    /** Its id in the upload queue, which the picker's ticks are too. */
    val trackId: String get() = QueuedTrack.idFor(TrackOrigin.Library(id))
}

/** A playlist of the music library. [items] are the songs' ids in the playlist's order, with repeats. */
data class LibraryPlaylist(val sourceId: String, val name: String, val items: List<Long>)

/** How many songs the music library has, and what their files take. */
data class LibraryCount(val songs: Int, val bytes: Long) {
    companion object {
        fun of(items: List<LibraryItem>) = LibraryCount(items.size, items.sumOf { it.facts.bytes.coerceAtLeast(0) })
    }
}

/** The songs as queued tracks, in their order. */
fun queued(items: List<LibraryItem>): List<QueuedTrack> = items.map { item ->
    QueuedTrack(TrackOrigin.Library(item.id), item.fileName.ifBlank { item.title.ifBlank { "item" } + item.facts.fileExtension }, item.facts)
}
