package com.rpm.player.core.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The admin hides directory entries. A station in the list is several entries folded into one, so hiding
 * some of its entries has to leave the others playing, and the hidden ones must never be played
 * (`RadioWithoutHiddenTests` in RPM.Core.Tests has the same cases for the desktop).
 */
class RadioWithoutHiddenTest {

    private fun station(name: String, codec: String, bitrate: Int, stream: String? = null, country: String = "NL") =
        RadioStation(
            uuid = "$name-$codec-$bitrate",
            name = name,
            streamUrl = stream ?: "http://example.test/$name/$codec/$bitrate",
            codec = codec,
            bitrateKbps = bitrate,
            countryCode = country,
            reachable = true,
        )

    private fun hidden(vararg uuids: String): (String) -> Boolean = { id -> uuids.any { it.equals(id, ignoreCase = true) } }

    @Test
    fun `a folded station remembers every entry it was made from`() {
        val one = RadioResults.onePerStation(
            listOf(station("NPO Radio 1", "AAC", 32), station("NPO Radio 1", "MP3", 192), station("NPO Radio 1", "AAC", 64)),
        ).single()

        assertEquals(listOf("NPO Radio 1-AAC-32", "NPO Radio 1-MP3-192", "NPO Radio 1-AAC-64"), one.mergedFrom.map { it.uuid })
        assertTrue(one.mergedFrom.all { it.mergedFrom.isEmpty() })
    }

    @Test
    fun `hiding the weaker streams keeps the station on its best one`() {
        val folded = RadioResults.onePerStation(listOf(station("NPO Radio 1", "MP3", 192), station("NPO Radio 1", "AAC", 32)))

        val one = RadioResults.withoutHidden(folded, hidden("NPO Radio 1-AAC-32")).single()

        assertEquals(192, one.bitrateKbps)
        assertFalse("NPO Radio 1-AAC-32" in one.alsoFiledAs)
    }

    /** The fold picks the highest bitrate. When that stream is hidden (for example, because its audio is
     * bad), the station plays the best of the streams that are left, not the hidden one. */
    @Test
    fun `a hidden best stream is never played`() {
        val folded = RadioResults.onePerStation(
            listOf(station("NPO Radio 1", "MP3", 320), station("NPO Radio 1", "MP3", 192), station("NPO Radio 1", "AAC", 32)),
        )
        assertEquals(320, folded.single().bitrateKbps)

        val one = RadioResults.withoutHidden(folded, hidden("NPO Radio 1-MP3-320")).single()

        assertEquals(192, one.bitrateKbps)
        assertEquals(listOf("NPO Radio 1-MP3-192", "NPO Radio 1-AAC-32"), one.mergedFrom.map { it.uuid })
    }

    @Test
    fun `a station with every entry hidden leaves the list`() {
        val folded = RadioResults.onePerStation(
            listOf(station("NPO Radio 1", "MP3", 192), station("NPO Radio 1", "AAC", 32), station("Qmusic", "MP3", 128)),
        )

        val shown = RadioResults.withoutHidden(folded, hidden("NPO Radio 1-MP3-192", "NPO Radio 1-AAC-32"))

        assertEquals(listOf("Qmusic"), shown.map { it.name })
    }

    /** A favourite is one stream somebody chose and was never folded. It goes only when it is hidden under
     * every uuid it carries, and it is never swapped for another stream. */
    @Test
    fun `an entry that was not folded goes only when all its uuids are hidden`() {
        val favourite = station("NPO Radio 1", "AAC", 32).copy(alsoFiledAs = listOf("other"))

        assertSame(favourite, RadioResults.withoutHidden(listOf(favourite), hidden(favourite.uuid)).single())
        assertTrue(RadioResults.withoutHidden(listOf(favourite), hidden(favourite.uuid, "other")).isEmpty())
    }

    @Test
    fun `nothing hidden returns the same list`() {
        val folded = RadioResults.onePerStation(listOf(station("NPO Radio 1", "MP3", 192), station("NPO Radio 1", "AAC", 32)))

        assertSame(folded, RadioResults.withoutHidden(folded, hidden()))
    }

    /** "NPO 2" and "NPO Radio 2" share one address and fold into one station. When the entry the fold kept
     * is hidden, the entry that is left is the station, in the same place in the list. */
    @Test
    fun `entries left that no longer belong together take the station's place`() {
        val folded = RadioResults.onePerStation(
            listOf(
                station("Qmusic", "MP3", 128),
                station("NPO Radio 2", "MP3", 192, stream = "http://icecast.test/radio2"),
                station("NPO 2", "MP3", 192, stream = "http://icecast.test/radio2"),
                station("Sky Radio", "MP3", 128),
            ),
        )
        assertEquals(listOf("Qmusic", "NPO Radio 2", "Sky Radio"), folded.map { it.name })

        // The kept entry is hidden, so the station is now only "NPO 2", which still plays.
        val shown = RadioResults.withoutHidden(folded, hidden("NPO Radio 2-MP3-192"))

        assertEquals(listOf("Qmusic", "NPO 2", "Sky Radio"), shown.map { it.name })
    }

    /** The rules apply the same: the rpm API's hidden list holds lower-case uuids, and the station plays
     * the stream that is left. */
    @Test
    fun `the rules drop a hidden stream and keep the station`() {
        val folded = RadioResults.onePerStation(listOf(station("NPO Radio 1", "MP3", 320), station("NPO Radio 1", "MP3", 192)))
        val rules = StationRules(setOf("npo radio 1-mp3-320"), "", emptyMap(), StationCards.NONE)

        assertEquals(192, rules.shown(folded).single().bitrateKbps)
    }
}
