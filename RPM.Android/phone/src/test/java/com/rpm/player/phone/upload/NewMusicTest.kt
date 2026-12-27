package com.rpm.player.phone.upload

import com.rpm.player.core.R
import com.rpm.player.core.cloud.CloudTrack
import com.rpm.player.core.upload.Holdings
import com.rpm.player.phone.settings.bytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Which songs on the phone are new to rpm, and the card that offers them. */
class NewMusicTest {
    @get:Rule val folder = TemporaryFolder()
    private val w = TestWords
    private val empty = Holdings(emptyList<CloudTrack>())
    private val none = heldAlbums()
    private fun music(account: String = "acc-1") = NewMusic(folder.root, account)
    private val two = listOf(song(1), song(2))

    @Test fun notNowKeepsThemFromAskingAgain() {
        assertFalse(music().hasAsked)
        assertEquals(two, music().fresh(two, empty, none))
        music().noteSeen(two)
        assertTrue(music().hasAsked)
        assertTrue(music().fresh(two, empty, none).isEmpty())
        // A later song is offered, and an earlier one stays seen.
        music().noteSeen(listOf(song(3)))
        assertEquals(listOf(4L), music().fresh(two + song(3) + song(4), empty, none).map { it.id })
    }

    @Test fun eachAccountHasItsOwnSeenSet() {
        music().noteSeen(two)
        assertEquals(two, music("acc-2").fresh(two, empty, none))
    }

    @Test fun aSongOfAnAlbumTheCollectionHoldsIsNotNew() {
        val held = heldAlbums(wallAlbum(listOf("SOS")))
        assertEquals(listOf(2L), music().fresh(listOf(song(1, title = "SOS"), song(2, title = "Fernando")), empty, held).map { it.id })
    }

    @Test fun theCardNamesTheFirstAlbumAndCountsTheOthers() {
        val discovery = (1L..10L).map { song(it, 1, "Discovery", "Daft Punk", bytes = 10_000_000) }
        val others = listOf(song(20, 2, "Arrival", "ABBA", bytes = 5), song(30, 3, "Kid A", "Radiohead", bytes = 5))
        val one = NewMusicCard.text(discovery, w)
        assertEquals(w.of(R.string.Upload_NewTracks, "10"), one.title)
        assertEquals(w.of(R.string.Upload_NewOneAlbum, "Discovery", "Daft Punk", bytes(100_000_000)), one.line)
        assertEquals(listOf(1L), one.covers)
        val three = NewMusicCard.text(discovery + others, w)
        assertEquals(w.of(R.string.Upload_NewMoreAlbums, "Discovery", "Daft Punk", "2", bytes(100_000_010)), three.line)
        assertEquals(listOf(1L, 20L, 30L), three.covers)
        assertEquals(w.of(R.string.Upload_NewMoreAlbumsOne, "Arrival", "ABBA", bytes(10)), NewMusicCard.text(others, w).line)
        assertEquals(w.of(R.string.Upload_NewTracksOne), NewMusicCard.text(others.take(1), w).title)
    }

    @Test fun whatIsOffered() {
        fun offer(fresh: Int = 12, read: Boolean = true, welcome: Boolean = false, without: Boolean = false) = NewMusicCard.offer(fresh, read, welcome, without)
        assertEquals(NewMusicCard.Offer.Card, offer())
        assertEquals(NewMusicCard.Offer.UploadNow, offer(without = true))
        assertEquals(NewMusicCard.Offer.None, offer(read = false, without = true))
        assertEquals(NewMusicCard.Offer.None, offer(welcome = true))
        assertEquals(NewMusicCard.Offer.None, offer(fresh = 0))
    }

    @Test fun theCheckRunsAgainWheneverWhatItReadsChanges() {
        val facts = NewMusicCard.Facts("a", mayRead = true, listing = 1, listingRead = true, welcomeOpen = false, ownTracks = 10)
        for (other in listOf(
            facts.copy(account = "b"), facts.copy(mayRead = false), facts.copy(listing = 2),
            facts.copy(listingRead = false), facts.copy(welcomeOpen = true), facts.copy(ownTracks = 11),
        )) assertNotEquals(facts, other)
    }
}
