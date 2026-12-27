package com.rpm.player.core.upload

import kotlinx.serialization.Serializable

/**
 * What the phone's music library (MediaStore) says about a song: the names the picker shows and the queue is ordered
 * by before the file is read. 0 is "not known" for the numbers.
 *
 * @property duration seconds.
 * @property fileExtension with the dot (".m4a"), from the song's file name.
 */
@Serializable
data class LibraryFacts(
    val title: String? = null,
    val artist: String? = null,
    val albumArtist: String? = null,
    val album: String? = null,
    val genre: String? = null,
    val composer: String? = null,
    val trackNumber: Int = 0,
    val trackCount: Int = 0,
    val discNumber: Int = 0,
    val year: Int = 0,
    val duration: Double = 0.0,
    val fileExtension: String = "",
    val bytes: Long = 0,
)

/**
 * The file's tags with the library's values where the file has none.
 *
 * MediaStore reads its values from the same tags, and makes one up where a tag is missing (the title becomes the file
 * name, the album the folder's name), so the file's own value is the better one. The phone's source leaves the made-up
 * names out of the facts.
 */
fun TrackTags.filledFrom(facts: LibraryFacts): TrackTags {
    val (title, marked) = ExplicitMark.split(facts.title)
    val texts = listOf(
        TagField.Title to title, TagField.Artist to facts.artist, TagField.AlbumArtist to facts.albumArtist,
        TagField.Album to facts.album, TagField.Genre to facts.genre, TagField.Composers to facts.composer,
    )
    val numbers = listOf(
        TagField.TrackNumber to facts.trackNumber, TagField.TrackCount to facts.trackCount,
        TagField.DiscNumber to facts.discNumber, TagField.Year to facts.year,
    )
    var tags = this
    for ((field, value) in texts) {
        if (!value.isNullOrBlank() && text(field).isNullOrBlank()) {
            tags = tags.with(field to TagValue.Text(value))
            if (field == TagField.Title && marked) tags = tags.with(TagField.Advisory to TagValue.Whole(ExplicitMark.ADVISORY_EXPLICIT))
        }
    }
    for ((field, value) in numbers) if (value > 0 && whole(field) <= 0) tags = tags.with(field to TagValue.Whole(value))
    if (real(TagField.DurationSeconds) <= 0 && facts.duration > 0) tags = tags.with(TagField.DurationSeconds to TagValue.Real(facts.duration))
    return tags
}
