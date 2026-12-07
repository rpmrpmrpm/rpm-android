package com.rpm.player.tv.ui

import com.rpm.player.core.library.ArtistWall
import com.rpm.player.core.library.ArtistWallItem
import org.junit.Assert.assertEquals
import org.junit.Test

class ActsMatchingTest {

    private fun act(name: String) = ArtistWallItem(name, listOf("a-$name"), listOf(), listOf(), 1)

    private fun names(shown: List<ArtistWallItem>, query: String) =
        actsMatching(shown, { shown.map { ArtistWall.searchKey(it.name) } }, query).map { it.name }

    private val ring = listOf(act("Beyoncé"), act("The Beatles"), act("AC/DC"), act("Simon & Garfunkel"), act("Bee Gees"))

    @Test
    fun `every word must be in the name, in the ring's order`() {
        assertEquals(listOf("Simon & Garfunkel"), names(ring, "garf simon"))
        assertEquals(listOf("Beyoncé", "The Beatles", "Bee Gees"), names(ring, "be"))
    }

    @Test
    fun `case, accents and punctuation are folded`() {
        assertEquals(listOf("Beyoncé"), names(ring, "BEYONCE"))
        assertEquals(listOf("AC/DC"), names(ring, "acdc"))
        assertEquals(listOf("AC/DC"), names(ring, "ac-dc"))
    }

    @Test
    fun `nothing typed finds nothing`() {
        assertEquals(listOf<String>(), names(ring, "  "))
    }

    @Test
    fun `at most fifty acts are listed`() {
        val many = (1..80).map { act("Band $it") }
        assertEquals(50, names(many, "band").size)
        assertEquals("Band 1", names(many, "band").first())
    }

    @Test
    fun `the grid's search lists every match`() {
        val many = (1..80).map { act("Band $it") }
        assertEquals(80, actsMatching(many, { many.map { ArtistWall.searchKey(it.name) } }, "band", most = Int.MAX_VALUE).size)
    }
}
