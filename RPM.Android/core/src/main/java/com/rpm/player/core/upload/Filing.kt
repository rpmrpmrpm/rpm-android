package com.rpm.player.core.upload

/**
 * Where a track is filed: the relative path it is stored under. A later restore to a desktop puts the file under the
 * same name, so the rules are the desktop's NamingTemplate and PathSanitizer, as the web has them.
 */
internal object Filing {
    private const val PATTERN = "{albumartist}/{album}/{track:00} - {title}"
    private const val UNKNOWN_ARTIST = "Unknown Artist"

    /** The longest segment, in UTF-16 units, as the desktop and the web count it. */
    private const val MAX_SEGMENT = 120

    private val RESERVED = setOf("CON", "PRN", "AUX", "NUL") + (1..9).flatMap { listOf("COM$it", "LPT$it") }
    private const val DROPPED = "<>:\"|?*"

    /** One folder or file name with what no file system allows taken out, or [fallback] when nothing is left. */
    fun sanitizeSegment(segment: String?, fallback: String = "Unknown"): String {
        if (segment == null || JsText.trim(segment).isEmpty()) return fallback

        val out = StringBuilder()
        for (raw in segment) {
            val c = when {
                raw == '/' || raw == '\\' || JsText.isSpace(raw.code) -> ' '
                Character.getType(raw) == Character.CONTROL.toInt() || raw in DROPPED -> continue
                else -> raw
            }
            if (c != ' ' || out.lastOrNull() != ' ') out.append(c)
        }

        var name = JsText.trim(out.toString()).dropLastWhile { it == '.' }
        if (name.isEmpty()) return fallback
        if (name.length > MAX_SEGMENT) {
            // The cut never leaves half a surrogate pair: the whole character goes.
            val at = if (name[MAX_SEGMENT - 1].isHighSurrogate()) MAX_SEGMENT - 1 else MAX_SEGMENT
            name = name.take(at).dropLastWhile { it == ' ' || it == '.' }
        }
        return if (name.uppercase() in RESERVED) name + "_" else name
    }

    /** The title a track is listed under in the store: its title tag, or its file name when it has none. Without it
     * the apps draw a row with no name. Null when the file has no name either. */
    fun listedTitle(tags: TrackTags, fileName: String): String? {
        val title = tags.text(TagField.Title)
        if (title != null && JsText.trim(title).isNotEmpty()) return title
        return JsText.trim(withoutExtension(fileName)).ifEmpty { null }
    }

    /** The path a track is stored under, with [extension] (".m4a") at its end. */
    fun relativePath(tags: TrackTags, fileName: String, extension: String): String {
        val artist = given(tags.text(TagField.Artist)) ?: UNKNOWN_ARTIST
        val albumArtist = given(tags.text(TagField.AlbumArtist)) ?: artist
        val album = tags.text(TagField.Album).orEmpty()
        val title = given(tags.text(TagField.Title)) ?: withoutExtension(fileName)

        val segments = PATTERN.split("/")
        // A track with no album belongs one level up, and not in an "Unknown" folder.
        val rendered = segments.filterIndexed { index, segment -> index == segments.lastIndex || album.isNotEmpty() || "{album}" !in segment }
            .map { segment ->
                val named = segment.replace("{albumartist}", albumArtist).replace("{album}", album).replace("{title}", title)
                sanitizeSegment(trackToken(named, tags.whole(TagField.TrackNumber)))
            }
        return rendered.joinToString("/") + extension
    }

    /** Puts the number in place of `{track:00}`, padded to two digits. With no number the token goes, and so does the
     * separator it leaves at the start ("  - Title"). */
    private fun trackToken(input: String, number: Int): String {
        if (TRACK !in input) return input
        if (number > 0) return input.replace(TRACK, number.toString().padStart(2, '0'))
        return input.replace(TRACK, "").dropWhile { JsText.isSpace(it.code) || it in "-_." }
    }

    private const val TRACK = "{track:00}"

    /** JavaScript's `a || b` for text: an empty string counts as not given. */
    private fun given(text: String?): String? = text?.ifEmpty { null }

    private fun withoutExtension(fileName: String): String = fileName.substringBeforeLast('.')
}
