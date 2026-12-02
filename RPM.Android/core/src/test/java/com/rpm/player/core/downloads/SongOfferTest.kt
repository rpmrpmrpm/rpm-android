package com.rpm.player.core.downloads

import com.rpm.player.core.downloads.AlbumDownloads.Standing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What a song's long-press menu offers for its download. The iPhone's `SongOfferTests` checks the same. */
class SongOfferTest {
    private val downloading = Standing.Downloading(have = 0, of = 1, fraction = 0.4, preparing = false)

    @Test fun aSongNotOnThePhoneOffersADownload() {
        assertEquals(SongOffer.Download, SongOffer.of(own = null, bundled = false))
    }

    @Test fun aSongOnItsWayOffersToStop() {
        assertEquals(SongOffer.Stop, SongOffer.of(downloading, bundled = false))
        assertEquals(SongOffer.Stop, SongOffer.of(downloading.copy(preparing = true), bundled = false))
    }

    @Test fun aSongOnThePhoneOffersToRemoveIt() {
        assertEquals(SongOffer.Remove, SongOffer.of(Standing.OnPhone, bundled = false))
    }

    /** A download that is stuck is tried again with the same item that started it. */
    @Test fun aStuckSongOffersToTryAgain() {
        assertEquals(SongOffer.Download, SongOffer.of(Standing.Stuck(0, 1), bundled = false))
    }

    /** **A song of a downloaded record or playlist has no item**, whether or not it also has its own download. Its
     * file belongs to the record or the list as a whole; see [SongOffer]. */
    @Test fun aSongThatARecordOrPlaylistHoldsOffersNothing() {
        for (own in listOf(null, downloading, Standing.OnPhone, Standing.Stuck(0, 1))) {
            assertNull(SongOffer.of(own, bundled = true))
        }
    }
}
