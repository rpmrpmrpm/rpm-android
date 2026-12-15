package com.rpm.player.core.library

import com.rpm.player.core.cloud.CloudTrack
import com.rpm.player.core.cloud.CloudTrackTags
import com.rpm.player.core.cloud.FileSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * How linked tracks are filed into albums ([AlbumWall.linkedPath]). A linked folder is filed by the person and can hold
 * loose tracks of many records. The desktop, the web app and the iPhone have the same cases (`CloudAlbumGroupingTests.cs`,
 * `library.test.ts`, `AlbumGroupingTests.swift`).
 */
class LinkedAlbumsTest {

    private fun linked(path: String, album: String?, artist: String? = null, albumArtist: String? = null) = CloudTrack(
        rpmId = "linked-$path",
        relativePath = path,
        title = path,
        artist = artist,
        album = album,
        tags = CloudTrackTags(albumArtist = albumArtist),
        source = FileSource.Linked,
        provider = "dropbox",
    )

    private fun own(path: String, album: String?) = CloudTrack(rpmId = "own-$path", relativePath = path, title = path, album = album)

    @Test fun aLinkedTrackIsFiledInAFolderNamedAfterItsAlbum() {
        val cases = listOf(
            Triple("User Tracks/Rosa Parks.mp3", "Aquemini", "User Tracks/Aquemini/Rosa Parks.mp3"),
            Triple("Music/OutKast/Aquemini/03 Rosa Parks.mp3", "Aquemini", "Music/OutKast/Aquemini/03 Rosa Parks.mp3"),
            Triple("Music/OutKast/AQUEMINI/03 Rosa Parks.mp3", "Aquemini", "Music/OutKast/AQUEMINI/03 Rosa Parks.mp3"),
            Triple("User Tracks/Jump Around.mp3", null, "User Tracks/Jump Around.mp3"),
            Triple("User Tracks/Jump Around.mp3", " ", "User Tracks/Jump Around.mp3"),
            Triple("Stuff/2-01 Outro.flac", "Record (Disc 2)", "Stuff/Record/2-01 Outro.flac"),
            Triple("Record (Disc 2)/2-01 Outro.flac", "Record (Disc 2)", "Record (Disc 2)/2-01 Outro.flac"),
            Triple("Live/01 Intro.flac", "Live: 1999", "Live/Live 1999/01 Intro.flac"),
            Triple("Live 1999/01 Intro.flac", "Live: 1999", "Live 1999/01 Intro.flac"),
            Triple("Mixes/01 x.flac", "AC/DC Live", "Mixes/AC DC Live/01 x.flac"),
            Triple("Rosa Parks.mp3", "Aquemini", "Aquemini/Rosa Parks.mp3"),
            Triple("\\Music\\Rosa Parks.mp3", "Aquemini", "Music/Aquemini/Rosa Parks.mp3"),
        )
        for ((path, album, filed) in cases) {
            assertEquals("$path on $album", filed, AlbumWall.linkedPath(path, album))
        }
    }

    @Test fun aLinkedTrackWithNoPathHasNoPlace() {
        assertNull(AlbumWall.linkedPath(null, "Aquemini"))
    }

    @Test fun linkedLooseTracksOfTwoRecordsInOneFolderAreTwoAlbums() {
        val albums = AlbumWall.group(listOf(
            linked("User Tracks/Rosa Parks.mp3", "Aquemini", artist = "OutKast"),
            linked("User Tracks/Jump Around.mp3", "House of Pain", artist = "House of Pain"),
        ))
        assertEquals(2, albums.size)
    }

    @Test fun aLinkedCompilationIsOneAlbumWithLooseTracksOfItInTheFolderAbove() {
        val albums = AlbumWall.group(listOf(
            linked("Mixes/Now 22/01 Rhythm Is a Dancer.flac", "Now 22", artist = "Snap!", albumArtist = "Various Artists"),
            linked("Mixes/Now 22/02 Ebeneezer Goode.flac", "Now 22", artist = "The Shamen", albumArtist = "Various Artists"),
            linked("Mixes/03 Sleeping Satellite.flac", "Now 22", artist = "Tasmin Archer"),
            linked("Mixes/04 Would I Lie to You.flac", "Now 22", artist = "Charles & Eddie"),
        ))
        assertEquals(1, albums.size)
    }

    @Test fun aLinkedSetWithTheDiscInItsAlbumNameIsOneAlbum() {
        val albums = AlbumWall.group(listOf(
            linked("Stuff/1-01 Intro.flac", "Record (Disc 1)"),
            linked("Stuff/2-01 Outro.flac", "Record (Disc 2)"),
        ))
        assertEquals(1, albums.size)
    }

    @Test fun aLinkedFolderThatNamesItsAlbumIsOneAlbumWithItsUntaggedTracks() {
        val albums = AlbumWall.group(listOf(
            linked("Music/OutKast/Aquemini/01 Hold On.mp3", "Aquemini"),
            linked("Music/OutKast/Aquemini/02 Return of the G.mp3", "aquemini"),
            linked("Music/OutKast/Aquemini/03 Rosa Parks.mp3", null),
        ))
        assertEquals(1, albums.size)
    }

    /** rpm filed its own library as Artist/Album/track, so there the folder alone is the album, whatever the tags say. */
    @Test fun tracksOfRpmsOwnLibraryStillGroupByFolderAlone() {
        val albums = AlbumWall.group(listOf(
            own("Band/Record/01 One.flac", "Record"),
            own("Band/Record/02 Two.flac", "Record (Bonus)"),
        ))
        assertEquals(1, albums.size)
    }

    /** The wall names a linked record from its tags, and its loose tracks do not take the name of the folder they sit in. */
    @Test fun aLinkedRecordOnTheWallIsNamedFromItsAlbum() {
        val wall = AlbumWall.group(listOf(linked("User Tracks/Rosa Parks.mp3", "Aquemini", artist = "OutKast")))
        assertEquals(listOf("Aquemini"), wall.map { it.album })
        assertEquals(listOf("OutKast"), wall.map { it.artist })
    }

    /** The folder name is cleaned as the desktop cleans every path segment. */
    @Test fun aFolderNameIsCleanedAsTheDesktopCleansIt() {
        assertEquals("AC DC Live", FolderName.sanitized("AC/DC   Live"))
        assertEquals("What", FolderName.sanitized("What?..."))
        assertEquals("CON_", FolderName.sanitized("con".uppercase()))
        assertEquals("con_", FolderName.sanitized("con"))
        assertEquals("", FolderName.sanitized(" ?* "))
        assertEquals(120, FolderName.sanitized("a".repeat(200)).length)
    }
}
