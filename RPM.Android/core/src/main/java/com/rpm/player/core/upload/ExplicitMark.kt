package com.rpm.player.core.upload

/**
 * The explicit mark that some download tools add to the end of a song title: a space and a boxed E.
 *
 * rpm draws its own explicit badge from the advisory flag, so a title that keeps the mark shows two marks. The mark is
 * taken off the title and sent as the advisory flag instead, as the web and the desktop (ExplicitTitleMark) do. Only a
 * mark at the end of the title, after a space, is taken off: a mark anywhere else may be part of the name.
 */
object ExplicitMark {
    /** U+1F174, NEGATIVE SQUARED LATIN CAPITAL LETTER E: the character the tools write. */
    private const val MARK = "\uD83C\uDD74"

    /** The advisory number for explicit, as the sidecar and the catalogue store it. */
    const val ADVISORY_EXPLICIT = 1

    /** The title without the mark at its end, and whether it had one. A title without the mark comes back exactly as
     * it was given. */
    fun split(title: String?): Pair<String?, Boolean> {
        val end = JsText.trimEnd(title ?: return null to false)
        if (!end.endsWith(MARK)) return title to false
        val before = end.dropLast(MARK.length)
        if (before.isEmpty() || !JsText.isSpace(before.last().code)) return title to false
        return JsText.trimEnd(before) to true
    }
}
