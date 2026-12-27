package com.rpm.player.core.playback

import android.content.Context
import android.media.AudioManager
import android.os.PowerManager
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.rpm.player.core.diag.Diag
import com.rpm.player.core.net.OutsideReach
import com.rpm.player.core.net.RpmHealth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What [RecordRecovery] reads from the player and asks of it. An interface, so the rules can be tested without one. */
interface Deck {
    /** The media id of the current item, or null with an empty queue. */
    val mediaId: String?
    val index: Int
    val positionMs: Long

    /** Whether somebody wants it to play (`playWhenReady`), whatever keeps it from playing. */
    val wanted: Boolean

    /** The item after [index] in play order, or null at the end. A repeating queue does not wrap round. */
    fun after(index: Int): Int?

    fun moveTo(index: Int)

    /** Opens the current item again at its place. */
    fun reopen()

    /** Lets go of what is being read, and keeps the queue and the place. */
    fun letGo()
    fun pause()
}

/**
 * Brings a record that failed back, as the iPhone's player does: it waits for the network, tries again, and tells rpm
 * failing from one track failing. [Recovery] holds the rules; this class holds the facts and carries them out. It is
 * made on the phone only ([com.rpm.player.core.Services.line]).
 *
 * - **While a record waits, somebody still wants it to play.** Pausing ends the wait, and so does another record, a
 *   new queue, or Play, which opens the record at once with a fresh count.
 * - **A wait ends after [STILL_WAITING_MS]**, counted from when the record first stopped, so a phone that has been in a
 *   pocket since the morning does not start music when the Wi-Fi comes back. It also ends when another app plays
 *   sound: the person has turned to something else.
 * - **The phone is kept awake while a record waits** ([awake]). The player holds its own wake lock only while it reads,
 *   and with the screen off the waits would otherwise not run. Media3 keeps the service in the foreground for ten
 *   minutes after the player stopped, which is as long as a wait lasts.
 *
 * Everything here runs on the main thread, where the player's listeners are called.
 *
 * @param hasNetwork whether the phone has a network, as the offline bar says it.
 * @param othersPlay whether another app plays sound.
 * @param said called whenever [failure] changes, so the service can publish it.
 */
class RecordRecovery(
    private val deck: Deck,
    private val hasNetwork: () -> Boolean,
    private val outside: OutsideReach,
    private val rpm: RpmHealth,
    private val scope: CoroutineScope,
    private val awake: (Boolean) -> Unit,
    private val othersPlay: () -> Boolean,
    private val said: () -> Unit,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {

    /** Why the player stands still, or [PlaybackFailure.None]. Cleared by the next thing that plays. */
    var failure: PlaybackFailure = PlaybackFailure.None
        private set

    /** Whether this class is opening a record again and it has not played yet. Read on the playback thread
     * ([RecoveryRetries]). */
    @Volatile var trying = false
        private set

    private var wait: Job? = null

    /** Whether a record stands still and is being waited for. */
    val waits: Boolean get() = wait != null

    /** What the counts below are about, and how far into it the last failure was. A failure further on is a new one. */
    private var about: String? = null
    private var failedAtMs = 0L
    private var tries = 0
    private var trials = 0
    private var since = 0L

    private val now = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /**
     * A record failed and Media3 will not try it again. [index] is its place in the queue, which can be the item after
     * the current one. A failure while the player is paused starts nothing: Play opens the record again.
     */
    fun failed(error: Throwable, index: Int = deck.index) {
        trying = false
        if (!deck.wanted) return
        if (!Recovery.networkCanFix(error)) {
            stopWaiting()
            say(PlaybackFailure.None)
            return
        }
        // The record that failed is the one shown, so the sentence and the title are about one track.
        if (index != deck.index) deck.moveTo(index)
        count()
        tries++
        say(
            when {
                trials > 0 || Recovery.statusOf(error) != null -> PlaybackFailure.ServerFault
                else -> PlaybackFailure.Dropped
            },
        )
        begin()
    }

    /** The current record cannot go on without the network: it stands at its place and waits. */
    fun standOffline() {
        if (waits) return
        count()
        // The reason goes first, so a controller that hears the stop reads the reason with it.
        say(PlaybackFailure.Offline)
        begin()
        deck.letGo()
    }

    /** The network may be back: measures now instead of at the next round. */
    fun askNow() {
        now.tryEmit(Unit)
    }

    /** Sound is moving. */
    fun plays() {
        trying = false
        stopWaiting()
        say(PlaybackFailure.None)
    }

    /** Somebody else opened the record: a tap, Play, a new queue. */
    fun startedAnew() {
        forget()
        say(PlaybackFailure.None)
    }

    /** Pausing says that nobody waits any more. The sentence stays, because the record still stands still for it. */
    fun paused() = stopWaiting()

    /** The current item changed to [mediaId]. Returns whether a wait ended by it, in which case the player stands
     * still and the new item has to be opened. */
    fun movedTo(mediaId: String?): Boolean {
        if (mediaId == about) return false
        val waited = waits
        forget()
        if (waited) say(PlaybackFailure.None)
        return waited && mediaId != null
    }

    private fun forget() {
        stopWaiting()
        trying = false
        about = null
        tries = 0
        trials = 0
    }

    private fun count() {
        val at = deck.positionMs
        if (deck.mediaId != about || at > failedAtMs + PROGRESS_MS) {
            about = deck.mediaId
            tries = 0
            trials = 0
            since = clock()
        }
        failedAtMs = at
    }

    private fun begin() {
        wait?.cancel()
        awake(true)
        wait = scope.launch { recover() }
    }

    private fun stopWaiting() {
        wait?.cancel()
        wait = null
        awake(false)
    }

    /** Runs until the record is opened again, passed over or given up. Cancelled by whatever ends the wait. */
    private suspend fun recover() {
        var round = 0
        while (true) {
            if (clock() - since >= STILL_WAITING_MS) return stopTrying(if (failure == PlaybackFailure.Offline) failure else PlaybackFailure.StoppedTrying)
            val step = Recovery.step(
                networkCanFix = true,
                hasNetwork = hasNetwork(),
                outsideAnswered = hasNetwork() && outside.measure(),
                tries = tries.coerceAtLeast(1),
            )
            Diag.i(TAG, "$about failed $tries times, $trials trials: $step")
            when (step) {
                Recovery.Step.GiveUp -> return stopWaiting()
                Recovery.Step.WaitForTheNetwork -> {
                    say(PlaybackFailure.Offline)
                    withTimeoutOrNull(Recovery.probeWaitMs(round++)) { now.first() }
                    if (othersPlay()) return stopTrying(PlaybackFailure.Offline)
                }
                is Recovery.Step.TryAgain -> {
                    delay(step.afterMs)
                    return reopen()
                }
                Recovery.Step.AskRpm -> {
                    val next = Recovery.afterTheTries(rpm.answers(), trials)
                    Diag.i(TAG, "rpm asked: $next")
                    when (next) {
                        Recovery.AfterTheTries.PassOver -> return passOver()
                        Recovery.AfterTheTries.Stop -> return stopTrying(PlaybackFailure.StoppedTrying)
                        Recovery.AfterTheTries.Trial -> {
                            say(PlaybackFailure.ServerFault)
                            delay(Recovery.TRIAL_WAIT_MS)
                            if (othersPlay()) return stopTrying(PlaybackFailure.StoppedTrying)
                            trials++
                            return reopen()
                        }
                    }
                }
            }
        }
    }

    private fun reopen() {
        trying = true
        // Opened before the wake lock goes, so the phone does not sleep between it and the player's own.
        wait = null
        deck.reopen()
        awake(false)
    }

    /** The record itself fails. The last record of the queue stands with the player's own error. */
    private fun passOver() {
        val next = deck.after(deck.index)
        wait = null
        say(PlaybackFailure.None)
        if (next != null) {
            forget()
            deck.moveTo(next)
            deck.reopen()
        } else {
            deck.pause()
        }
        awake(false)
    }

    /** Stands at its place with a sentence, paused, so nothing starts by itself later. Play tries again. */
    private fun stopTrying(why: PlaybackFailure) {
        wait = null
        say(why)
        deck.pause()
        awake(false)
    }

    private fun say(now: PlaybackFailure) {
        if (failure == now) return
        failure = now
        said()
    }

    companion object {
        private const val TAG = "rpm.recovery"

        /** How long after a record stopped it is still the one somebody is waiting for. */
        const val STILL_WAITING_MS = 10 * 60_000L

        /** How much further into a record a failure has to be to count as a new one. */
        const val PROGRESS_MS = 2_000L

        /** Keeps the phone awake while asked to, and never longer than a wait can last. */
        fun wakeLock(context: Context): (Boolean) -> Unit {
            val lock = context.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rpm:waiting").apply { setReferenceCounted(false) }
            return { on -> if (on) lock.acquire(STILL_WAITING_MS + 60_000L) else if (lock.isHeld) lock.release() }
        }

        fun othersPlay(context: Context): () -> Boolean {
            val audio = context.getSystemService(AudioManager::class.java)
            return { audio.isMusicActive }
        }
    }
}

/** The [Deck] of a real player. */
class PlayerDeck(private val player: Player) : Deck {
    override val mediaId: String? get() = player.currentMediaItem?.mediaId
    override val index: Int get() = player.currentMediaItemIndex
    override val positionMs: Long get() = player.currentPosition
    override val wanted: Boolean get() = player.playWhenReady
    override fun after(index: Int): Int? = player.currentTimeline
        .getNextWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
        .takeIf { it != C.INDEX_UNSET }

    override fun moveTo(index: Int) = player.seekTo(index, 0)
    override fun reopen() = player.prepare()
    override fun letGo() = player.stop()
    override fun pause() = player.pause()
}

/** Tells [recovery] what happens to the player. */
class RecoveryListener(private val player: Player, private val recovery: RecordRecovery) : Player.Listener {
    private var state = player.playbackState

    override fun onPlaybackStateChanged(playbackState: Int) {
        val before = state
        state = playbackState
        // Opened from standing still, and not by the recovery: somebody pressed Play or chose something.
        if (before == Player.STATE_IDLE && playbackState == Player.STATE_BUFFERING && !recovery.trying) recovery.startedAnew()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) recovery.plays()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (!playWhenReady) recovery.paused()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        // Next pressed while a record waits: the player stands still, so the new item has to be opened.
        if (recovery.movedTo(mediaItem?.mediaId) && player.playWhenReady && player.playbackState == Player.STATE_IDLE) player.prepare()
    }
}
