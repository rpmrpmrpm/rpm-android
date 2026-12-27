package com.rpm.player.phone.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class StepTest {
    private val record = Step.Record("folder:31 minutos/yo nunca vi televisión")
    private val artist = Step.Artist("31 Minutos")

    @Test
    fun stacks_with_the_same_page_on_top_keep_different_keys() {
        // The two stacks AnimatedContent composes together after a double tap, and after the player opens the record
        // that is already on top of a deeper stack.
        assertNotEquals(Step.stateKey("library", listOf(record)), Step.stateKey("library", listOf(record, record)))
        assertNotEquals(Step.stateKey("library", listOf(artist, record)), Step.stateKey("library", listOf(record)))
    }

    @Test
    fun the_same_stack_keeps_the_same_key() {
        assertEquals(Step.stateKey("home", listOf(artist, record)), Step.stateKey("home", listOf(Step.Artist("31 Minutos"), Step.Record(record.key))))
        assertEquals("library", Step.stateKey("library", emptyList()))
    }

    @Test
    fun the_tabs_keep_different_keys_for_the_same_stack() {
        assertNotEquals(Step.stateKey("library", listOf(record)), Step.stateKey("home", listOf(record)))
    }

    @Test
    fun steps_whose_text_runs_together_keep_different_keys() {
        // "artist:a" then "record:b" must not read the same as one artist named "arecord:b".
        assertNotEquals(
            Step.stateKey("library", listOf(Step.Artist("a"), Step.Record("b"))),
            Step.stateKey("library", listOf(Step.Artist("arecord:b"))),
        )
    }

    @Test
    fun a_step_already_on_top_is_not_pushed_again() {
        assertEquals(listOf(record), listOf(record).pushed(record))
        assertEquals(listOf(record, artist), listOf(record).pushed(artist))
        assertEquals(listOf(record, artist, record), listOf(record, artist).pushed(record))
    }

    @Test
    fun a_second_back_from_a_page_sliding_away_closes_nothing() {
        val open = listOf(artist, record)
        val afterOne = open.backFrom(open)
        assertEquals(listOf(artist), afterOne)
        assertEquals(listOf(artist), afterOne.backFrom(open))
        assertEquals(emptyList<Step>(), emptyList<Step>().backFrom(listOf(record)))
    }
}
