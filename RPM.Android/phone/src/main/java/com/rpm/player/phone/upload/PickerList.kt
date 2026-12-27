package com.rpm.player.phone.upload

import com.rpm.player.core.R
import com.rpm.player.core.library.CloudAlbum
import com.rpm.player.core.library.StarterTracks
import com.rpm.player.core.upload.ExplicitMark
import com.rpm.player.core.upload.QueuedPlaylist
import com.rpm.player.core.upload.QueuedTrack
import com.rpm.player.core.upload.Release
import com.rpm.player.core.upload.TrackOrigin
import java.text.Collator

/**
 * An album of the phone's music library.
 *
 * @property artist the album artist, else the artist.
 * @property tracks its songs, by disc and track number.
 * @property alreadyHeld the collection has this album already, so it starts unticked.
 */
class PickerAlbum(val id: Long, val title: String, val artist: String, val tracks: List<LibraryItem>, val alreadyHeld: Boolean) {
    /** The queued-track ids of its songs. */
    val trackIds: List<String> = tracks.map { it.trackId }
}

/**
 * What the own collection holds, to mark the phone's albums, songs and playlists that are in it already.
 *
 * @param own the own shelf as read. Starter records are not the person's music and are left out.
 * @param playlists the names of the account's playlists.
 * @param label the label in brackets that the upload adds to a playlist name that is taken (`Upload_PlaylistLabel`).
 */
class HeldMusic(own: List<CloudAlbum>, playlists: List<String>, private val label: String) {
    /** The album's record key ([Release.of]) to the sets of track titles of the collection's albums with that key. */
    private val titles: Map<String, List<Set<String>>> = own.filterNot { StarterTracks.isStarter(it) }
        .mapNotNull { album -> Release.of(album.artist, album.artist, album.album)?.let { it to album.tracks.mapTo(HashSet()) { track -> title(track.title) } } }
        .groupBy({ it.first }, { it.second })

    private val playlists: Set<String> = playlists.mapTo(HashSet(), ::name)

    /** Whether the account has a playlist with this name, or with this name and the label in brackets, as the upload
     * names it when the name is taken. The tracks are not compared: the phone's songs have no rpm ids before they are
     * uploaded. */
    fun holdsPlaylist(called: String): Boolean = name(called) in playlists || name("$called ($label)") in playlists

    /** Whether the collection has an album with the same album artist (else artist) and album, holding every one of
     * these titles. Names compare without regard to case and surrounding spaces. */
    fun holds(albumArtist: String?, artist: String?, album: String?, wanted: List<String?>): Boolean {
        if (wanted.isEmpty()) return false
        val held = titles[Release.of(albumArtist, artist, album) ?: return false] ?: return false
        val names = wanted.map(::title)
        return held.any { it.containsAll(names) }
    }

    fun holds(item: LibraryItem): Boolean = with(item.facts) { holds(albumArtist, artist, album, listOf(item.title)) }

    private companion object {
        fun name(name: String): String = name.trim().lowercase()
        fun title(title: String?): String = ExplicitMark.split(title).first.orEmpty().trim().lowercase()
    }
}

/**
 * The picker's list of the phone's music library: its albums, songs and playlists, what starts ticked, and the footer.
 * Ticks are queued-track ids for songs and albums, and source ids for playlists. The iPhone's `PickerList`.
 *
 * @param held null while the own collection has not been read: then nothing is marked as held.
 */
class PickerList(items: List<LibraryItem>, val playlists: List<LibraryPlaylist>, held: HeldMusic?) {
    private val byId: Map<Long, LibraryItem> = items.associateBy { it.id }

    /** The songs, by title. */
    val songs: List<LibraryItem> = items.sortedByNames { listOf(it.title) }

    /** The albums, by title and then by artist. */
    val albums: List<PickerAlbum> = items.groupBy { it.albumId }.map { (id, songs) ->
        val tracks = songs.sortedWith(compareBy({ it.facts.discNumber }, { it.facts.trackNumber }))
        val first = tracks.first()
        PickerAlbum(
            id,
            title = first.album,
            artist = first.owner,
            tracks = tracks,
            alreadyHeld = held?.holds(first.facts.albumArtist, first.facts.artist, first.facts.album, tracks.map { it.title }) == true,
        )
    }.sortedByNames { listOf(it.title, it.artist) }

    /** The ids of the songs the collection holds: same album artist (else artist), album and title. */
    val heldSongs: Set<Long> = if (held == null) emptySet() else items.filter(held::holds).mapTo(HashSet()) { it.id }

    /** The source ids of the playlists the account has under the same name. */
    val heldPlaylists: Set<String> = if (held == null) emptySet() else playlists.filter { held.holdsPlaylist(it.name) }.mapTo(HashSet()) { it.sourceId }

    /** Every song of every album the collection does not hold. */
    fun startTicks(): Set<String> = albums.filterNot { it.alreadyHeld }.flatMapTo(HashSet()) { it.trackIds }

    /** The songs to upload: those ticked, and the songs of the playlists ticked, in the list's order. */
    fun queued(tracks: Set<String>, ticked: Set<String>): List<QueuedTrack> {
        val ids = picked(tracks, ticked)
        return queued(songs.filter { it.id in ids })
    }

    /** The playlists ticked, each with its songs in its order. */
    fun queuedPlaylists(ticked: Set<String>): List<QueuedPlaylist> = playlists.filter { it.sourceId in ticked }.map { list ->
        QueuedPlaylist(list.sourceId, list.name, list.items.filter { it in byId }.map { QueuedTrack.idFor(TrackOrigin.Library(it)) })
    }

    /** "214 tracks (1.1 GB)" and "19 albums picked". An album counts as picked when all its songs are. */
    fun footer(tracks: Set<String>, ticked: Set<String>, words: Words): Pair<String, String> {
        val ids = picked(tracks, ticked)
        val size = ids.sumOf { byId[it]?.facts?.bytes?.coerceAtLeast(0) ?: 0 }
        val whole = albums.count { album -> album.tracks.all { it.id in ids } }
        return SetupText.tracks(ids.size, size, words) to words.count(whole, R.string.Upload_AlbumsPickedOne, R.string.Upload_AlbumsPicked)
    }

    /** The songs of the ticks and of the playlists ticked. A tick of a song that left the library is not counted. */
    private fun picked(tracks: Set<String>, ticked: Set<String>): Set<Long> {
        val ids = byId.values.filter { it.trackId in tracks }.mapTo(HashSet()) { it.id }
        for (list in playlists) if (list.sourceId in ticked) list.items.filterTo(ids) { it in byId }
        return ids
    }
}

/** Sorted as the phone's language sorts names. Each name's sort key is made once: a library has thousands of songs. */
private fun <T> List<T>.sortedByNames(names: (T) -> List<String>): List<T> {
    val collator = Collator.getInstance()
    return map { it to names(it).map(collator::getCollationKey) }
        .sortedWith { (_, a), (_, b) -> a.indices.firstNotNullOfOrNull { at -> a[at].compareTo(b[at]).takeIf { it != 0 } } ?: 0 }
        .map { it.first }
}
