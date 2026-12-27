package com.rpm.player.core.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.rpm.player.core.cloud.ApiException
import com.rpm.player.core.net.OutsideReach
import java.io.FileNotFoundException
import java.io.IOException

/**
 * What the player does after a record failed. A pure decision from facts, as the iPhone's `Recovery` (RPMAudio).
 *
 * Media3 has already tried the load again by then ([RecoveryRetries] and the policies inside it). These rules say what
 * comes after:
 *
 * - A failure that another go cannot fix is not tried again.
 * - With no working network, the player waits for the network, and the wait does not use the record's tries. "No
 *   working network" is two facts: the phone has no network, or no host outside rpm answered
 *   ([com.rpm.player.core.net.OutsideProbe]).
 * - With a working network the record is opened again, [MOST_TRIES] times.
 * - When those are used up, rpm's own health route is asked. When rpm answers, the record itself fails and the queue
 *   moves on. When it does not, rpm is the fault: the record is kept, tried [RPM_TRIALS] more times [TRIAL_WAIT_MS]
 *   apart, and then stops with a sentence. It is not skipped, because the next record would fail the same way.
 */
object Recovery {

    /** How many times a record is opened again while the network works, before rpm is asked. */
    const val MOST_TRIES = 3

    /** How many times a record is tried while rpm is the fault, and how long before each. Together with the tries, the
     * record stops after about half a minute. */
    const val RPM_TRIALS = 2
    const val TRIAL_WAIT_MS = 10_000L

    sealed interface Step {
        /** The network is the fault. Measure it again until it works, then try again. */
        data object WaitForTheNetwork : Step

        /** The network works. Open the record again after this wait. */
        data class TryAgain(val afterMs: Long) : Step

        /** The network works and the tries are used up: ask rpm ([afterTheTries]). */
        data object AskRpm : Step

        /** Another go would fail the same way. */
        data object GiveUp : Step
    }

    /** [tries] counts this one: 1 after the first failure. */
    fun step(networkCanFix: Boolean, hasNetwork: Boolean, outsideAnswered: Boolean, tries: Int): Step = when {
        !networkCanFix -> Step.GiveUp
        !hasNetwork || !outsideAnswered -> Step.WaitForTheNetwork
        tries > MOST_TRIES -> Step.AskRpm
        else -> Step.TryAgain(waitMs(tries))
    }

    enum class AfterTheTries {
        /** rpm answered, so the record itself fails: the queue moves on. */
        PassOver,

        /** rpm did not answer: try the record again when the next trial is due. */
        Trial,

        /** rpm did not answer and the trials are used up: stop with a sentence. */
        Stop,
    }

    fun afterTheTries(rpmAnswered: Boolean, trialsMade: Int): AfterTheTries = when {
        rpmAnswered -> AfterTheTries.PassOver
        trialsMade < RPM_TRIALS -> AfterTheTries.Trial
        else -> AfterTheTries.Stop
    }

    /** The wait before a try: none for the first, then a second more for each, up to five. */
    fun waitMs(tries: Int): Long = (tries - 1).coerceIn(0, 5) * 1_000L

    /** The wait before measurement number [round] (from 0) while waiting for the network: soon at first, because most
     * gaps in mobile reception are short, and then every five seconds. */
    fun probeWaitMs(round: Int): Long = (round + 1).coerceIn(1, 5) * 1_000L

    /** Statuses that are the same the next time: no sign-in, no such file, no such range. */
    private val FINAL = setOf(401, 403, 404, 410, 416)

    /**
     * Whether another go can fix [error]: a connection that failed or a server that is busy or broken can work later.
     * A file no decoder reads, a file that is not there and a refused sign-in cannot.
     */
    @OptIn(UnstableApi::class)
    fun networkCanFix(error: Throwable): Boolean {
        val causes = causes(error)
        if (causes.any {
                it is ParserException || it is FileNotFoundException || it is LinkedNotPlayed ||
                    it is ApiException.Unauthorized || it is ApiException.NotFound || it is ApiException.NotServed ||
                    (it is DataSourceException && it.reason == androidx.media3.common.PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
            }
        ) {
            return false
        }
        statusOf(error)?.let { return it !in FINAL }
        return causes.any { it is IOException }
    }

    /** The status a server answered with, or null when none answered. */
    @OptIn(UnstableApi::class)
    fun statusOf(error: Throwable): Int? = causes(error).firstNotNullOfOrNull {
        when (it) {
            is HttpDataSource.InvalidResponseCodeException -> it.responseCode
            is ApiException.Status -> it.code
            else -> null
        }
    }

    private fun causes(error: Throwable): List<Throwable> = generateSequence(error) { it.cause }.take(16).toList()
}

/**
 * What Media3's retries do for a cloud or computer track, around [inner]:
 *
 * - An error that another go cannot fix ([Recovery.networkCanFix]) reaches the player at once.
 * - A connection that failed asks the outside whether the internet works ([OutsideReach.doubt]). When it does not,
 *   [inner] ([OfflineRetries]) goes on trying while the record plays what it has, so a short gap in reception is not heard.
 * - While the player itself is trying a record again ([trying]), one failed load is one failed try. Otherwise each try
 *   would be four requests to a server that is failing.
 *
 * Radio streams are left to [inner]. It runs on the player's playback thread.
 */
@OptIn(UnstableApi::class)
class RecoveryRetries(
    private val inner: LoadErrorHandlingPolicy,
    private val outside: OutsideReach,
    private val trying: () -> Boolean,
) : LoadErrorHandlingPolicy by inner {

    /** The media id of the track whose load failed last. An error names no item, and Media3 can report one of the next
     * item while the item before it is still the current one. */
    @Volatile var failing: String? = null
        private set

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val ref = CloudTrackUri.ref(loadErrorInfo.loadEventInfo.dataSpec.uri) ?: return inner.getRetryDelayMsFor(loadErrorInfo)
        failing = ref.mediaId
        val error = loadErrorInfo.exception
        if (!Recovery.networkCanFix(error)) return C.TIME_UNSET
        if (Recovery.statusOf(error) == null) outside.doubt()
        if (trying() && !outside.isSilent) return C.TIME_UNSET
        return inner.getRetryDelayMsFor(loadErrorInfo)
    }
}
