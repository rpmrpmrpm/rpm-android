package com.rpm.player.core.upload

/**
 * A field of a track's tags. [wire] is the field's name in the sidecar, which a desktop reads to rebuild the file
 * (TagSidecar), so the names are the desktop's and the web's, and must not change.
 */
enum class TagField(val wire: String) {
    Title("Title"),
    Artist("Artist"),
    AlbumArtist("AlbumArtist"),
    Album("Album"),
    Genre("Genre"),
    TrackNumber("TrackNumber"),
    TrackCount("TrackCount"),
    DiscNumber("DiscNumber"),
    DiscCount("DiscCount"),
    DiscSubtitle("DiscSubtitle"),
    Year("Year"),
    Composers("Composers"),
    Conductor("Conductor"),
    Comment("Comment"),
    Lyrics("Lyrics"),
    Grouping("Grouping"),
    Bpm("Bpm"),
    Copyright("Copyright"),
    Publisher("Publisher"),
    Isrc("Isrc"),
    MusicalKey("MusicalKey"),
    ReleaseCountry("ReleaseCountry"),
    TitleSort("TitleSort"),
    ArtistSort("ArtistSort"),
    AlbumArtistSort("AlbumArtistSort"),
    ComposerSort("ComposerSort"),
    Work("Work"),
    MovementName("MovementName"),
    MovementNumber("MovementNumber"),
    MovementCount("MovementCount"),
    Lyricist("Lyricist"),
    Arranger("Arranger"),
    Barcode("Barcode"),
    CatalogNumber("CatalogNumber"),
    Media("Media"),
    ReleaseType("ReleaseType"),
    OriginalYear("OriginalYear"),
    MusicBrainzRecordingId("MusicBrainzRecordingId"),
    MusicBrainzReleaseId("MusicBrainzReleaseId"),
    MusicBrainzReleaseGroupId("MusicBrainzReleaseGroupId"),
    MusicBrainzArtistId("MusicBrainzArtistId"),
    MusicBrainzReleaseArtistId("MusicBrainzReleaseArtistId"),
    DurationSeconds("DurationSeconds"),
    Channels("Channels"),
    SampleRate("SampleRate"),
    BitsPerSample("BitsPerSample"),
    BitrateKbps("BitrateKbps"),
    CodecDescription("CodecDescription"),
    RpmId("RpmId"),

    /** 1 explicit, 2 clean, 0 or absent not known. */
    Advisory("Advisory"),
}

sealed interface TagValue {
    data class Text(val text: String) : TagValue
    data class Whole(val whole: Int) : TagValue
    data class Real(val real: Double) : TagValue

    /**
     * Whether the sidecar leaves the field out: the empty string and zero mean "not known", as on the web and the
     * desktop. A real number that is not finite is not known either, and JSON cannot hold it.
     */
    val isEmpty: Boolean
        get() = when (this) {
            is Text -> text.isEmpty()
            is Whole -> whole == 0
            is Real -> real == 0.0 || !real.isFinite()
        }
}

/** The tags of one track, by the sidecar's field names. A field that is not set is not known. */
data class TrackTags(val values: Map<TagField, TagValue> = emptyMap()) {

    constructor(vararg fields: Pair<TagField, TagValue>) : this(mapOf(*fields))

    /** These tags with the fields changed. A null takes the field away. */
    fun with(vararg fields: Pair<TagField, TagValue?>): TrackTags {
        val next = LinkedHashMap(values)
        for ((field, value) in fields) if (value == null) next.remove(field) else next[field] = value
        return TrackTags(next)
    }

    /** The text of a field, or null when it is not set. The empty string is given as it is. */
    fun text(field: TagField): String? = when (val value = values[field]) {
        is TagValue.Text -> value.text
        is TagValue.Whole -> value.whole.toString()
        is TagValue.Real -> value.real.toString()
        null -> null
    }

    /** A whole number, or 0 when the field is not set. */
    fun whole(field: TagField): Int = when (val value = values[field]) {
        is TagValue.Whole -> value.whole
        is TagValue.Real -> if (value.real.isFinite()) value.real.toInt() else 0
        is TagValue.Text, null -> 0
    }

    /** A real number, or 0 when the field is not set or not finite. A whole number reads as a real one. */
    fun real(field: TagField): Double = when (val value = values[field]) {
        is TagValue.Real -> if (value.real.isFinite()) value.real else 0.0
        is TagValue.Whole -> value.whole.toDouble()
        is TagValue.Text, null -> 0.0
    }
}

/** The text trimmed, or null when nothing is left. */
internal fun filled(text: String?): String? = text?.trim()?.takeIf { it.isNotEmpty() }
