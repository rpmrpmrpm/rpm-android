package com.rpm.player.core.upload

import com.rpm.player.core.cloud.CloudQuota

/**
 * What the upload is doing, for the screens. The engine makes a new one after every change.
 *
 * @property total the tracks of the newest pick ([UploadQueue.pickStart]). The counts below are of the same tracks.
 * @property uploaded done tracks that were uploaded.
 * @property known done tracks the account held already.
 * @property sentBytes the audio sent in this run, for the time-left estimate.
 * @property pickSentBytes the audio of the pick sent so far, for the sizes the sheet shows: the size of the tracks that
 * were uploaded, and the part of the current track already sent. Unlike [sentBytes] it does not start again at 0 with a
 * new run.
 * @property bytesLeft an estimate of the audio still to send for the waiting tracks.
 * @property overMobileData the person allowed uploads over mobile data.
 * @property finishing the work that follows the `complete` of a track in rpm cloud still runs: its cover, its
 * renditions, its loudness. The background time is held for it as for a track in progress.
 */
data class UploadSnapshot(
    val phase: Phase = Phase.Idle,
    val total: Int = 0,
    val uploaded: Int = 0,
    val known: Int = 0,
    val failed: List<Failed> = emptyList(),
    val current: Current? = null,
    val sentBytes: Long = 0,
    val pickSentBytes: Long = 0,
    val bytesLeft: Long = 0,
    val quota: CloudQuota? = null,
    val overMobileData: Boolean = false,
    val source: Source = Source.None,
    val finishing: Boolean = false,
) {
    enum class Phase {
        /** Nothing is queued, or the queue has not been started. */
        Idle,

        /** Reading what the account holds before the first track. */
        Checking,
        Uploading,

        /** The person paused it. It does not start again by itself. */
        PausedByPerson,

        /** The system ended the background time. It starts again when the app is in the foreground. */
        PausedBySystem,

        /** The phone is on mobile data and uploads over mobile data are off. */
        WaitingWifi,

        /** The phone is offline. */
        WaitingNetwork,

        /** The next track starts only while the app is in the foreground or its background work runs. */
        WaitingForeground,

        /** What the account holds could not be read. The engine asks again. */
        WaitingListing,

        /** rpm cloud did not answer, or answered with a failure of its own, on every try of a track. The engine asks
         * again, and the track gets new tries when the service answers. */
        WaitingService,

        /** The store has no room for the next track. The rest of the queue waits. */
        StorageFull,

        /** No track is waiting. */
        Finished;

        /** The upload will not go on by itself in this run: the background work ends here. */
        val settled: Boolean get() = this == Finished || this == StorageFull || this == PausedByPerson || this == Idle
    }

    /** The track in progress. [fraction] is how much of the audio has been sent, from 0 to 1; [sending] is false while
     * the track is read and copied. */
    data class Current(val trackId: String, val title: String?, val artist: String?, val sending: Boolean, val fraction: Double)

    /** Where the tracks of the pick come from. */
    enum class Source { None, Library, Files, Both }

    /** A track of the pick that is in rpm cloud. [known]: the account held it already, and nothing was uploaded. */
    data class Done(val trackId: String, val title: String?, val artist: String?, val known: Boolean)

    /** [permanent]: the same file would fail again, so it is not offered to try again. */
    data class Failed(val trackId: String, val title: String?, val reason: FailReason, val permanent: Boolean)

    /** The progress in units: a whole number per track, and the part of the current track that has been sent. A done,
     * known or failed track counts as through. */
    val units: Pair<Long, Long>
        get() {
            val through = (uploaded + known + failed.size) * UNITS
            val part = current?.let { Math.round(it.fraction.coerceIn(0.0, 1.0) * UNITS) } ?: 0L
            val all = total * UNITS
            return minOf(all, through + part) to all
        }

    /** An upload is going on and has not settled, so it needs background work while rpm is not on the screen. */
    val wantsBackground: Boolean get() = total > 0 && !phase.settled

    /** The counts of a queue's newest pick. The engine works them out when the queue changes, not for each snapshot,
     * because progress makes a snapshot for every 1% of a file and the queue can hold thousands of tracks. */
    internal class Tally(queue: UploadQueue) {
        val total: Int
        var uploaded = 0
        var known = 0
        val failed = mutableListOf<Failed>()
        var waitingBytes = 0L
        var uploadedBytes = 0L
        val overMobileData = queue.overMobileData
        val source: Source

        init {
            val pick = queue.pick
            total = pick.size
            var library = false
            var files = false
            for (track in pick) {
                if (track.origin is TrackOrigin.Library) library = true else files = true
                val bytes = maxOf(0, track.facts?.bytes ?: 0)
                when (val state = track.state) {
                    is TrackState.Done -> if (state.track.known) known++ else {
                        uploaded++
                        uploadedBytes += bytes
                    }
                    is TrackState.Failed -> failed += Failed(track.id, track.shownTitle, state.reason, state.permanent)
                    TrackState.Waiting -> waitingBytes += bytes
                }
            }
            source = when {
                library && files -> Source.Both
                library -> Source.Library
                files -> Source.Files
                else -> Source.None
            }
        }
    }

    companion object {
        private const val UNITS = 1000L

        /** [inFlight] is the part of the current track's audio already sent; it is counted in [sentBytes] and taken
         * off [bytesLeft]. */
        internal fun of(tally: Tally, phase: Phase, current: Current?, sentBytes: Long, inFlight: Long, quota: CloudQuota?, finishing: Boolean) =
            UploadSnapshot(
                phase = phase,
                total = tally.total,
                uploaded = tally.uploaded,
                known = tally.known,
                failed = tally.failed,
                current = current,
                sentBytes = sentBytes,
                pickSentBytes = tally.uploadedBytes + inFlight,
                bytesLeft = maxOf(0, tally.waitingBytes - inFlight),
                quota = quota,
                overMobileData = tally.overMobileData,
                source = tally.source,
                finishing = finishing,
            )
    }
}

/** The pick's tracks that wait to be uploaded, for the sheet. Only the first [rows] are kept, because a pick can hold
 * thousands of tracks; [count] is of all of them. */
data class UploadWaiting(val rows: List<Row> = emptyList(), val count: Int = 0) {
    data class Row(val trackId: String, val title: String?, val artist: String?, val bytes: Long)

    /** Without the track in progress, which the sheet shows on its own row. The track in progress is always one of the
     * waiting tracks, because a track stays waiting until it is done or failed. */
    fun without(current: String?): UploadWaiting =
        if (current == null) this else UploadWaiting(rows.filter { it.trackId != current }, maxOf(0, count - 1))
}
