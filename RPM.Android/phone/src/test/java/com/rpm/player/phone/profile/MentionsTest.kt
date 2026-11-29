package com.rpm.player.phone.profile

import org.junit.Assert.assertEquals
import org.junit.Test

/** The @mentions read from a post's words ([mentionsIn]), as the server reads them. */
class MentionsTest {
    private fun names(text: String) = mentionsIn(text).map { it.username }

    @Test fun aMentionIsTheAtAndTheUsername() {
        val text = "hey @inesonwax, listen to this"
        val found = mentionsIn(text).single()
        assertEquals("inesonwax", found.username)
        assertEquals("@inesonwax", text.substring(found.range))
    }

    @Test fun aFullStopAfterANameIsNotPartOfIt() = assertEquals(listOf("jonas.k"), names("thanks @jonas.k."))

    @Test fun anEmailAddressIsNotAMention() = assertEquals(emptyList<String>(), names("mail me at me@example.com"))

    @Test fun capitalsAreReadLowerCase() = assertEquals(listOf("marafm"), names("@MaraFM you were right"))

    @Test fun aNameTooShortOrTooLongIsLeftAsWords() =
        assertEquals(emptyList<String>(), names("@ab and @abcdefghijklmnopq"))
}
