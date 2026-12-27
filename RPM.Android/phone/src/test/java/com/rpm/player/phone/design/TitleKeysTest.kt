package com.rpm.player.phone.design

import org.junit.Assert.assertEquals
import org.junit.Test

class TitleKeysTest {
    @Test fun uprightTheKeysAreCentredOnTheTitle() = assertEquals(-6, TitleKeys.top(keys = 40, line = 28, sideways = false, backInset = 2))

    @Test fun onItsSideTheyDoNotStartAboveTheBackKey() {
        assertEquals(2, TitleKeys.top(keys = 40, line = 28, sideways = true, backInset = 2))
        assertEquals(10, TitleKeys.top(keys = 40, line = 60, sideways = true, backInset = 2))
    }

    @Test fun theLineEndsBeforeKeysThatReachDownToIt() {
        assertEquals(494, TitleKeys.lineEnd(width = 600, keysWidth = 100, keysBottom = 42, lineTop = 34, gap = 6))
        assertEquals(600, TitleKeys.lineEnd(width = 600, keysWidth = 100, keysBottom = 34, lineTop = 34, gap = 6))
    }

    @Test fun aHeadingWithoutKeysKeepsItsWholeWidth() =
        assertEquals(600, TitleKeys.lineEnd(width = 600, keysWidth = 0, keysBottom = 40, lineTop = 34, gap = 6))
}
