package com.rpm.player.phone.upload

import com.rpm.player.core.cloud.CloudTrack
import com.rpm.player.core.library.CloudAlbum
import com.rpm.player.core.upload.LibraryFacts

/** Words that say which string was asked for, and with what. */
object TestWords : Words {
    override fun of(id: Int, vararg args: String): String = (listOf("#$id") + args).joinToString("|")
    override fun time(minutes: Int): String = "$minutes min"
}

fun song(
    id: Long, album: Long = 1, albumTitle: String = "The Book of Secrets", artist: String = "Loreena McKennitt",
    title: String? = "Song $id", track: Int = id.toInt(), bytes: Long = 100,
) = LibraryItem(
    id, album,
    LibraryFacts(title = title, artist = artist, albumArtist = artist, album = albumTitle, trackNumber = track, duration = 200.0, fileExtension = ".m4a", bytes = bytes),
    fileName = "file $id.m4a",
)

fun wallAlbum(titles: List<String>, album: String = "The Book of Secrets", artist: String = "Loreena McKennitt") =
    CloudAlbum("k-$album", album, artist, titles.mapIndexed { at, title -> CloudTrack(rpmId = "r$at", sha256 = "", title = title, artist = artist, album = album) })

fun heldAlbums(vararg own: CloudAlbum) = HeldMusic(own.toList(), emptyList(), "this phone")
