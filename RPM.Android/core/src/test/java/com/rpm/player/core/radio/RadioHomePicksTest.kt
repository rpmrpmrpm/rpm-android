package com.rpm.player.core.radio

import org.junit.Assert.assertEquals
import org.junit.Test

class RadioHomePicksTest {

    private fun station(uuid: String, tags: List<String> = emptyList(), folded: List<String> = emptyList(), country: String? = null) =
        RadioStation(
            uuid = uuid,
            name = uuid.uppercase(),
            streamUrl = "https://$uuid.example/stream",
            countryCode = country,
            tags = tags,
            alsoFiledAs = folded,
        )

    @Test
    fun `the banner takes two heard, two of the staff's and the rest from the others, one of each in turn`() {
        val heard = listOf(station("h1"), station("h2"), station("h3"))
        val staff = listOf(station("s1"), station("s2"), station("s3"))
        val others = listOf(station("f1"), station("f2"), station("f3"))
        val banner = RadioHomePicks.banner(heard, staff, others)
        assertEquals(listOf("h1", "s1", "f1", "h2", "s2", "f2"), banner.map { it.station.uuid })
        assertEquals(listOf(StationWhy.Heard, StationWhy.Staff, StationWhy.ForYou), banner.take(3).map { it.why })
    }

    @Test
    fun `the banner says the others are local when they are`() {
        val banner = RadioHomePicks.banner(emptyList(), emptyList(), listOf(station("l1")), StationWhy.Local)
        assertEquals(listOf(StationPick(station("l1"), StationWhy.Local)), banner)
    }

    @Test
    fun `the banner fills from the heard and the staff's stations when the others run short`() {
        val heard = listOf(station("h1"), station("h2"), station("h3"), station("h4"))
        val staff = listOf(station("s1"), station("s2"), station("s3"))
        val banner = RadioHomePicks.banner(heard, staff, listOf(station("f1")))
        assertEquals(listOf("h1", "s1", "f1", "h2", "s2", "h3"), banner.map { it.station.uuid })
    }

    @Test
    fun `the banner takes the best dressed stations of each list first, and puts them first`() {
        val heard = listOf(station("h1"), station("h2"), station("h3"), station("h4"))
        val staff = listOf(station("s1"), station("s2"), station("s3"))
        val others = listOf(station("f1"), station("f2"), station("f3"))
        // 2: a card picture and a description; 1: a card picture alone.
        val dressed = mapOf("h4" to 1, "h3" to 2, "s3" to 1, "f3" to 1)
        val banner = RadioHomePicks.banner(heard, staff, others) { dressed[it.uuid] ?: 0 }
        assertEquals(listOf("h3", "s3", "f3", "h4", "s1", "f1"), banner.map { it.station.uuid })
        assertEquals(listOf(StationWhy.Heard, StationWhy.Staff, StationWhy.ForYou), banner.take(3).map { it.why })
    }

    @Test
    fun `the banner lists a station once`() {
        val banner = RadioHomePicks.banner(listOf(station("a")), listOf(station("A"), station("b")), listOf(station("b"), station("c")))
        assertEquals(listOf("a", "b", "c"), banner.map { it.station.uuid })
    }

    @Test
    fun `the staff's stations take one from each group in turn, starting further on each day`() {
        val pinguin = listOf(station("p1"), station("p2"), station("p3"))
        val other = listOf(station("o1"), station("o2"))
        assertEquals(listOf("p1", "o1", "p2", "o2", "p3"), RadioHomePicks.staff(listOf(pinguin, other), day = 0).map { it.uuid })
        assertEquals(listOf("p2", "o2", "p3", "o1", "p1"), RadioHomePicks.staff(listOf(pinguin, other), day = 1).map { it.uuid })
        assertEquals(listOf("p1", "o2", "p2", "o1", "p3"), RadioHomePicks.staff(listOf(pinguin, other), day = 3).map { it.uuid })
    }

    @Test
    fun `the suggested groups take turns on the radio home, one launch each`() {
        val groups = listOf("pinguin", "other", "third")
        assertEquals(listOf("pinguin", "other", "third", "pinguin"), (1..4).map { RadioHomePicks.staffGroup(groups, it) })
        assertEquals("pinguin", RadioHomePicks.staffGroup(listOf("pinguin"), 7))
        assertEquals(null, RadioHomePicks.staffGroup(emptyList<String>(), 1))
    }

    @Test
    fun `a folded entry counts as the station it is folded into`() {
        val quick = RadioHomePicks.quick(
            pinned = listOf(station("main", folded = listOf("other"))),
            saved = listOf(station("other"), station("saved")),
            suggested = emptyList(),
        )
        assertEquals(listOf("main", "saved"), quick.map { it.station.uuid })
    }

    @Test
    fun `the quick selection puts pinned, then three saved, then suggested, at most sixteen`() {
        val pinned = listOf(station("p1"), station("p2"))
        val saved = listOf(station("p1"), station("s1"), station("s2"), station("s3"), station("s4"))
        val suggested = (1..20).map { station("f$it") }
        val quick = RadioHomePicks.quick(pinned, saved, suggested)
        assertEquals(16, quick.size)
        assertEquals(listOf("p1", "p2", "s1", "s2", "s3", "f1"), quick.take(6).map { it.station.uuid })
        assertEquals(
            listOf(StationWhy.Pinned, StationWhy.Pinned, StationWhy.Saved, StationWhy.Saved, StationWhy.Saved, StationWhy.ForYou),
            quick.take(6).map { it.why },
        )
    }

    @Test
    fun `the saved row puts the station saved or heard most recently first`() {
        // Saved in this order: a, b, c, d. a was heard last of all; d was never heard.
        val saved = listOf(station("a"), station("b"), station("c"), station("d"))
        val savedAt = mapOf("a" to 1_000L, "b" to 2_000L, "c" to 3_000L, "d" to 4_000L)
        val heard = listOf(ListenRow(station("a"), 60.0, 1, lastHeardAt = 9), ListenRow(station("b"), 600.0, 3, lastHeardAt = 1))
        assertEquals(listOf("a", "d", "c", "b"), RadioHomePicks.savedRow(saved, savedAt, heard).map { it.uuid })
    }

    @Test
    fun `the saved row keeps the newest saved first when nothing tells them apart`() {
        val saved = listOf(station("a"), station("b"), station("c"))
        assertEquals(listOf("c", "b", "a"), RadioHomePicks.savedRow(saved, emptyMap(), emptyList()).map { it.uuid })
    }

    @Test
    fun `most heard puts the saved stations heard most first, then the newest saved`() {
        val saved = listOf(station("a"), station("b"), station("c"), station("d"))
        val heard = listOf(ListenRow(station("x"), 900.0, 1, 1), ListenRow(station("c"), 600.0, 1, 1), ListenRow(station("a"), 60.0, 1, 1))
        assertEquals(listOf("c", "a", "d", "b"), RadioHomePicks.mostHeard(saved, heard).map { it.uuid })
    }

    @Test
    fun `taste counts genres, and the first stations break a tie`() {
        val stations = listOf(
            station("a", listOf("jazz")),
            station("b", listOf("rock")),
            station("c", listOf("rock", "classic rock")),
            station("d", listOf("jazz")),
            station("e", listOf("pop")),
        )
        assertEquals(listOf("Jazz", "Rock"), RadioHomePicks.taste(stations))
    }

    @Test
    fun `suggestions take one from each genre in turn and skip known stations`() {
        val jazz = listOf(station("known"), station("j1"), station("j2"))
        val rock = listOf(station("r1"), station("r2"), station("j1"))
        val suggested = RadioHomePicks.suggested(listOf(jazz, rock), emptyList(), "NL", known = listOf(station("known")), most = 4)
        assertEquals(listOf("r1", "j1", "r2", "j2"), suggested.map { it.uuid })
    }

    @Test
    fun `suggestions put one from abroad after every two from home, from a new country first`() {
        val home = listOf((1..6).map { station("nl$it", country = "NL") })
        val abroad = listOf(
            listOf(
                station("w-nl", country = "NL"),
                station("de1", country = "DE"),
                station("de2", country = "DE"),
                station("fr1", country = "FR"),
            ),
        )
        val suggested = RadioHomePicks.suggested(home, abroad, "nl", known = emptyList(), most = 9)
        assertEquals(listOf("nl1", "nl2", "de1", "nl3", "nl4", "fr1", "nl5", "nl6", "de2"), suggested.map { it.uuid })
    }

    @Test
    fun `suggestions fill from abroad when home runs out`() {
        val suggested = RadioHomePicks.suggested(
            listOf(listOf(station("nl1", country = "NL"))),
            listOf(listOf(station("de1", country = "DE"), station("de2", country = "DE"), station("be1", country = "BE"))),
            "NL",
            known = emptyList(),
        )
        assertEquals(listOf("nl1", "de1", "be1", "de2"), suggested.map { it.uuid })
    }
}
