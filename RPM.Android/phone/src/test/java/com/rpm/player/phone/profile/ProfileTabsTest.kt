package com.rpm.player.phone.profile

import com.rpm.player.core.R
import com.rpm.player.core.cloud.ApiException
import com.rpm.player.core.cloud.CloudTrack
import com.rpm.player.core.cloud.CloudTrackTags
import com.rpm.player.core.cloud.FavoriteChange
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** The lists behind the tabs of a person's page ([TabList]) and what each says when it cannot be read. */
class ProfileTabsTest {

    @Test fun aRouteTheServerHasNotGotSaysTheTabIsNotReady() = runBlocking {
        val list = TabList<String>({ it }) { throw ApiException.NotFound() }
        list.first()
        assertEquals(R.string.Rpm_Profile_TabNotReady, list.trouble)
        assertFalse(list.answered)
        assertFalse(list.due)
    }

    @Test fun anAnswerThatIsNotWhatWasAskedSaysNotReadyAndNoNetworkSaysOffline() {
        assertEquals(R.string.Rpm_Profile_TabNotReady, troubleOf(NotReady()))
        assertEquals(R.string.Rpm_Profile_TabNotReady, troubleOf(ApiException.Unauthorized()))
        assertEquals(R.string.Rpm_Profile_TabNotReady, troubleOf(ApiException.Status(500)))
        assertEquals(R.string.Rpm_Profile_Offline, troubleOf(IOException("no route")))
    }

    @Test fun pagesFollowOnAndKeepTheFirstOfAnItemSeenTwice() = runBlocking {
        val pages = mapOf<Long?, TabPage<String>>(null to TabPage(listOf("a", "b"), 2L), 2L to TabPage(listOf("b", "c"), null))
        val list = TabList<String>({ it }) { before -> pages.getValue(before) }
        list.first()
        assertEquals(listOf("a", "b"), list.items)
        assertEquals(2L, list.next)
        list.more()
        assertEquals(listOf("a", "b", "c"), list.items)
        assertNull(list.next)
    }

    @Test fun aStaleListKeepsWhatItShowsUntilItIsReadAgain() = runBlocking {
        var answer = listOf("a")
        val list = TabList<String>({ it }) { TabPage(answer, null) }
        list.first()
        list.stale()
        assertTrue(list.due)
        assertEquals(listOf("a"), list.items)
        answer = listOf("b")
        list.first()
        assertEquals(listOf("b"), list.items)
        assertFalse(list.due)
    }

    @Test fun aHeartedSongIsPublishedWithWhenItWasHearted() {
        // 2026-01-01T00:00:00Z in .NET ticks.
        val ticks = 621_355_968_000_000_000L + 1_767_225_600_000L * 10_000
        val track = CloudTrack("t1", title = " Halleluwah ", artist = "Can", album = "Tago Mago", tags = CloudTrackTags(favorite = true, favoritedAt = ticks))
        val change = FavoritesPublisher.of(track, now = 5)!!
        assertEquals(FavoriteChange.SONG, change.kind)
        assertEquals("Halleluwah", change.title)
        assertEquals(1_767_225_600_000L, change.addedAt)
        assertTrue(change.on)
        assertNull(FavoritesPublisher.of(CloudTrack("t2", title = "No artist"), now = 5))
    }
}
