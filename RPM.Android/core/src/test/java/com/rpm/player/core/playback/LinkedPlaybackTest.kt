package com.rpm.player.core.playback

import com.rpm.player.core.cloud.CloudTrack
import com.rpm.player.core.cloud.CloudTrackTags
import com.rpm.player.core.cloud.FileSource
import com.rpm.player.core.cloud.LinkedRefusal
import com.rpm.player.core.cloud.LinkedState
import com.rpm.player.core.cloud.Shelf
import com.rpm.player.core.cloud.StreamTicket
import com.rpm.player.core.playback.LinkedPassing.Move
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** A linked track on the player: what does not play here, what the queue does then, and how long a link is used. */
class LinkedPlaybackTest {

    private fun linked(path: String, state: LinkedState = LinkedState.Available, codec: String? = null) = CloudTrack(
        rpmId = "l1",
        relativePath = path,
        tags = CloudTrackTags(codecDescription = codec),
        source = FileSource.Linked,
        provider = "onedrive",
        state = state,
    )

    // ── what does not play here ──

    @Test fun aLinkedTrackWaitingForASignInDoesNotPlay() {
        assertEquals(PlaybackFailure.LinkedNeedsSignin,
            TrackSources.linkedRefusal(linked("a/01.flac", LinkedState.NeedsSignin), extension = true, refusedHere = false))
    }

    /** A linked file has no copy made by rpm, so a format this device does not decode has nothing to fall back on. */
    @Test fun aLinkedTrackThisDeviceDoesNotDecodeDoesNotPlay() {
        assertEquals(PlaybackFailure.LinkedNotHere, TrackSources.linkedRefusal(linked("a/01.wma"), extension = true, refusedHere = false))
        assertEquals(PlaybackFailure.LinkedNotHere,
            TrackSources.linkedRefusal(linked("a/01.m4a", codec = "MPEG-4 Audio (alac)"), extension = false, refusedHere = false))
        assertNull(TrackSources.linkedRefusal(linked("a/01.m4a", codec = "MPEG-4 Audio (alac)"), extension = true, refusedHere = false))
    }

    @Test fun aLinkedTrackTheDecoderRefusedHereDoesNotPlay() {
        assertEquals(PlaybackFailure.LinkedNotHere, TrackSources.linkedRefusal(linked("a/01.flac"), extension = true, refusedHere = true))
    }

    @Test fun aLinkedTrackInAFormatThatDecodesMayPlay() {
        assertNull(TrackSources.linkedRefusal(linked("a/01.flac"), extension = false, refusedHere = false))
    }

    /** A track in rpm's own storage has the cloud's AAC copy, so the rule does not apply to it. */
    @Test fun aTrackInRpmsOwnStorageIsNeverRefusedHere() {
        val own = CloudTrack(rpmId = "b1", relativePath = "a/01.wma")
        assertNull(TrackSources.linkedRefusal(own, extension = false, refusedHere = true))
    }

    @Test fun eachRefusalHasItsFailure() {
        assertEquals(PlaybackFailure.LinkedGone, PlaybackFailure.linked(LinkedRefusal.Missing))
        assertEquals(PlaybackFailure.LinkedGone, PlaybackFailure.linked(LinkedRefusal.Unlinked))
        assertEquals(PlaybackFailure.LinkedNeedsSignin, PlaybackFailure.linked(LinkedRefusal.NeedsSignin))
    }

    /** Only the failures about one linked file are passed over, and none of them waits for the network. */
    @Test fun onlyTheLinkedFailuresArePassedOver() {
        val over = PlaybackFailure.entries.filter { it.passesOver }
        assertEquals(listOf(PlaybackFailure.LinkedGone, PlaybackFailure.LinkedNeedsSignin, PlaybackFailure.LinkedNotHere), over)
        assertTrue(over.none { Recovery.networkCanFix(LinkedNotPlayed("own:l1", it, "dropbox")) })
    }

    /** Media3 wraps the error of an open, so the linked failure is found down its causes. */
    @Test fun theLinkedFailureIsFoundInsideTheErrorThatCarriesIt() {
        val refused = LinkedNotPlayed("own:l1", PlaybackFailure.LinkedGone, "dropbox")
        assertSame(refused, LinkedPassing.notPlayed(RuntimeException(IOException(refused))))
        assertNull(LinkedPassing.notPlayed(IOException("the network")))
    }

    // ── what the queue does ──

    /** A tap, Next or Previous chose the track: it stops there with its sentence. */
    @Test fun aTrackTheListenerChoseStandsWithItsSentence() {
        assertEquals(Move.Stand(3), LinkedPassing.decide(failedAt = 3, current = 3, cameByItself = false, after = 4))
    }

    @Test fun aTrackTheQueueReachedByItselfIsPassedOver() {
        assertEquals(Move.PassOver(4), LinkedPassing.decide(failedAt = 3, current = 3, cameByItself = true, after = 4))
    }

    /** The next item fails while the current one is ending: the queue was moving on by itself. */
    @Test fun theNextTrackFailingIsPassedOverToTheOneAfterIt() {
        assertEquals(Move.PassOver(5), LinkedPassing.decide(failedAt = 4, current = 3, cameByItself = false, after = 5))
    }

    /** With nothing after it, the queue stands on the track that did not play, so its sentence is about the title shown. */
    @Test fun theLastTrackStandsWithItsSentence() {
        assertEquals(Move.Stand(4), LinkedPassing.decide(failedAt = 4, current = 3, cameByItself = false, after = null))
        assertEquals(Move.Stand(3), LinkedPassing.decide(failedAt = 3, current = 3, cameByItself = true, after = null))
    }

    @Test fun aFailureOfAnItemThatIsNeitherCurrentNorNextStandsWhereThePlayerIs() {
        assertEquals(Move.Stand(3), LinkedPassing.decide(failedAt = null, current = 3, cameByItself = true, after = null))
    }

    // ── how long a link is used ──

    private val ref = TrackRef(Shelf.Own, "l1")
    private var now = 0L

    /** A OneDrive link lives 50 minutes. It is used until five minutes before that, and signed again after. */
    @Test fun aLinkedAddressIsUsedForTheLifeTheCloudGave() {
        var asked = 0
        val links = StreamLinks({ _, _ ->
            asked++
            StreamTicket("https://onedrive.invalid/$asked", kilobits = 0, live = false, expiresInSeconds = 3000)
        }) { now }

        links.resolveBlocking(ref, AudioLadder.ORIGINAL)
        now += 44 * 60_000L
        links.resolveBlocking(ref, AudioLadder.ORIGINAL)
        assertEquals(1, asked)

        now += 2 * 60_000L
        assertEquals(StreamLink("https://onedrive.invalid/2"), links.resolveBlocking(ref, AudioLadder.ORIGINAL))
        assertEquals(2, asked)
    }

    /** Asked for at the original rate, the original the cloud sends is the rate asked for, so it is not a stand-in that is
     * signed again every two minutes. */
    @Test fun aLinkedAddressAskedAsTheOriginalIsNotAStandIn() {
        var asked = 0
        val links = StreamLinks({ _, _ ->
            asked++
            StreamTicket("https://dropbox.invalid/$asked", kilobits = 0, live = false, expiresInSeconds = 13_800)
        }) { now }

        links.resolveBlocking(ref, AudioLadder.ORIGINAL)
        now += StreamLinks.FALLBACK_LIFE_MS + 1
        links.resolveBlocking(ref, AudioLadder.ORIGINAL)
        assertEquals(1, asked)
        assertEquals(AudioLadder.ORIGINAL, links.servedKilobits(ref, AudioLadder.ORIGINAL))
    }
}
