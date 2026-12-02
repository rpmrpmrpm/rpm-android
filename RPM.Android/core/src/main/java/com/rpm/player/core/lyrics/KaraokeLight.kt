package com.rpm.player.core.lyrics

/**
 * How lit each letter of the sung line is, for karaoke. It is the desktop Pegasus sweep (`TickWords` and the
 * constants above it in RPM.Desktop/Presentation/Pegasus/PegasusChrome.xaml.cs), so a line lights the same on the
 * TV as on the PC.
 *
 * The light moves THROUGH a word, letter by letter, rather than switching the word on: a word lit as one thing
 * pops, a word lit a letter at a time reads as a wipe passing over it. A word's moment is shared evenly between
 * its letters, but never slower than [SLOWEST_GLYPH] a letter, because a measured word can carry a gap where the
 * aligner lost the thread, and a sweep crawling through it reads as the sheet stalling. Each letter arrives over
 * [GLYPH_SOFTNESS] or its own share, whichever is longer, so three or four letters are always part-way lit and the
 * eye sees one soft edge, not a row of lights. The arrival FINISHES on the letter's moment, so the letter is at
 * full strength as it is sung, not after. A held word (longer than its letters take to sing) is swept slowly over
 * the whole time it is held, so the light keeps moving through a carried note rather than stopping on it; at most
 * [HELD_GLYPH] a letter, so a gap in the timing does not crawl. (Pegasus lit a held last word whole; on the TV that
 * read as the sweep hanging on the word.)
 *
 * The light keeps to reading order across the whole line ([light]). A letter's arrival starts before its moment, by
 * as much as its own step, and the step of a held word or a line's last word is long: up to [LAST_GLYPH]. Taken word
 * by word, the first letter of a held last word began to light more than a second before its moment, while the words
 * before it were still unlit, so the end of the line lit up ahead of the sweep. So no letter starts to arrive before
 * the letter before it has started, and none finishes before the letter before it has finished. A letter held back
 * this way arrives over a shorter time and still finishes on its own moment, so the light never falls behind the
 * voice: it only stops the next word from starting early. The edge stays soft, as several letters are still part-way
 * lit at once, and no letter is ever brighter than one before it.
 *
 * Letters are counted in reading order over the spans, the gaps between words excluded ([letters]).
 */
object KaraokeLight {
    /** How strong a letter is before the light reaches it, on the sung line. Fainter than another line, so the
     * eye can see where the voice has got to, but readable, so a reader running ahead can see where it goes. */
    const val REST = 0.42f

    /** The shortest time the light takes to arrive at one letter, in seconds: the softness of the edge. */
    const val GLYPH_SOFTNESS = 0.20

    /** The slowest the light may cross a letter, in seconds: the same seven a second [LyricTiming] caps a line at. */
    const val SLOWEST_GLYPH = 1.0 / 7.0

    /** The slowest the light may cross a letter of a held word, in seconds. */
    const val HELD_GLYPH = 0.6

    /** The shortest a word is swept over, in seconds. A measured word can be a sliver at the end of a pause (an
     * aligner that placed a held "on" in its last 40 ms); swept over that it would sit grey through the pause and then
     * snap on. Such a word borrows time from the pause before it, so it eases in and still ends on its own moment. */
    const val SHORTEST_WORD = 0.5

    /** The slowest the light may cross a letter of a line's last word, in seconds. A line's last word is where a note
     * is held, and a measurement often catches only its tail; it is swept from where the word before it ended, through
     * the whole hold, at up to this much a letter. */
    const val LAST_GLYPH = 1.5

    /** How long a sung line takes to fade back to [REST] once its last word has been sung, in seconds. It fades slowly
     * and on an even curve, so the line lets go as the voice does, and is already at the strength the lines round it
     * have when the next line takes over, instead of dropping there in one frame. */
    const val LINE_FADE = 1.5

    /** How many letters the spans hold, which is the size [light] fills. */
    fun letters(spans: List<WordSpan>): Int = spans.sumOf { it.length }

    /** How far the light has arrived at letter [c] of [word] at [now], from 0 (not yet) to 1 (lit). [last] is
     * whether the word ends the line, the only place a word is taken as a held note. This is the word on its own; the
     * line keeps its letters in reading order on top of it ([light]). */
    fun through(word: WordSpan, c: Int, last: Boolean, now: Double, earliest: Double = word.from): Float {
        val from = sweptFrom(word, last, earliest)
        val step = stepOf(word, last, from)
        val opens = from + step * c
        val arriving = maxOf(GLYPH_SOFTNESS, step)
        return ((now - (opens - arriving)) / arriving).coerceIn(0.0, 1.0).toFloat()
    }

    /** Where [word] starts to be swept. A word too short to sweep starts earlier, into the pause before it, but never
     * before [earliest] (where the word before it ended). */
    private fun sweptFrom(word: WordSpan, last: Boolean, earliest: Double): Double {
        val of = word.length
        val shortest = maxOf(SHORTEST_WORD, of * SLOWEST_GLYPH)
        return when {
            // The last word reaches back through the pause before it, as far as its letters may be held.
            last -> maxOf(earliest, minOf(word.from, word.to - of * LAST_GLYPH))
            word.to - word.from >= shortest -> word.from
            else -> maxOf(earliest, minOf(word.from, word.to - shortest))
        }
    }

    /** How long the light takes from one letter of [word] to the next, swept from [from]. */
    private fun stepOf(word: WordSpan, last: Boolean, from: Double): Double {
        val share = (word.to - from) / maxOf(1, word.length)
        // A word sung in its letters' time keeps Pegasus's cap; a held one is swept over its hold.
        return if (share > SLOWEST_GLYPH) minOf(share, if (last) LAST_GLYPH else HELD_GLYPH) else share
    }

    /** How strong the line reads as a whole at [now]: the mean of its letters' strengths. A line handing over to the
     * next starts its fade from here, so it carries on at the strength it was showing instead of jumping back up. */
    fun overall(spans: List<WordSpan>, now: Double, fades: Boolean = true): Float {
        val into = FloatArray(letters(spans))
        if (into.isEmpty()) return 1f
        light(spans, now, into, fades)
        return into.average().toFloat()
    }

    /** The strength of every letter at [now], from [REST] to 1, written into [into] in reading order. It fills an
     * array the caller keeps, so a frame allocates nothing. With [fades], the line goes back to rest after its last
     * word ([LINE_FADE]); without, it stays lit, for a line that is still the one being sung. */
    fun light(spans: List<WordSpan>, now: Double, into: FloatArray, fades: Boolean = true) {
        // After the last word: the whole line on its way back to rest.
        val after = if (spans.isEmpty() || !fades) 0.0 else now - spans.last().to
        val fade = if (after <= 0) 1f else {
            val t = (after / LINE_FADE).coerceIn(0.0, 1.0)
            (1 - t * t * (3 - 2 * t)).toFloat()
        }
        // When the letter before started and finished arriving: no letter starts or finishes before it does.
        var started = Double.NEGATIVE_INFINITY
        var finished = Double.NEGATIVE_INFINITY
        var k = 0
        for (w in spans.indices) {
            val word = spans[w]
            val last = w == spans.lastIndex
            // The first word may not reach back before the line's own first moment.
            val earliest = if (w == 0) word.from else spans[w - 1].to
            val from = sweptFrom(word, last, earliest)
            val step = stepOf(word, last, from)
            val arriving = maxOf(GLYPH_SOFTNESS, step)
            for (c in 0 until word.length) {
                if (k >= into.size) return
                val opens = from + step * c
                // A letter starts strictly before it finishes, and so does the one before it, so [finished] is
                // always after [started].
                started = maxOf(opens - arriving, started)
                finished = maxOf(opens, finished)
                val lit = ((now - started) / (finished - started)).coerceIn(0.0, 1.0).toFloat()
                into[k++] = REST + (1 - REST) * lit * fade
            }
        }
    }
}
