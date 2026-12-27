package com.rpm.player.phone.upload

/**
 * When the wall is read again while an upload adds tracks, so a record appears once its first track is in rpm cloud.
 * The first track reads the wall at once. After that the wall is read at most once in [GAP_MS], and at once when the
 * upload is through. A read never starts while one runs: a track that comes in during a read is read after it.
 *
 * **The gap is long because a read is the whole listing.** A large account's listing is many pages of 2000 tracks; 24
 * pages are about 11 MB. On Wi-Fi the read shares the air with the upload, and an upload that runs during a read goes at
 * about half its speed.
 *
 * The owner runs what each call returns: [Next.Read] reads the wall and then calls [readEnded], [Next.Wait] waits and
 * then calls [waited]. Times are in milliseconds of one clock. The iPhone's `WallRefresh`.
 */
class WallRefresh {
    sealed interface Next {
        data object Read : Next
        data class Wait(val ms: Long) : Next
        data object None : Next
    }

    private var running = false
    private var waiting = false

    /** A track came in that no read has seen yet. */
    private var owed = false

    /** The upload is through and no read has seen it yet. Such a read does not wait for the gap. */
    private var owedEnd = false

    /** When the last read started. */
    private var last: Long? = null

    /** Tracks came in. [finished] is true when the upload is through. */
    fun landed(finished: Boolean, now: Long): Next {
        owed = true
        if (finished) owedEnd = true
        return next(now)
    }

    fun readEnded(now: Long): Next {
        running = false
        return next(now)
    }

    fun waited(now: Long): Next {
        waiting = false
        return next(now)
    }

    private fun next(now: Long): Next {
        if (!owed || running) return Next.None
        if (!owedEnd) {
            if (waiting) return Next.None
            val since = last?.let { now - it }
            if (since != null && since < GAP_MS) {
                waiting = true
                return Next.Wait(GAP_MS - since)
            }
        }
        running = true
        owed = false
        owedEnd = false
        last = now
        return Next.Read
    }

    companion object {
        const val GAP_MS = 60_000L
    }
}

/**
 * The rate the audio was sent at lately, for "about 35 minutes left".
 *
 * It is fed the snapshot's `sentBytes`, which counts from the start of a run. The rate is taken over the last 60
 * seconds. A stretch of more than 30 seconds without a byte (a pause, a wait for Wi-Fi) starts it again, so a pause does
 * not make the time left grow; so does a count that goes down, which is a new run. There is no rate until 10 seconds of
 * sending have been seen. The iPhone's `RateMeter`.
 */
class RateMeter {
    private class Sample(val sent: Long, val at: Long)

    private val samples = ArrayDeque<Sample>()

    /** When the count last grew. */
    private var lastGrowth: Long? = null

    fun note(sent: Long, at: Long) {
        val last = samples.lastOrNull()
        if (last != null && sent < last.sent) {
            samples.clear()
            lastGrowth = null
        } else if (last != null && sent > last.sent) {
            // The bytes before this sample were sent before the stretch without any.
            if (lastGrowth?.let { at - it > GAP_MS } == true) {
                samples.clear()
                samples += last
            }
            lastGrowth = at
        }
        samples += Sample(sent, at)
        samples.removeAll { at - it.at > WINDOW_MS }
    }

    /** The seconds the bytes left take at the rate seen, or null when there is no rate yet or nothing is left. */
    fun secondsLeft(bytesLeft: Long): Double? {
        val first = samples.firstOrNull() ?: return null
        val last = samples.last()
        if (bytesLeft <= 0 || last.at - first.at < LEAST_MS || last.sent <= first.sent) return null
        return bytesLeft / ((last.sent - first.sent) / ((last.at - first.at) / 1000.0))
    }

    private companion object {
        const val WINDOW_MS = 60_000L
        const val GAP_MS = 30_000L
        const val LEAST_MS = 10_000L
    }
}
