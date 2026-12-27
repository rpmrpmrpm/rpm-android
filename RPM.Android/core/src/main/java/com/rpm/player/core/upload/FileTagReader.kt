package com.rpm.player.core.upload

/**
 * A file's tags, from FFmpeg's metadata, as the web's tag reader (music-metadata) gives them.
 *
 * FFmpeg renames the common ID3, MP4 and Vorbis fields to its own keys ("title", "album_artist", "track"). Other ID3
 * frames keep their frame id ("TSRC"), an ID3 TXXX frame and an MP4 freeform atom are named by their description
 * ("MusicBrainz Album Id"), and a Vorbis comment keeps the name it was written with ("CATALOGNUMBER"). Each field below
 * lists the keys it can arrive under; keys are compared without case, and the first key that is found wins.
 */
object FileTagReader {
    private val TEXT = listOf(
        TagField.Artist to listOf("artist"),
        TagField.AlbumArtist to listOf("album_artist"),
        TagField.Album to listOf("album"),
        TagField.Genre to listOf("genre"),
        TagField.DiscSubtitle to listOf("TSST", "DISCSUBTITLE"),
        TagField.Conductor to listOf("CONDUCTOR"),
        TagField.Comment to listOf("comment"),
        TagField.Grouping to listOf("grouping", "GRP1"),
        TagField.Copyright to listOf("copyright"),
        TagField.Publisher to listOf("publisher", "LABEL", "ORGANIZATION"),
        TagField.Isrc to listOf("TSRC", "ISRC"),
        TagField.MusicalKey to listOf("TKEY", "KEY"),
        TagField.ReleaseCountry to listOf("RELEASECOUNTRY", "MusicBrainz Album Release Country"),
        TagField.TitleSort to listOf("title-sort", "TITLESORT", "sort_name"),
        TagField.ArtistSort to listOf("artist-sort", "ARTISTSORT", "sort_artist"),
        TagField.AlbumArtistSort to listOf("TSO2", "ALBUMARTISTSORT", "sort_album_artist"),
        TagField.ComposerSort to listOf("TSOC", "COMPOSERSORT", "sort_composer"),
        TagField.Work to listOf("WORK"),
        TagField.MovementName to listOf("MVNM", "Movement Name"),
        TagField.Lyricist to listOf("TEXT", "LYRICIST"),
        TagField.Arranger to listOf("ARRANGER"),
        TagField.Barcode to listOf("BARCODE"),
        TagField.CatalogNumber to listOf("CATALOGNUMBER"),
        TagField.Media to listOf("TMED", "MEDIA"),
        TagField.ReleaseType to listOf("RELEASETYPE", "MusicBrainz Album Type"),
    )

    /** The MusicBrainz ids. FFmpeg joins a Vorbis comment that is given twice with ";", and the web takes the first
     * value, so only the part before a ";" is kept. An id never holds one. */
    private val IDS = listOf(
        TagField.MusicBrainzRecordingId to listOf("MUSICBRAINZ_TRACKID", "MusicBrainz Track Id"),
        TagField.MusicBrainzReleaseId to listOf("MUSICBRAINZ_ALBUMID", "MusicBrainz Album Id"),
        TagField.MusicBrainzReleaseGroupId to listOf("MUSICBRAINZ_RELEASEGROUPID", "MusicBrainz Release Group Id"),
        TagField.MusicBrainzArtistId to listOf("MUSICBRAINZ_ARTISTID", "MusicBrainz Artist Id"),
        TagField.MusicBrainzReleaseArtistId to listOf("MUSICBRAINZ_ALBUMARTISTID", "MusicBrainz Album Artist Id"),
    )

    fun tags(file: FileTags): TrackTags {
        val tags = LinkedHashMap<TagField, TagValue>()
        fun put(field: TagField, text: String?) { if (text != null) tags[field] = TagValue.Text(text) }
        fun find(vararg keys: String): String? = keys.firstNotNullOfOrNull { key -> file.first(key)?.takeIf { it.isNotEmpty() } }

        val (title, marked) = ExplicitMark.split(file.first("title"))
        put(TagField.Title, title)
        if (marked) tags[TagField.Advisory] = TagValue.Whole(ExplicitMark.ADVISORY_EXPLICIT)

        for ((field, keys) in TEXT) put(field, find(*keys.toTypedArray()))
        // FFmpeg names the ID3 frame TPE3 "performer", in lower case, and music-metadata reads that frame as the
        // conductor. A Vorbis comment keeps the case it was written in, and its PERFORMER names a performer, so this
        // key is compared with its case.
        if (TagField.Conductor !in tags) {
            put(TagField.Conductor, file.entries.firstOrNull { it.first == "performer" && it.second.isNotEmpty() }?.second)
        }
        for ((field, keys) in IDS) put(field, find(*keys.toTypedArray())?.substringBefore(';'))

        val composers = file.entries.filter { it.first.equals("composer", ignoreCase = true) && it.second.isNotEmpty() }
        if (composers.isNotEmpty()) put(TagField.Composers, composers.joinToString("; ") { it.second })

        // An ID3 lyrics frame is named "lyrics-" and its language ("lyrics-eng").
        put(
            TagField.Lyrics,
            file.entries.firstOrNull { (name, _) ->
                val key = name.lowercase()
                key == "lyrics" || key == "unsyncedlyrics" || key.startsWith("lyrics-")
            }?.second,
        )

        // "3/12" is a number and a count. A separate total takes the place of the count after the "/".
        fun numbers(number: TagField, count: TagField, said: String?, total: String?) {
            val (first, second) = pair(said)
            tags[number] = TagValue.Whole(first)
            tags[count] = TagValue.Whole(total?.let(JsText::parseInt) ?: second)
        }
        numbers(TagField.TrackNumber, TagField.TrackCount, file.first("track"), find("TRACKTOTAL", "TOTALTRACKS"))
        numbers(TagField.DiscNumber, TagField.DiscCount, file.first("disc"), find("DISCTOTAL", "TOTALDISCS"))
        numbers(TagField.MovementNumber, TagField.MovementCount, find("MVIN", "Movement"), find("Movement Total"))

        // The year is the first four characters of the date, as music-metadata reads it.
        val year = file.first("date")?.let { JsText.parseInt(it.take(4)) } ?: file.first("year")?.let(JsText::parseInt)
        tags[TagField.Year] = TagValue.Whole(year ?: 0)
        tags[TagField.OriginalYear] = TagValue.Whole(find("TORY", "ORIGINALYEAR")?.let(JsText::parseInt) ?: 0)
        // music-metadata reads the tempo as a whole number.
        tags[TagField.Bpm] = TagValue.Real((find("TBPM", "BPM")?.let(JsText::parseInt) ?: 0).toDouble())

        put(
            TagField.RpmId,
            file.entries.firstOrNull { (name, value) ->
                val key = name.uppercase()
                (key == "RPM_ID" || key.endsWith(":RPM_ID")) && value.isNotEmpty()
            }?.second,
        )

        // The stream facts are FFmpeg's. The codec name is FFmpeg's long name, which is not the name music-metadata
        // gives.
        tags[TagField.DurationSeconds] = TagValue.Real(file.duration)
        tags[TagField.Channels] = TagValue.Whole(file.channels)
        tags[TagField.SampleRate] = TagValue.Whole(file.sampleRate)
        tags[TagField.BitsPerSample] = TagValue.Whole(file.bitsPerSample)
        tags[TagField.BitrateKbps] = TagValue.Whole(Math.round(file.bitRate / 1000.0).toInt())
        if (file.codec.isNotEmpty()) put(TagField.CodecDescription, file.codec)
        return TrackTags(tags)
    }

    /** A number and a count, "3/12", each read as JavaScript's parseInt reads it; 0 when there is none. */
    private fun pair(value: String?): Pair<Int, Int> {
        value ?: return 0 to 0
        val parts = value.split("/", limit = 2)
        return (JsText.parseInt(parts[0]) ?: 0) to (parts.getOrNull(1)?.let(JsText::parseInt) ?: 0)
    }
}
