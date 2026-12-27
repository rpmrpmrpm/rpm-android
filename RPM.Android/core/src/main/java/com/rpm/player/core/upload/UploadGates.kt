package com.rpm.player.core.upload

import com.rpm.player.core.upload.UploadSnapshot.Phase
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

// The gates every network call of a run passes. The person (pause, stop, the mobile-data switch, sign-out), the system
// (the network, background time) and the app (foreground or not) all arrive on their own schedule. The run does not
// react to each of them as it arrives: it reads the current state at a checkpoint before each call. A change only wakes
// a run that waits, so it reaches its next checkpoint.

/** Which lane of the run a call belongs to. The track lane sends one track at a time and shows what it does in the
 * phase. The tail lane sends what follows a track's `complete` while the next track sends, and leaves the phase alone. */
internal enum class Lane { Track, Tail }

/** An upload address that has expired, or would before the transfer starts. `init` is asked again. */
internal class AddressExpired : Exception()

/**
 * Runs before every network call. Throws [Halted] when the run must stop. Waits, with the phase set, while the phone is
 * offline or on mobile data with the switch off. Between tracks it also waits for the permit, so a track that has
 * started finishes while the app is in the background.
 */
internal suspend fun UploadEngine.checkpoint(betweenTracks: Boolean) {
    var replaced: Phase? = null
    try {
        while (true) {
            haltIfWanted()
            val wait = blocker(betweenTracks) ?: return
            if (replaced == null) replaced = phase
            phase = wait
            waitForChange(null)
        }
    } finally {
        if (replaced != null && wanted == Wanted.Run) phase = replaced
    }
}

internal fun UploadEngine.haltIfWanted() {
    if (wanted != Wanted.Run) throw Halted()
}

/** What the next call must wait for, or null when it may go. */
internal fun UploadEngine.blocker(betweenTracks: Boolean): Phase? {
    val now = reach.value
    return when {
        !now.isOnline -> Phase.WaitingNetwork
        now.costsData && !queue.overMobileData -> Phase.WaitingWifi
        betweenTracks && !permit -> Phase.WaitingForeground
        else -> null
    }
}

/** Returns at the next change ([poke]), or when [limit] milliseconds have passed. */
internal suspend fun UploadEngine.waitForChange(limit: Long?) {
    val waker = CompletableDeferred<Unit>()
    // Added on the lane before it suspends, so a change that arrives next cannot be missed.
    wakers += waker
    val timer = limit?.let {
        scope.launch {
            sleep(it)
            waker.complete(Unit)
        }
    }
    try {
        waker.await()
    } finally {
        wakers -= waker
        timer?.cancel()
    }
}

/** Wakes every wait. */
internal fun UploadEngine.poke() {
    for (waker in wakers.toList()) waker.complete(Unit)
}

/**
 * The checkpoint of the tail lane: as [checkpoint] inside a track, without the phase.
 *
 * **It does not touch the phase.** [checkpoint] sets the phase to its wait and puts the earlier phase back when the wait
 * ends. Two lanes that both did that, waiting at the same time, would each put back the other's wait, and the phase
 * would stay on a wait that has ended.
 */
internal suspend fun UploadEngine.tailCheckpoint() {
    while (true) {
        haltIfWanted()
        if (blocker(betweenTracks = false) == null) return
        waitForChange(null)
    }
}

/** Cancels every PUT in flight and wakes a run that waits, so the run reaches a checkpoint. A JSON call already sent is
 * not cancelled: it finishes, and a `complete` that answered is kept. The store keeps nothing of a PUT that did not
 * finish, and `init` asks for it again. */
internal fun UploadEngine.halt() {
    cancelPuts()
    poke()
}

/** Cancels every PUT in flight, the track's and the tail's, and marks each as cancelled by the engine. */
internal fun UploadEngine.cancelPuts() {
    for (put in puts) {
        put.cancelled = true
        put.sending.cancel()
    }
}

/** A network change. A PUT the network no longer allows is cancelled: it could go on over mobile data, and one that
 * waits for the line can outlive its address. The track waits at its next checkpoint and uses no try. */
internal fun UploadEngine.networkChanged() {
    if (blocker(betweenTracks = false) != null) cancelPuts()
    poke()
}

/**
 * A PUT that pause, stop, sign-out and a network that no longer allows it can cancel; such a cancellation throws
 * [CancelledByEngine]. [usableUntil] is when the address stops being usable, or null for a best-effort send that may
 * fail: it is checked after the checkpoint, because the checkpoint can wait for Wi-Fi longer than the address lives.
 */
internal suspend fun UploadEngine.transfer(
    file: File,
    address: String,
    contentType: String,
    checksum: String?,
    usableUntil: Long?,
    lane: Lane,
    progress: (Double) -> Unit = {},
) {
    when (lane) {
        Lane.Track -> checkpoint(betweenTracks = false)
        Lane.Tail -> tailCheckpoint()
    }
    if (usableUntil != null && now() >= usableUntil) throw AddressExpired()
    val put = Put(scope.async { transfers.put(file, address, contentType, checksum, progress) })
    puts += put
    try {
        put.sending.await()
    } catch (e: CancellationException) {
        // A cancelled run ends here. Otherwise it was the PUT that was cancelled, and not the run.
        currentCoroutineContext().ensureActive()
        throw if (put.cancelled) CancelledByEngine() else IOException("The transfer was cancelled.")
    } finally {
        puts -= put
        put.sending.cancel()
    }
}
