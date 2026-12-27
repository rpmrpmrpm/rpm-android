package com.rpm.player.phone.upload

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** What rpm takes from the phone's music library and from the system's file picker. */
class PhoneSourcesTest {
    private fun found(path: String, mime: String? = null, size: Long = 10) = FilePick.Found("content://$path", path, mime, size)

    @Test fun onlyAudioIsKeptAndWhatTheStoreCannotKeepIsCounted() {
        val picked = FilePick.tracks(listOf(found("a.mp3", size = 3), found("sub/b.flac", size = 4), found("cover.png"), found(".hidden.mp3"), found("c.ape")))
        assertEquals(listOf("a.mp3", "b.flac"), picked.tracks.map { it.name })
        assertEquals(1, picked.refused)
        assertEquals(7L, picked.bytes)
    }

    @Test fun aNameWithoutAnExtensionGoesByItsType() =
        assertEquals(listOf("Song.m4a"), FilePick.tracks(listOf(found("Song", "audio/mp4"))).tracks.map { it.name })

    @Test fun aSecondPickAddsItsFilesOnce() {
        val first = FilePick.tracks(listOf(found("a.mp3", size = 3)))
        val both = first.adding(FilePick.tracks(listOf(found("a.mp3", size = 3), found("b.flac", size = 4), found("c.ape"))))
        assertEquals(listOf("a.mp3", "b.flac"), both.tracks.map { it.name })
        assertEquals(7L, both.bytes)
        assertEquals(1, both.refused)
    }

    private val tagged = LibraryRow(1, 2, "01 SOS.mp3", "Arrival", title = "SOS", artist = "ABBA", album = "Arrival", track = 2_003, milliseconds = 200_500, bytes = 5)

    @Test fun aTaggedSongKeepsItsTags() {
        val facts = tagged.item()!!.facts
        assertEquals("SOS", facts.title)
        assertEquals("Arrival", facts.album)
        assertEquals(3, facts.trackNumber)
        assertEquals(2, facts.discNumber)
        assertEquals(200.5, facts.duration, 0.0)
    }

    @Test fun namesMediaStoreMadeUpAreLeftOutAndStillShown() {
        val item = LibraryRow(1, 2, "track.mp3", "Mixes", title = "track", artist = "<unknown>", album = "Mixes").item()!!
        assertNull(item.facts.title)
        assertNull(item.facts.artist)
        assertNull(item.facts.album)
        assertEquals("track", item.title)
        assertEquals("Mixes", item.album)
        assertEquals("", item.owner)
    }

    @Test fun aSharedFolderIsNoAlbum() = assertNull(tagged.copy(folder = "Download", album = "Download").item()!!.facts.album)

    @Test fun aFileTheStoreCannotKeepIsNoSong() {
        assertNull(tagged.copy(fileName = "a.ape").item())
        assertNull(tagged.copy(fileName = "a.mid", mime = "audio/midi").item())
        assertNotNull(tagged.copy(fileName = "a", mime = "audio/flac").item())
    }
}
