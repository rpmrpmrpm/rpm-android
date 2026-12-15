package com.rpm.player.core.playback

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * What the player does when a linked track does not play here ([LinkedNotPlayed]), on the phone and on the TV.
 *
 * - **A track the queue reached by itself is passed over**: the player moves to the track after it and carries on. Its
 *   file is gone, its provider refused rpm's sign-in, or it does not decode here. Nothing about the next track is
 *   wrong.
 * - **A track the listener chose stops with its sentence** ([failure], [provider]): a tap, Next, Previous or a queue
 *   edit. A tap is never answered by a different song.
 *
 * The desktop, the web app and the iPhone follow the same rule.
 *
 * The failed item is found by the media id the error carries, not by the current item. Media3 reports an error of the
 * next item when the current one has been read to its end, while that one is still the current item.
 *
 * Everything here runs on the main thread, where the player's listeners are called.
 *
 * @param said called whenever [failure] changes, so the service can publish it.
 */
class LinkedPassing(private val player: Player, private val said: () -> Unit) : Player.Listener {

    /** Why the player stands still, or [PlaybackFailure.None]. Cleared by the next thing that plays and by moving to
     * another item. */
    var failure: PlaybackFailure = PlaybackFailure.None
        private set

    /** The linked storage of the track [failure] is about, for its sentence. */
    var provider: String? = null
        private set

    /** The media id of the item [failure] is about. Moving to that item keeps the failure; moving to any other clears
     * it. The move to it can be reported after the failure was said ([onPlayerError] moves there itself). */
    private var about: String? = null

    /** The media id of the current item when the queue reached it without the listener choosing it: by playing
     * through to it, or by passing over a linked track to it. Null when the listener chose it. */
    private var cameByItself: String? = null

    /** The media id of the item a pass over is moving to, until the player reports the move. */
    private var passingTo: String? = null

    fun attach() = player.addListener(this)

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val id = mediaItem?.mediaId
        cameByItself = when {
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> id
            id != null && id == passingTo -> id
            else -> null
        }
        passingTo = null
        if (id != about) say(PlaybackFailure.None, null, null)
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) say(PlaybackFailure.None, null, null)
    }

    override fun onPlayerError(error: PlaybackException) {
        val refused = notPlayed(error) ?: return
        val current = player.currentMediaItemIndex
        val next = player.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }
        val failedAt = when (refused.mediaId) {
            player.currentMediaItem?.mediaId -> current
            next?.let { player.getMediaItemAt(it).mediaId } -> next
            else -> null
        }
        val move = decide(
            failedAt = failedAt,
            current = current,
            cameByItself = failedAt == current && cameByItself == refused.mediaId,
            after = failedAt?.let(::after),
        )
        com.rpm.player.core.diag.Diag.i(TAG, "${refused.mediaId}: ${refused.failure}, $move")
        when (move) {
            is Move.PassOver -> {
                passingTo = player.getMediaItemAt(move.to).mediaId
                player.seekTo(move.to, 0)
                player.prepare()
            }
            is Move.Stand -> {
                // Shown on the item that did not play, so the sentence and the title on screen are about one track.
                if (move.at != current) player.seekTo(move.at, 0)
                say(refused.failure, refused.provider, refused.mediaId)
            }
        }
    }

    /** The item after [index] in play order, shuffle included, or null at the end. A repeating queue does not wrap
     * round here, so a queue of linked tracks that all fail stops instead of going round for ever. */
    private fun after(index: Int): Int? = player.currentTimeline
        .getNextWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
        .takeIf { it != C.INDEX_UNSET }

    private fun say(now: PlaybackFailure, provider: String?, about: String?) {
        this.about = about
        if (failure == now && this.provider == provider) return
        failure = now
        this.provider = provider
        said()
    }

    /** What the player does after a linked track did not play. */
    sealed interface Move {
        /** Plays the item at [to] instead. */
        data class PassOver(val to: Int) : Move

        /** Stands on the item at [at], with the failure's sentence. */
        data class Stand(val at: Int) : Move
    }

    companion object {
        /** Where the decisions are logged, for `adb logcat -s rpm.linked`. */
        private const val TAG = "rpm.linked"

        /** The [LinkedNotPlayed] that [error] was caused by, or null. */
        fun notPlayed(error: Throwable): LinkedNotPlayed? =
            generateSequence(error) { it.cause }.take(MOST_CAUSES).filterIsInstance<LinkedNotPlayed>().firstOrNull()

        private const val MOST_CAUSES = 16

        /**
         * The rule. [failedAt] is the index of the item that did not play, or null when it is neither the current item
         * nor the next one. [cameByItself] says the queue reached the current item without the listener choosing it.
         * [after] is the item after the failed one, or null at the end.
         *
         * The next item failing is the queue moving on by itself: Media3 opens it as the current one ends.
         */
        fun decide(failedAt: Int?, current: Int, cameByItself: Boolean, after: Int?): Move {
            if (failedAt == null) return Move.Stand(current)
            val byItself = failedAt != current || cameByItself
            return if (byItself && after != null) Move.PassOver(after) else Move.Stand(failedAt)
        }
    }
}

/**
 * Media3's retries, except for a linked track that does not play here ([LinkedNotPlayed]): asking again gives the same
 * answer, so the error reaches the player at once and [LinkedPassing] decides. Outside [OfflineRetries], which would
 * otherwise wait for the network for ever, because a track known not to play is refused before anything is signed.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class LinkedRetries(private val inner: LoadErrorHandlingPolicy) : LoadErrorHandlingPolicy by inner {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        if (LinkedPassing.notPlayed(loadErrorInfo.exception) != null) C.TIME_UNSET else inner.getRetryDelayMsFor(loadErrorInfo)
}
