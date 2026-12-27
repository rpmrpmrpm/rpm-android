package com.rpm.player.core.upload

/** JavaScript's white space, trim and parseInt, so names and numbers come out as the web and the desktop make them. */
internal object JsText {
    /** The characters JavaScript's `\s` matches: the space separators, tab, the line breaks, and U+FEFF. */
    fun isSpace(point: Int): Boolean = when (point) {
        in 0x09..0x0D, 0x2028, 0x2029, 0xFEFF -> true
        else -> Character.getType(point) == Character.SPACE_SEPARATOR.toInt()
    }

    // Every space of [isSpace] is one UTF-16 unit, so these can go by units.
    fun trim(text: String): String = trimEnd(text.dropWhile { isSpace(it.code) })

    fun trimEnd(text: String): String = text.dropLastWhile { isSpace(it.code) }

    /** parseInt in base 10: white space, then a sign, then the leading digits. Null when there are no digits, or
     * more than an Int holds. */
    fun parseInt(text: String): Int? {
        var rest = text.dropWhile { isSpace(it.code) }
        val negative = rest.startsWith("-")
        if (negative || rest.startsWith("+")) rest = rest.drop(1)
        val value = rest.takeWhile { it in '0'..'9' }.toIntOrNull() ?: return null
        return if (negative) -value else value
    }
}
