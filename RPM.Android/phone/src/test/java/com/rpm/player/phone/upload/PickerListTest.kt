package com.rpm.player.phone.upload

import com.rpm.player.core.R
import com.rpm.player.core.library.StarterTracks
import com.rpm.player.phone.settings.bytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private val STARTERS = com.rpm.player.core.library.AlbumWall.group(StarterTracks.tracks)

/** The picker's list of the phone's music: what starts ticked, what the collection holds already, and the footer. */
class PickerListTest {
    private val w = TestWords
    private fun list(items: List<LibraryItem>, held: HeldMusic? = null, playlists: List<LibraryPlaylist> = emptyList()) = PickerList(items, playlists, held)
    private val arrival = song(5, album = 2, albumTitle = "Arrival", artist = "ABBA")

    @Test fun albumsGroupByTheLibrarysAlbumIdInTrackOrder() {
        val list = list(listOf(song(3, track = 2), song(1, track = 1), arrival))
        assertEquals(listOf("Arrival", "The Book of Secrets"), list.albums.map { it.title })
        assertEquals(listOf(1L, 3L), list.albums[1].tracks.map { it.id })
        assertEquals("Loreena McKennitt", list.albums[1].artist)
    }

    @Test fun anAlbumTheCollectionHoldsStartsUnticked() {
        val list = list(listOf(song(1, title = "Prologue"), song(2, title = "The Mummers' Dance"), arrival), heldAlbums(wallAlbum(listOf("Prologue", "The Mummers' Dance", "Skellig"))))
        assertTrue(list.albums.first { it.id == 1L }.alreadyHeld)
        assertEquals(setOf("library:5"), list.startTicks())
    }

    @Test fun anAlbumWithOneMoreTrackIsNotHeld() {
        val list = list(listOf(song(1, title = "Prologue"), song(2, title = "Night Ride Home")), heldAlbums(wallAlbum(listOf("Prologue"))))
        assertFalse(list.albums.first().alreadyHeld)
        assertEquals(setOf("library:1", "library:2"), list.startTicks())
    }

    @Test fun titlesAndNamesCompareWithoutCaseOrSpaces() {
        val held = heldAlbums(wallAlbum(listOf("Prologue"), album = "THE BOOK OF SECRETS", artist = " loreena mckennitt"))
        assertTrue(list(listOf(song(1, title = "prologue ")), held).albums.first().alreadyHeld)
    }

    @Test fun noListingMarksNothing() {
        val list = list(listOf(song(1)), playlists = listOf(LibraryPlaylist("a", "Road trip", emptyList())))
        assertEquals(setOf("library:1"), list.startTicks())
        assertTrue(list.heldSongs.isEmpty())
        assertTrue(list.heldPlaylists.isEmpty())
    }

    @Test fun starterRecordsAreNotHeld() {
        val starter = STARTERS.first()
        val items = starter.tracks.mapIndexed { at, track -> song(at + 1L, albumTitle = starter.album, artist = starter.artist, title = track.title) }
        assertFalse(list(items, HeldMusic(STARTERS, emptyList(), "")).albums.first().alreadyHeld)
    }

    @Test fun aSongTheCollectionHoldsIsMarked() {
        val items = listOf(song(1, title = "Prologue"), song(2, title = "Skellig"), song(5, 2, "Arrival", "ABBA", "Prologue"))
        assertEquals(setOf(1L), list(items, heldAlbums(wallAlbum(listOf("prologue ")))).heldSongs)
    }

    @Test fun aPlaylistTheAccountHasUnderItsNameOrWithTheLabelIsMarked() {
        val lists = listOf("a" to "Road trip", "b" to "Gym", "c" to "Calm", "d" to "Night").map { LibraryPlaylist(it.first, it.second, emptyList()) }
        val held = HeldMusic(emptyList(), listOf("road trip ", "Calm (this phone)", "Night (iPad)"), "this phone")
        assertEquals(setOf("a", "c"), list(emptyList(), held, lists).heldPlaylists)
    }

    @Test fun theFooterCountsTracksAndWholeAlbums() {
        val list = list(listOf(song(1, bytes = 1_000_000), song(2, bytes = 1_000_000), song(5, 2, "Arrival", bytes = 500_000)))
        assertEquals(w.of(R.string.Upload_TracksSize, "2", bytes(1_500_000)) to w.of(R.string.Upload_AlbumsPickedOne), list.footer(setOf("library:1", "library:5"), emptySet(), w))
    }

    @Test fun aTickedPlaylistBringsItsTracks() {
        val mix = LibraryPlaylist("p1", "Mix", listOf(2, 3, 2, 1))
        val list = list(listOf(song(1), song(2), song(4)), playlists = listOf(mix))
        assertEquals(setOf("library:1", "library:2", "library:4"), list.queued(setOf("library:4"), setOf("p1")).mapTo(HashSet()) { it.id })
        assertEquals(listOf("library:2", "library:2", "library:1"), list.queuedPlaylists(setOf("p1")).single().members)
        assertEquals(w.of(R.string.Upload_TracksSize, "3", bytes(300)), list.footer(setOf("library:4"), setOf("p1"), w).first)
    }

    @Test fun aTickOfASongThatLeftTheLibraryIsNotCountedOrUploaded() {
        val list = list(listOf(song(1), song(2)))
        val ticks = setOf("library:1", "library:3")
        assertEquals(listOf("library:1"), list.queued(ticks, emptySet()).map { it.id })
        assertEquals(w.of(R.string.Upload_TracksSizeOne, bytes(100)), list.footer(ticks, emptySet(), w).first)
    }

    @Test fun aSongWithoutATitleIsListedAndQueuedUnderItsFileName() {
        val list = list(listOf(song(1, title = null)))
        assertEquals("file 1", list.songs.single().title)
        assertEquals("file 1.m4a", list.queued(setOf("library:1"), emptySet()).single().name)
    }
}
