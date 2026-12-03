package com.rpm.player.phone.profile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which badge the celebration shows when several are unlocked at once ([featured]). */
class BadgeUnlockedTest {
    @Test fun oneBadgeIsThatBadge() = assertEquals("jazz", featured(listOf("jazz")))

    @Test fun theLargestSizeBadgeComesFirst() =
        assertEquals("record-collector", featured(listOf("first-spin", "jazz", "record-collector", "crate-digger")))

    @Test fun withoutASizeBadgeTheFirstInTheListOrderWins() =
        assertEquals("rock", featured(listOf("omnivore", "jazz", "rock")))

    @Test fun unknownBadgesAreLeftOut() = assertEquals("pop", featured(listOf("not-a-badge", "pop")))

    @Test fun nothingKnownIsNothing() = assertNull(featured(listOf("not-a-badge")))
}
