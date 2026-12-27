package com.rpm.player.core.upload

import com.rpm.player.core.cloud.CatalogueTags
import java.util.Base64
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * The private half of a track: its tags, its art and its id. A desktop reads it to rebuild the file (TagSidecar), so
 * the names are the desktop's.
 */
internal object Sidecar {
    /** The sidecar's JSON. A field with no value is left out, as the desktop does, and so is a MusicBrainz field that
     * holds an rpm id. */
    fun json(tags: TrackTags, rpmId: String, path: String, extension: String, art: Picture?): String = buildJsonObject {
        put("Version", JsonPrimitive(5))
        put("RelativePath", JsonPrimitive(path))
        put("Extension", JsonPrimitive(extension))
        for ((field, value) in TrackIds.withoutRpmIds(tags).values) {
            if (field == TagField.RpmId || value.isEmpty) continue
            put(
                field.wire,
                when (value) {
                    is TagValue.Text -> JsonPrimitive(value.text)
                    is TagValue.Whole -> JsonPrimitive(value.whole)
                    is TagValue.Real -> JsonPrimitive(value.real)
                },
            )
        }
        put("RpmId", JsonPrimitive(rpmId))
        if (art != null) {
            put("Art", JsonPrimitive(Base64.getEncoder().encodeToString(art.bytes)))
            put("ArtMime", JsonPrimitive(art.mime))
        }
    }.toString()

    /** The catalogue fields of a track, which `complete` writes to the account's row: the web's catalogueTags. */
    fun catalogue(tags: TrackTags, extension: String): CatalogueTags = CatalogueTags(
        durationSeconds = tags.real(TagField.DurationSeconds),
        trackNumber = tags.whole(TagField.TrackNumber),
        trackCount = tags.whole(TagField.TrackCount),
        discNumber = tags.whole(TagField.DiscNumber),
        discCount = tags.whole(TagField.DiscCount),
        year = tags.whole(TagField.Year),
        genre = tags.text(TagField.Genre),
        albumArtist = tags.text(TagField.AlbumArtist),
        extension = extension,
        channels = tags.whole(TagField.Channels),
        sampleRate = tags.whole(TagField.SampleRate),
        bitsPerSample = tags.whole(TagField.BitsPerSample),
        bitrateKbps = tags.whole(TagField.BitrateKbps),
        codecDescription = tags.text(TagField.CodecDescription),
        work = tags.text(TagField.Work),
        movementName = tags.text(TagField.MovementName),
        movementNumber = tags.whole(TagField.MovementNumber),
        composer = tags.text(TagField.Composers),
        // 0 is "not known", which the store reads as no answer and not as clean.
        advisory = tags.whole(TagField.Advisory),
    )
}
