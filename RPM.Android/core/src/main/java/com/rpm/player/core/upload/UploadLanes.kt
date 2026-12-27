package com.rpm.player.core.upload

import java.io.File
import java.util.UUID
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

// A run has three kinds of work that use different parts of the phone: reading and copying a track (the disk and the
// processor), sending it (the network), and what follows its `complete` (the processor for the renditions, the loudness
// and the fingerprint, then the network). Done one after another, the network waits while the processor works. So:
//
// - while a track sends, the next one is read and copied (startAhead);
// - what follows a track's `complete` is its tail, which runs in the tail lane while the next track sends (handOff).
//
// A track is sent one at a time, in the queue's order, and counts as uploaded when its `complete` answers. The tails
// are best effort: a pause skips what is left of them.

/** A track read and copied, ready to send: everything of a track that needs no network. [folder] is the track's work
 * folder. It is removed when the track's tail ends, or when the track is not sent. */
internal class ReadyTrack(val folder: File, val source: PreparedTrack, val copy: CanonicalCopy)

/** The next track, being read and copied while the current one sends. */
internal class Ahead(val id: String, val ready: Deferred<ReadyTrack>)

/** What follows the `complete` of a track: its cover, its renditions, its loudness and its report. */
internal class Tail(val ready: ReadyTrack, val rpmId: String)

/** A tail in the tail lane. */
internal class TailJob(val tail: Tail) {
    lateinit var job: Job
}

/** How many tails may run or wait at once. The track lane waits for room before it hands on another, so the work files
 * of only a few tracks are on the disk. */
internal const val TAILS_KEPT = 2

internal const val REPORT_BATCH = 8

/**
 * Reads the track and makes its canonical copy in a new work folder. Nothing here uses rpm cloud.
 *
 * The folder is new for each call, not named after the track: a track of an earlier pick can wait again while the tail
 * of its earlier upload still uses that upload's folder.
 */
internal suspend fun UploadEngine.makeReady(queued: QueuedTrack): ReadyTrack {
    val folder = File(work, UUID.randomUUID().toString())
    folder.mkdirs()
    try {
        val source = reader.prepare(queued, folder)
        val copy = try {
            media.canonical(source.audio, File(folder, "canonical" + source.extension))
        } finally {
            source.close()
        }
        return ReadyTrack(folder, source, copy)
    } catch (e: Throwable) {
        folder.deleteRecursively()
        throw e
    }
}

/**
 * Starts reading and copying the waiting track after [id], so it is ready when [id] is through.
 *
 * **Only with the permit.** Without it no new track starts, so the copy would wait on the disk for the app to come back.
 * One track at a time: while one is read ahead, nothing else is.
 */
internal fun UploadEngine.startAhead(id: String) {
    if (ahead != null || !permit || wanted != Wanted.Run) return
    val next = queue.tracks.firstOrNull { it.state == TrackState.Waiting && it.id != id } ?: return
    ahead = Ahead(next.id, scope.async { makeReady(next) })
}

/** The track read ahead, when it is [id], or null. A failure while it was read is the track's failure and is thrown
 * here, in the track's try. */
internal suspend fun UploadEngine.takeAhead(id: String): ReadyTrack? {
    val early = ahead?.takeIf { it.id == id } ?: return null
    // Taken only once it is through, so a run that is cancelled during this wait still finds it to throw away.
    early.ready.join()
    ahead = null
    return early.ready.await()
}

/** Throws away the track read ahead when it no longer waits (Stop, or a new pick without it). */
internal suspend fun UploadEngine.dropAheadUnlessWaiting() {
    val id = ahead?.id ?: return
    if (track(id)?.state != TrackState.Waiting) dropAhead()
}

/** Throws away the track read ahead and its work folder, after it is through. */
internal suspend fun UploadEngine.dropAhead() {
    val early = ahead ?: return
    ahead = null
    try {
        early.ready.await().folder.deleteRecursively()
    } catch (_: Exception) {
        // It failed or was cancelled, and removed its folder itself.
    }
}

/** Gives a track's tail to the tail lane and returns, so the next track can send. The lane runs the tails one after
 * another, in the order they come. Waits while [TAILS_KEPT] tails run or wait. */
internal suspend fun UploadEngine.handOff(tail: Tail) {
    waitForTails(fewerThan = TAILS_KEPT)
    val previous = tails.lastOrNull()?.job
    val entry = TailJob(tail)
    entry.job = scope.launch {
        try {
            previous?.join()
            sendTail(tail)
        } finally {
            tailEnded(entry)
        }
    }
    tails += entry
    publish()
}

private fun UploadEngine.tailEnded(entry: TailJob) {
    if (!tails.remove(entry)) return
    entry.tail.ready.folder.deleteRecursively()
    publish()
    // Wakes waitForTails.
    poke()
}

/**
 * The track lane waits here until fewer than [fewerThan] tails run or wait.
 *
 * **The wait shows in the phase.** A tail does not set the phase ([tailCheckpoint]). While the track lane waits here it
 * does nothing else, so it runs its own checkpoint: when the tails wait for the network, the phase says so. A halt is
 * not thrown here. The track before has landed, and the tails see the halt themselves and end.
 */
internal suspend fun UploadEngine.waitForTails(fewerThan: Int) {
    while (tails.size >= fewerThan) {
        try {
            checkpoint(betweenTracks = false)
        } catch (_: Halted) {
            // The tails see it too.
        }
        // The checkpoint can wait. A tail that ends during that wait wakes that wait, not the next one, so the count is
        // read again here.
        if (tails.size < fewerThan) return
        // No time limit: a tail pokes when it ends, and a wait for the network is the checkpoint's.
        waitForChange(null)
    }
}

/** Ends the lanes before the run ends: the tails, the track read ahead and the report sender. The next run clears the
 * work folder, which is safe only because nothing of this run uses it by then. Runs where it cannot be cancelled. */
internal suspend fun UploadEngine.endLanes() {
    // Each tail waits for the one before it, so the last one ends last.
    while (true) {
        val last = tails.lastOrNull() ?: break
        last.job.join()
        // A tail that was cancelled before it started never ended itself.
        tailEnded(last)
    }
    dropAhead()
    reportSending?.join()
    reportSending = null
}

/** Sends the full batches of reports in a job of its own, so a slow answer does not hold up a track or a tail. One
 * sender at a time. What is left is sent when the run ends ([sendReports]). */
internal fun UploadEngine.sendFullReports() {
    if (reportSending != null || reports.size < REPORT_BATCH) return
    reportSending = scope.launch {
        while (reports.size >= REPORT_BATCH && sendReportBatch()) Unit
        reportSending = null
    }
}

/** Sends every waiting report, a batch at a time, after the full batches the sender has. It does not wait: while the
 * network does not allow it, or after sign-out, the reports stay for later. */
internal suspend fun UploadEngine.sendReports() {
    reportSending?.join()
    while (reports.isNotEmpty() && sendReportBatch()) Unit
}

/** Sends the next batch. A batch that fails is dropped, not the tracks. False when nothing may be sent now. */
private suspend fun UploadEngine.sendReportBatch(): Boolean {
    if (wanted == Wanted.Ended || blocker(betweenTracks = false) != null) return false
    val batch = List(minOf(REPORT_BATCH, reports.size)) { reports.removeFirst() }
    orNull { cloud.reportFingerprints(batch) }
    return true
}
