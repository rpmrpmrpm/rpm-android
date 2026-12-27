package com.rpm.player.core.upload

import com.rpm.player.core.cloud.CloudQuota
import com.rpm.player.core.cloud.FingerprintReport
import com.rpm.player.core.net.Reach
import com.rpm.player.core.upload.UploadSnapshot.Phase
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The audio and tags of a queued track, ready for the canonical copy. */
class PreparedTrack(
    val audio: File,
    /** The extension the track is stored under, with the dot (".m4a"). */
    val extension: String,
    /** The size of the person's file, as the store records it. */
    val originalSize: Long,
    val tags: TrackTags,
    val cover: Picture?,
    /** The play counter in the file's tags ([PlayCounter]), 0 for none. */
    val plays: Int = 0,
    /** Ends access to the source. The engine calls it once the canonical copy is made, or when the track fails before
     * that. */
    val close: () -> Unit = {},
)

/** Gets a queued track's audio and tags from where it lives: the music library, or a picked file. */
fun interface TrackReader {
    /** Writes what it needs into [folder], which the engine removes when the track is through. Throws
     * [SourceUnreadable] when the file is gone or cannot be read. */
    suspend fun prepare(track: QueuedTrack, folder: File): PreparedTrack
}

class SourceUnreadable(message: String) : Exception(message)

/** The store has no room for the track. The run stops; [needed] is the size of the track that met it. */
internal class StorageFull(val needed: Long) : Exception()

/** The run must stop here, because [UploadEngine.wanted] is no longer [Wanted.Run]. */
internal class Halted : Exception()

/**
 * The engine cancelled this PUT itself (pause, stop, sign-out, a network the PUT may not use), so it says nothing about
 * the track and uses no try.
 */
internal class CancelledByEngine : Exception()

/** What the person, the system and the app have asked the run to do. */
internal enum class Wanted {
    Run,
    PausedByPerson,
    PausedBySystem,

    /** The run drops what has not started and ends. */
    Stopped,

    /** The account signed out. Nothing more is sent. */
    Ended,
}

/**
 * Uploads one account's queue from this phone into rpm cloud, track by track, as the web importer and the iPhone app
 * (`UploadEngine` there) do. It reaches the server only through [cloud], which holds that account's token, and keeps
 * the queue in [store].
 *
 * **Everything runs on one lane.** All state is read and changed on [lane], which runs one thing at a time, so a call
 * from a screen and the run never see each other's half-done change. A suspended call leaves the lane free: other work
 * runs in between, so the state is read again after each one.
 *
 * The engine is split over four files: this one has what the person, the system and the app ask for, and the run;
 * `UploadGates.kt` the checkpoints; `UploadLanes.kt` the reading ahead and the tails; `UploadTrack.kt` one track;
 * `UploadPlaylists.kt` the playlists and the play counts.
 */
class UploadEngine(
    private val account: String,
    internal val cloud: UploadCloud,
    internal val media: UploadMedia,
    internal val reader: TrackReader,
    internal val transfers: Transfers,
    internal val reach: StateFlow<Reach>,
    internal val store: UploadStore,
    /** Where each track's working files go while it is in progress. */
    internal val work: File,
    /** Added to a playlist's name when the name is taken. */
    internal val playlistLabel: String,
    /** The device id that play counts from files' tags are stored under. */
    internal val playsDevice: String,
    internal val now: () -> Long = System::currentTimeMillis,
    internal val sleep: suspend (Long) -> Unit = { delay(it) },
    internal val mint: () -> String = { UUID.randomUUID().toString() },
) {
    internal val lane = Dispatchers.Default.limitedParallelism(1)
    internal val scope = CoroutineScope(SupervisorJob() + lane)

    internal var queue: UploadQueue = store.load()
        set(value) {
            field = value
            tally = UploadSnapshot.Tally(value)
            publish()
        }
    private var tally = UploadSnapshot.Tally(queue)

    /** What the account holds: the listing at the start of the run, and every track the run completes. */
    internal var holdings = Holdings()

    /** When [holdings] was last read from the account's listing. See [readHoldings]. */
    private var listedAt: Long? = null

    /** Null when it could not be read; the server then refuses a track that does not fit. */
    internal var quota: CloudQuota? = null
        set(value) {
            field = value
            publish()
        }

    /** The covers sent in this run, by key. */
    internal val coversDone = HashSet<String>()

    /** Fingerprint reports waiting to be sent. */
    internal val reports = ArrayDeque<FingerprintReport>()

    /** Sends the full batches of reports while the tracks go on. */
    internal var reportSending: Job? = null

    /** The canonical size of the track in progress, for a full store the server reports. */
    internal var sizeInProgress: Long? = null

    internal var wanted = if (queue.pausedByPerson) Wanted.PausedByPerson else Wanted.Run

    /** True while the app is in the foreground or its background work runs. A new track starts only then. */
    internal var permit = false
    internal var runTask: Job? = null

    /** The PUTs in flight: the track's file and a tail's file can send at the same time. */
    internal val puts = HashSet<Put>()

    /** The next track, read and copied while the current one sends. */
    internal var ahead: Ahead? = null

    /** The tails that run or wait, in the order they run. */
    internal val tails = mutableListOf<TailJob>()
    internal val wakers = mutableListOf<CompletableDeferred<Unit>>()

    internal var phase: Phase = restingPhase(queue)
        set(value) {
            field = value
            publish()
        }
    internal var current: UploadSnapshot.Current? = null
        set(value) {
            field = value
            publish()
        }

    /** The audio sent in this run by PUTs that finished, and the part of the one in flight. */
    internal var sentDone = 0L
    internal var inFlight = 0L
        set(value) {
            field = value
            publish()
        }
    private var startedBefore = false

    private val feed = MutableStateFlow(snapshotNow())

    /** What the upload is doing. A slow reader gets the newest and may miss some in between. */
    val snapshots: StateFlow<UploadSnapshot> = feed.asStateFlow()

    /** A pause shows at once. The run itself stops only at its next checkpoint, after the step in progress (a
     * canonical copy or a JSON call), and [phase] says what it does until then. */
    private fun snapshotNow(): UploadSnapshot = UploadSnapshot.of(
        tally,
        phase = when (wanted) {
            Wanted.PausedByPerson -> Phase.PausedByPerson
            Wanted.PausedBySystem -> Phase.PausedBySystem
            else -> phase
        },
        current = current,
        sentBytes = sentDone + inFlight,
        inFlight = inFlight,
        quota = quota,
        finishing = tails.isNotEmpty(),
    )

    // [feed] is set after the properties above, whose first values do not go through their setters.
    internal fun publish() {
        feed.value = snapshotNow()
    }

    /** The state as it is on the lane, after everything asked before this call. */
    suspend fun snapshot(): UploadSnapshot = onLane { snapshotNow() }

    private suspend fun <T> onLane(work: suspend CoroutineScope.() -> T): T = withContext(lane, work)

    private fun want(next: Wanted) {
        wanted = next
        publish()
    }

    // ── what the person, the system and the app ask for ──

    /**
     * Arranges the new tracks, adds them after the queue and starts.
     *
     * With no track waiting, the tracks start a new pick, which the screens count from ([UploadQueue.pickStart]); while
     * tracks wait, they join the pick that is running. A track of the pick already is not added again. A track of an
     * earlier pick is taken out of it and waits again in this one, as a new track: a song the account still holds is
     * found as "already there", and one that was deleted from rpm cloud is uploaded again. It gets no rpm id of its
     * earlier upload, because a copy under the track's own id counts as its own upload finishing, not as one the
     * account held. A playlist that is queued already takes the new members and keeps what was made.
     */
    suspend fun add(tracks: List<QueuedTrack>, playlists: List<QueuedPlaylist> = emptyList()) = onLane { addNow(tracks, playlists) }

    private fun addNow(tracks: List<QueuedTrack>, playlists: List<QueuedPlaylist>) {
        if (wanted == Wanted.Ended) return
        startedBefore = true
        val before = if (queue.hasWaiting) queue else queue.copy(pickStart = queue.tracks.size)
        val inPick = before.pick.mapTo(HashSet()) { it.id }
        val fresh = tracks.filter { inPick.add(it.id) }
        val freshIds = fresh.mapTo(HashSet()) { it.id }
        val kept = before.tracks.filter { it.id !in freshIds }
        val lists = before.playlists.toMutableList()
        for (playlist in playlists) {
            val at = lists.indexOfFirst { it.sourceId == playlist.sourceId }
            if (at < 0) lists += playlist else lists[at] = playlist.copy(playlistId = lists[at].playlistId, entries = lists[at].entries)
        }
        queue = before.copy(
            tracks = kept + UploadOrder.arrange(fresh),
            playlists = lists,
            pausedByPerson = false,
            // A track taken out was before the pick: one in the pick is not fresh.
            pickStart = before.pickStart - (before.tracks.size - kept.size),
        )
        store.save(queue)
        want(Wanted.Run)
        startRun()
    }

    /** Continues a stored queue: at launch and after sign-in. */
    suspend fun start() = onLane {
        if (wanted == Wanted.Ended) return@onLane
        if (!startedBefore) {
            startedBefore = true
            clearWork()
        }
        if (queue.pausedByPerson) {
            want(Wanted.PausedByPerson)
            if (runTask == null) phase = Phase.PausedByPerson
        } else {
            startRun()
        }
    }

    /** By the person. Kept across launches. */
    suspend fun pause() = onLane {
        if (wanted == Wanted.Ended) return@onLane
        want(Wanted.PausedByPerson)
        queue = queue.copy(pausedByPerson = true)
        store.save(queue)
        halt()
        if (runTask == null) phase = Phase.PausedByPerson
    }

    /** The system ended the background work. The run starts again by itself when the app is in the foreground. Not kept
     * across launches. */
    suspend fun systemPause() = onLane {
        if (wanted != Wanted.Run) return@onLane
        want(Wanted.PausedBySystem)
        halt()
        if (runTask == null) phase = Phase.PausedBySystem
    }

    suspend fun resume() = onLane {
        if (wanted == Wanted.Ended) return@onLane
        want(Wanted.Run)
        queue = queue.copy(pausedByPerson = false)
        store.save(queue)
        poke()
        startRun()
    }

    /** Drops every track that has not started. What is in rpm cloud stays, and so do failed tracks and playlists that
     * were made. The track in progress is dropped too unless its `complete` answers. */
    suspend fun stop() = onLane {
        if (wanted == Wanted.Ended) return@onLane
        val inProgress = current?.trackId
        queue = queue.copy(
            tracks = queue.tracks.filter { it.state != TrackState.Waiting || it.id == inProgress },
            playlists = queue.playlists.filter { it.playlistId != null },
            pausedByPerson = false,
            neededBytes = null,
        )
        store.save(queue)
        if (runTask != null) {
            want(Wanted.Stopped)
            halt()
        } else {
            want(Wanted.Run)
            phase = restingPhase(queue)
        }
    }

    /** Failed tracks of the pick that the same file may pass go back to waiting. */
    suspend fun tryAgain() = onLane {
        if (wanted == Wanted.Ended) return@onLane
        queue = queue.copy(
            tracks = queue.tracks.mapIndexed { at, track ->
                val failed = track.state as? TrackState.Failed
                if (at >= queue.pickStart && failed != null && !failed.permanent) track.copy(state = TrackState.Waiting) else track
            },
        )
        store.save(queue)
        startRun()
    }

    /** What the person picked again, from the waiting tracks: those not among [tracks] are dropped, the one in progress
     * stays, and the rest of [tracks] is added as [add] adds it. The room a full store waited for was for a track that
     * may be dropped now, so the run starts again and checks the room for its next track. */
    suspend fun choose(tracks: List<QueuedTrack>, playlists: List<QueuedPlaylist> = emptyList()) = onLane {
        if (wanted == Wanted.Ended) return@onLane
        val picked = tracks.mapTo(HashSet()) { it.id }
        val inProgress = current?.trackId
        queue = queue.copy(
            tracks = queue.tracks.filter { it.state != TrackState.Waiting || it.id == inProgress || it.id in picked },
            neededBytes = null,
        )
        store.save(queue)
        addNow(tracks, playlists)
    }

    /** The person closed a pick that is through: the screens count nothing until the next one. The tracks stay in the
     * queue, so playlists still find them. Nothing happens while a track waits. */
    suspend fun endPick() = onLane {
        if (wanted == Wanted.Ended || queue.hasWaiting || queue.pickStart == queue.tracks.size) return@onLane
        queue = queue.copy(pickStart = queue.tracks.size)
        store.save(queue)
    }

    /** The tracks that wait to be uploaded, in the queue's order. "Choose what to upload" starts from them. */
    suspend fun waitingTracks(): List<QueuedTrack> = onLane { queue.tracks.filter { it.state == TrackState.Waiting } }

    /** The pick's tracks that are in rpm cloud, the newest first. */
    suspend fun doneRows(): List<UploadSnapshot.Done> = onLane {
        queue.pick.asReversed().mapNotNull { track ->
            (track.state as? TrackState.Done)?.let { UploadSnapshot.Done(track.id, track.shownTitle, track.facts?.artist, it.track.known) }
        }
    }

    /** The pick's tracks that wait, in the order they are sent: the first [limit] as rows, and the count of all. */
    suspend fun waitingRows(limit: Int): UploadWaiting = onLane {
        val waiting = queue.pick.filter { it.state == TrackState.Waiting }
        UploadWaiting(
            rows = waiting.take(limit).map { UploadWaiting.Row(it.id, it.shownTitle, it.facts?.artist, maxOf(0, it.facts?.bytes ?: 0)) },
            count = waiting.size,
        )
    }

    /** The albums of the pick that are still being uploaded, for the line under them on the wall. */
    suspend fun albums(): UploadAlbums = onLane { UploadAlbums(queue.pick) }

    /** Turned off on mobile data, it also cancels the PUT that is sending: that request was allowed to use mobile data
     * and would send the rest of the file over it. The track waits for Wi-Fi and uses no try. */
    suspend fun setOverMobileData(on: Boolean) = onLane {
        if (wanted == Wanted.Ended) return@onLane
        queue = queue.copy(overMobileData = on)
        store.save(queue)
        if (!on && reach.value.costsData) cancelPuts()
        poke()
    }

    /** A quota answer from elsewhere in the app. One with room for the track that met a full store starts the run
     * again. */
    suspend fun quotaChanged(said: CloudQuota) = onLane {
        if (wanted == Wanted.Ended) return@onLane
        quota = said
        val needed = queue.neededBytes
        if (needed == null || !hasRoom(said, needed)) return@onLane
        queue = queue.copy(neededBytes = null)
        store.save(queue)
        startRun()
    }

    /** True while the app is in the foreground or its background work runs. A new track starts only then. */
    suspend fun setPermit(mayStartTracks: Boolean) = onLane {
        if (wanted == Wanted.Ended) return@onLane
        permit = mayStartTracks
        poke()
        if (mayStartTracks && wanted == Wanted.PausedBySystem) {
            want(Wanted.Run)
            startRun()
        }
    }

    /** Sign-out: stops, waits for the run to end and keeps the queue. Nothing is sent afterwards. */
    suspend fun end() = onLane {
        want(Wanted.Ended)
        halt()
        // The JSON call or wait in progress ends now too, so a sign-out does not wait for it. A `complete` cut off here
        // is found by the track's own id on the next run. A media module call runs to its end. The tails, the track
        // read ahead and the report sender are jobs of their own, so they are cancelled one by one; the run waits for
        // each before it ends.
        runTask?.cancel()
        for (tail in tails) tail.job.cancel()
        ahead?.ready?.cancel()
        reportSending?.cancel()
        settled()
    }

    /** Returns when no run is going. */
    internal suspend fun settled() = onLane {
        while (true) {
            val task = runTask ?: return@onLane
            task.join()
            // A run that was cancelled before it started never cleared itself.
            if (runTask === task) runTask = null
        }
    }

    internal fun track(id: String): QueuedTrack? = queue.tracks.firstOrNull { it.id == id }

    /** Changes one track and keeps the change before anything else happens. */
    internal fun change(id: String, body: (QueuedTrack) -> QueuedTrack) {
        val at = queue.tracks.indexOfFirst { it.id == id }
        if (at < 0) return
        val next = body(queue.tracks[at])
        queue = queue.copy(tracks = queue.tracks.toMutableList().also { it[at] = next })
        store.save(queue, next)
    }

    // ── the run ──

    /** Starts a run when one is wanted, none is going and there is something to do. Otherwise the phase says why nothing
     * happens. */
    private fun startRun() {
        if (runTask != null) return
        when (wanted) {
            Wanted.Run -> {
                if (!queue.hasWaiting && !hasPendingPlaylist()) {
                    phase = restingPhase(queue)
                    return
                }
                // Shown at once, so no snapshot taken after this still shows the last run's end. The background work
                // ends at the first settled snapshot it sees.
                phase = Phase.Checking
                runTask = scope.launch { run() }
            }
            Wanted.PausedByPerson -> phase = Phase.PausedByPerson
            Wanted.PausedBySystem -> phase = Phase.PausedBySystem
            Wanted.Stopped, Wanted.Ended -> Unit
        }
    }

    private suspend fun run() {
        clearWork()
        val listener = scope.launch { reach.collect { networkChanged() } }
        sentDone = 0
        try {
            var listed = false
            do {
                if (queue.hasWaiting) {
                    if (!listed) {
                        readHoldings()
                        listed = true
                    }
                    uploadWaiting()
                }
                playlistStep()
            } while (queue.hasWaiting)
            // The upload is through when the work after its last tracks is. A pause or a stop during that wait ends the
            // run as halted, as at any other checkpoint.
            waitForTails(fewerThan = 1)
            haltIfWanted()
            phase = Phase.Finished
        } catch (full: StorageFull) {
            queue = queue.copy(neededBytes = full.needed)
            store.save(queue)
            phase = Phase.StorageFull
            try {
                playlistStep()
            } catch (_: Halted) {
                // What was asked is applied below.
            }
        } catch (_: Halted) {
            halted()
        } finally {
            // On every path, a cancelled run's too: the account may be signing out, and the next run and the next
            // account rely on nothing of this one being left.
            withContext(NonCancellable) { wrapUp(listener) }
        }
    }

    private suspend fun wrapUp(listener: Job) {
        current = null
        inFlight = 0
        // The network listener still runs, so a tail that waits for the network sees it come back.
        endLanes()
        listener.cancel()
        if (wanted != Wanted.Ended) {
            flushPlays()
            sendReports()
        }
        runTask = null
        // What was asked while the run was ending (its last sends above) is applied now, from `wanted`, as if it came
        // after the run: a stop, a pause, or a resume, an add or room in the store.
        when (wanted) {
            Wanted.Stopped -> halted()
            Wanted.PausedByPerson -> phase = Phase.PausedByPerson
            Wanted.PausedBySystem -> phase = Phase.PausedBySystem
            Wanted.Run -> if (queue.neededBytes == null && queue.hasWaiting) startRun()
            Wanted.Ended -> Unit
        }
    }

    /** The run met [Halted]. */
    private fun halted() {
        when (wanted) {
            Wanted.PausedByPerson -> phase = Phase.PausedByPerson
            Wanted.PausedBySystem -> phase = Phase.PausedBySystem
            Wanted.Stopped -> {
                queue = queue.copy(tracks = queue.tracks.filter { it.state != TrackState.Waiting })
                store.save(queue)
                want(Wanted.Run)
                phase = restingPhase(queue)
            }
            Wanted.Run, Wanted.Ended -> Unit
        }
    }

    /** Removes the work folders of tracks that are not in progress: those of an earlier launch that ended during a
     * track. Called only while no track is in progress. */
    private fun clearWork() {
        work.deleteRecursively()
    }

    /**
     * The account's listing, asked again after 5, 10, 20 and then every 60 seconds while it fails, and at once on a
     * network change. Then the quota, which stays unknown when it cannot be read.
     *
     * A listing read less than [LISTING_KEPT] ago is used again: a large account's listing takes many pages, and a run
     * starts again after each pause by the system. The tracks this engine uploads are added to the holdings as they
     * land, so within that time only a song that another device uploaded can be missed by name. Its copy by hash is
     * still found by the server.
     */
    private suspend fun readHoldings() {
        phase = Phase.Checking
        var failures = 0
        while (listedAt?.let { now() - it < LISTING_KEPT } != true) {
            checkpoint(betweenTracks = false)
            val tracks = orNull { cloud.ownTracks() }
            if (tracks != null) {
                holdings = withContext(Dispatchers.Default) { Holdings(tracks) }
                listedAt = now()
            } else {
                phase = Phase.WaitingListing
                waitForChange(listingDelay(failures++))
            }
        }
        phase = Phase.Checking
        // The tracks this queue has finished, so a second copy of their audio is found even when the listing was read
        // before they were uploaded.
        for (track in queue.tracks) {
            val done = (track.state as? TrackState.Done)?.track ?: continue
            if (holdings.copies(done.sha256).none { it.rpmId == done.rpmId }) holdings.add(done.sha256, done.copy, done.song)
        }
        coversDone.clear()
        checkpoint(betweenTracks = false)
        // A read that fails keeps the quota known before it. The run then goes on as if there is room: the server
        // refuses the track if the store is still full.
        val read = orNull { cloud.quota() }
        if (read != null) quota = read
        val needed = queue.neededBytes ?: return
        if (read != null && !hasRoom(read, needed)) throw StorageFull(needed)
        queue = queue.copy(neededBytes = null)
        store.save(queue)
    }

    private suspend fun uploadWaiting() {
        phase = Phase.Uploading
        while (true) {
            val next = queue.tracks.firstOrNull { it.state == TrackState.Waiting } ?: return
            dropAheadUnlessWaiting()
            checkpoint(betweenTracks = true)
            // The queue may have changed during the wait.
            val track = track(next.id)?.takeIf { it.state == TrackState.Waiting } ?: continue
            current = UploadSnapshot.Current(track.id, track.shownTitle, track.facts?.artist, sending = false, fraction = 0.0)
            uploadWithTries(track.id)
            current = null
            sendPlaysWhenDue(track)
        }
    }

    internal companion object {
        /** How long a listing that was read is used for the runs that follow. */
        const val LISTING_KEPT = 30 * 60_000L

        fun listingDelay(failures: Int): Long = listOf(5_000L, 10_000L, 20_000L).getOrElse(failures) { 60_000L }

        fun hasRoom(quota: CloudQuota, needed: Long): Boolean = quota.unlimited || quota.quotaBytes - quota.usedBytes >= needed

        /** The phase while no run is going. */
        fun restingPhase(queue: UploadQueue): Phase = when {
            !queue.hasWaiting -> if (queue.tracks.isEmpty()) Phase.Idle else Phase.Finished
            queue.pausedByPerson -> Phase.PausedByPerson
            queue.neededBytes != null -> Phase.StorageFull
            else -> Phase.Idle
        }
    }
}

/** A PUT in flight. [cancelled] is set by the engine before it cancels the job. */
internal class Put(val sending: Deferred<Unit>) {
    var cancelled = false
}
