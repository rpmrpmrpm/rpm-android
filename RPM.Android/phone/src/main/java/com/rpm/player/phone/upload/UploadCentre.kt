package com.rpm.player.phone.upload

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.rpm.player.core.cloud.CloudQuota
import com.rpm.player.core.upload.QueuedPlaylist
import com.rpm.player.core.upload.QueuedTrack
import com.rpm.player.core.upload.UploadAlbums
import com.rpm.player.core.upload.UploadEngine
import com.rpm.player.core.upload.UploadSnapshot
import com.rpm.player.core.upload.UploadWaiting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * One account's upload, for the screens, and what keeps it going while the app is not on the screen.
 *
 * - On the screen the engine may start tracks (the permit).
 * - Off the screen it may while background work runs ([UploadBackground]). Without it, the track in progress goes on as
 *   long as the system lets the process run, and no new track starts.
 *
 * The screens read [snapshot], [done], [waiting] and [albums]. The wall is read again as tracks land ([WallRefresh]), so
 * a record appears once its first track is in rpm cloud. Everything here is on the main thread: the engine has its own.
 * The iPhone's `UploadCentre`.
 *
 * @param askBackground asks the system for background work. Called while the app is on the screen, where Android allows
 * it. It does nothing when the work runs already.
 * @param refreshWall reads the own shelf again and returns when it is read.
 */
class UploadCentre(
    val engine: UploadEngine,
    private val scope: CoroutineScope,
    private val askBackground: (UploadSnapshot) -> Unit,
    private val refreshWall: suspend () -> Unit,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {
    /** The engine's newest snapshot. */
    var snapshot by mutableStateOf(UploadSnapshot())
        private set

    /** The pick's tracks that are in rpm cloud, the newest first. */
    var done by mutableStateOf<List<UploadSnapshot.Done>>(emptyList())
        private set

    /** The pick's albums that still have tracks waiting. */
    var albums by mutableStateOf(UploadAlbums.NONE)
        private set

    /** The pick's tracks that still wait, the first [WAITING_ROWS_KEPT] of them as rows. */
    var waiting by mutableStateOf(UploadWaiting())
        private set

    /** The last track in progress, which the strip keeps between two tracks. */
    var lastTrack by mutableStateOf<UploadSnapshot.Current?>(null)
        private set

    /** The time left at the measured rate, null until there is a rate ([RateMeter]). Measured here and not in the
     * sheet, so the sheet has it as soon as it opens. */
    var secondsLeft by mutableStateOf<Double?>(null)
        private set

    /** What the upload strip shows, or null when no strip shows. */
    fun face(words: Words): StripFace? = StripFace.of(snapshot, lastTrack, words)

    private var active = false

    /** Background work runs for this upload. */
    private var held = false

    /** False until the first snapshot, which is where counting starts: tracks done before it did not land in this run
     * of the app. */
    private var seenFirst = false

    /** Counts the reads of the rows. A read applies only while it is the newest, so a slow read cannot put older rows
     * over newer ones. */
    private var rowsAsked = 0
    private val wall = WallRefresh()
    private val meter = RateMeter()
    private var ended = false
    private val watcher: Job

    init {
        // A stored queue goes on. Whether this or the permit comes first does not matter: the engine reads the permit at
        // each checkpoint.
        scope.launch { engine.start() }
        watcher = scope.launch { engine.snapshots.collect(::saw) }
    }

    fun cameToScreen() {
        active = true
        scope.launch { engine.setPermit(true) }
        if (snapshot.wantsBackground) askBackground(snapshot)
    }

    fun leftScreen() {
        active = false
        if (!held) scope.launch { engine.setPermit(false) }
    }

    /** Background work started. */
    fun backgroundBegan() {
        held = true
        scope.launch { engine.setPermit(true) }
    }

    /** Background work ended. [cutOff]: the system or the person ended it while the upload still wanted it. On the
     * screen the upload goes on with the screen's permit; off it, it pauses, and starts again by itself when the app
     * comes back. */
    fun backgroundEnded(cutOff: Boolean) {
        held = false
        if (active || ended) return
        scope.launch { if (cutOff) engine.systemPause() else engine.setPermit(false) }
    }

    /** Upload was pressed. Background work is asked for once the engine has the tracks, so the first snapshot it sees
     * shows this run and not the end of the last one. */
    suspend fun upload(tracks: List<QueuedTrack>, playlists: List<QueuedPlaylist>) {
        engine.add(tracks, playlists)
        readRows()
        askBackground(engine.snapshot())
    }

    /** Upload was pressed on the picker opened from a full store: the waiting tracks become the ones picked. */
    suspend fun choose(tracks: List<QueuedTrack>, playlists: List<QueuedPlaylist>) {
        engine.choose(tracks, playlists)
        readRows()
        askBackground(engine.snapshot())
    }

    fun pause() = act { engine.pause() }

    fun resume() = act {
        engine.resume()
        askBackground(engine.snapshot())
    }

    fun stop() = act {
        engine.stop()
        readRows()
    }

    fun tryAgain() = act {
        engine.tryAgain()
        readRows()
        askBackground(engine.snapshot())
    }

    /** The person closed a pick that is through, or it finished without problems and the strip left. */
    fun endPick() = act { engine.endPick() }

    fun changeOverMobileData(on: Boolean) = act {
        engine.setOverMobileData(on)
        // The background work names the kind of network it needs, so it is asked for again.
        if (active) engine.snapshot().let { if (it.wantsBackground) askBackground(it) }
    }

    /** A quota answer from elsewhere in the app. One with room starts a run that met a full store again. */
    fun quotaChanged(quota: CloudQuota) = act { engine.quotaChanged(quota) }

    /** Sign-out: the engine stops and nothing more is sent. */
    suspend fun end() {
        ended = true
        watcher.cancel()
        engine.end()
    }

    private fun act(work: suspend () -> Unit) {
        scope.launch { if (!ended) work() }
    }

    private fun saw(next: UploadSnapshot) {
        val before = snapshot
        snapshot = next
        if (active && next.wantsBackground && !before.wantsBackground) askBackground(next)
        lastTrack = stripTrack(lastTrack, next)
        meter.note(next.sentBytes, now())
        secondsLeft = meter.secondsLeft(next.bytesLeft)
        if (!seenFirst) {
            seenFirst = true
            readRows()
            return
        }

        val landedBefore = before.uploaded + before.known
        val landed = next.uploaded + next.known
        if (landed != landedBefore || next.total != before.total || next.failed.size != before.failed.size) readRows()
        val finished = next.phase == UploadSnapshot.Phase.Finished && before.phase != UploadSnapshot.Phase.Finished
        if (landed > landedBefore || finished) step(wall.landed(finished, now()))
    }

    /** They change only when a track lands or fails, or when a pick changes the queue, not with each snapshot, because
     * the queue can hold thousands of tracks. A pick picked again can keep the same count, so [upload] and [choose]
     * read them too and do not rely on the counts. */
    private fun readRows() {
        val asked = ++rowsAsked
        scope.launch {
            val nextDone = engine.doneRows()
            val nextWaiting = engine.waitingRows(WAITING_ROWS_KEPT)
            val nextAlbums = engine.albums()
            if (rowsAsked != asked) return@launch
            done = nextDone
            waiting = nextWaiting
            if (albums != nextAlbums) albums = nextAlbums
        }
    }

    /** Runs what [WallRefresh] asks for. Nothing runs after [end]: the wall then belongs to the next account, or to
     * none. */
    private fun step(next: WallRefresh.Next) {
        if (ended) return
        when (next) {
            WallRefresh.Next.None -> Unit
            WallRefresh.Next.Read -> scope.launch {
                refreshWall()
                step(wall.readEnded(now()))
            }
            is WallRefresh.Next.Wait -> scope.launch {
                delay(next.ms)
                step(wall.waited(now()))
            }
        }
    }

    companion object {
        const val WAITING_ROWS_KEPT = 50
    }
}
