package com.rpm.player.core.upload

import com.rpm.player.core.cloud.CloudPlaylist
import com.rpm.player.core.cloud.PlaylistPut
import com.rpm.player.core.cloud.PlaylistWrite
import com.rpm.player.core.cloud.TrackPlaysEntry
import kotlinx.coroutines.CancellationException

// The music library's playlists, made again in rpm cloud with the tracks that are there, as the web's import does it.
// The first time, a playlist is created; a name the account already uses at the top gets the label in brackets. A
// playlist another device made from the same list is linked instead of made a second time. Later, new tracks are put in
// their places while the playlist is still exactly what this queue wrote, and added to the end once the person has
// changed it. Nothing the person did is undone.

internal object PlaylistRules {
    const val TRIES = 3

    /** The rpm ids of the members that are done, in the playlist's order, with repeats. A member that failed or still
     * waits is left out. */
    fun resolved(playlist: QueuedPlaylist, rpmIds: Map<String, String>): List<String> = playlist.members.mapNotNull(rpmIds::get)

    /** What [resolved] holds beyond [entries], counted with repeats. */
    fun fresh(resolved: List<String>, entries: List<String>): List<String> {
        val left = entries.groupingBy { it }.eachCount().toMutableMap()
        return resolved.filter { id ->
            val count = left[id] ?: 0
            if (count > 0) left[id] = count - 1
            count == 0
        }
    }

    /** Whether the playlist step has anything to do for this playlist. A playlist is made once one of its tracks is in
     * rpm cloud, so one whose tracks all failed is not made empty. */
    fun pending(playlist: QueuedPlaylist, rpmIds: Map<String, String>): Boolean {
        val resolved = resolved(playlist, rpmIds)
        return if (playlist.playlistId == null) resolved.isNotEmpty() else fresh(resolved, playlist.entries).isNotEmpty()
    }

    /** The account's playlist that another device made from this list: at the top, under this name or with the label in
     * brackets, without regard to case, holding exactly these tracks in this order. */
    fun twin(name: String, ids: List<String>, label: String, existing: List<CloudPlaylist>): CloudPlaylist? = existing.firstOrNull {
        it.folder.isEmpty() && it.trackIds == ids && (it.name.equals(name, ignoreCase = true) || it.name.equals("$name ($label)", ignoreCase = true))
    }

    fun isTaken(name: String, existing: List<CloudPlaylist>): Boolean =
        existing.any { it.folder.isEmpty() && it.name.equals(name, ignoreCase = true) }
}

/** The rpm id of every done track, by queue id. */
private fun UploadEngine.doneIds(): Map<String, String> =
    queue.tracks.mapNotNull { track -> (track.state as? TrackState.Done)?.let { track.id to it.track.rpmId } }.toMap()

internal fun UploadEngine.hasPendingPlaylist(): Boolean {
    if (queue.playlists.isEmpty()) return false
    val ids = doneIds()
    return queue.playlists.any { PlaylistRules.pending(it, ids) }
}

/** Creates, links or fills in each playlist. Best effort: a playlist that fails is tried again in the next run. Throws
 * only [Halted]. */
internal suspend fun UploadEngine.playlistStep() {
    if (!hasPendingPlaylist()) return
    val rpmIds = doneIds()
    checkpoint(betweenTracks = false)
    // Without the account's playlists a twin cannot be found, so nothing is made.
    val existing = orNull { cloud.ownPlaylists() } ?: return
    for (sourceId in queue.playlists.map { it.sourceId }) {
        // Read again each time: a stop may have dropped it during the call before.
        val playlist = queue.playlists.firstOrNull { it.sourceId == sourceId } ?: continue
        if (!PlaylistRules.pending(playlist, rpmIds)) continue
        try {
            settle(playlist, PlaylistRules.resolved(playlist, rpmIds), existing)
        } catch (e: Halted) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Tried again in the next run.
        }
    }
}

private suspend fun UploadEngine.settle(playlist: QueuedPlaylist, resolved: List<String>, existing: List<CloudPlaylist>) {
    val made = playlist.playlistId
    if (made != null) {
        val node = existing.firstOrNull { it.playlistId == made }
        if (node == null) {
            // The person removed it. There is nothing to fill in.
            queue = queue.copy(playlists = queue.playlists.filter { it.sourceId != playlist.sourceId })
            store.save(queue)
            return
        }
        val fresh = PlaylistRules.fresh(resolved, playlist.entries)
        val whole = fillIn(node, playlist.entries, resolved, fresh) ?: return
        note(playlist.sourceId, made, if (whole) resolved else playlist.entries + fresh)
        return
    }

    val name = filled(playlist.name) ?: playlistLabel
    val twin = PlaylistRules.twin(name, resolved, playlistLabel, existing)
    if (twin != null) {
        note(playlist.sourceId, twin.playlistId, resolved)
        return
    }
    val shown = if (PlaylistRules.isTaken(name, existing)) "$name ($playlistLabel)" else name
    val id = mint()
    checkpoint(betweenTracks = false)
    // Zero says nothing may be stored under this id yet.
    if (cloud.putPlaylist(id, PlaylistWrite(shown, resolved, emptyList(), ifUnchangedSince = 0)) is PlaylistPut.Written) {
        note(playlist.sourceId, id, resolved)
    }
}

/**
 * Puts the new tracks in: the [whole] list while the stored list is still what this queue [made], else [fresh] on the
 * end. The check runs on the list as it is when it is written, so a change made on another device meanwhile is kept.
 * Returns whether it became the whole list, or null when it was not written.
 */
private suspend fun UploadEngine.fillIn(node: CloudPlaylist, made: List<String>, whole: List<String>, fresh: List<String>): Boolean? {
    var current = node
    repeat(PlaylistRules.TRIES) {
        val untouched = current.trackIds == made
        checkpoint(betweenTracks = false)
        val write = PlaylistWrite(current.name, if (untouched) whole else current.trackIds + fresh, current.folder, current.updatedAt)
        when (val put = cloud.putPlaylist(current.playlistId, write)) {
            is PlaylistPut.Written -> return untouched
            is PlaylistPut.Conflict -> {
                current = put.stored ?: run {
                    checkpoint(betweenTracks = false)
                    cloud.ownPlaylists().firstOrNull { it.playlistId == node.playlistId } ?: return null
                }
            }
        }
    }
    return null
}

private fun UploadEngine.note(sourceId: String, playlistId: String, entries: List<String>) {
    queue = queue.copy(playlists = queue.playlists.map { if (it.sourceId == sourceId) it.copy(playlistId = playlistId, entries = entries) else it })
    store.save(queue)
}

// ── the play counts in files' tags ──
//
// They are sent as totals under one device id, as the web's import stores another app's plays. The server keeps one row
// per track and device, so sending a row again replaces it and never adds to it.

/** The most rows one request may hold. */
private const val PLAYS_BATCH = 200

/** The rows not sent yet, by queue id. The tags carry no date, so the last play is sent as not known. */
private fun UploadEngine.duePlays(): List<Pair<String, TrackPlaysEntry>> = queue.tracks.mapNotNull { track ->
    val done = (track.state as? TrackState.Done)?.track ?: return@mapNotNull null
    if (done.playsSent || done.plays <= 0) null else track.id to TrackPlaysEntry(done.rpmId, done.plays.toLong(), lastPlayedAt = 0)
}

/** After [track]: the rows due are sent when the last waiting track of its record is through, or when a whole request of
 * them is due. */
internal suspend fun UploadEngine.sendPlaysWhenDue(track: QueuedTrack) {
    val due = duePlays()
    if (due.isEmpty()) return
    val release = UploadOrder.releaseOf(track)
    val recordThrough = release == null || queue.tracks.none { it.state == TrackState.Waiting && UploadOrder.releaseOf(it) == release }
    if (recordThrough || due.size >= PLAYS_BATCH) sendPlays(due, gated = true)
}

/** Every row due, when the run stops. It does not wait: a row that cannot go now goes in the next run. */
internal suspend fun UploadEngine.flushPlays() = sendPlays(duePlays(), gated = false)

/** Sends the rows a request at a time and marks each row sent. Best effort: a request that fails leaves its rows for
 * later. [gated] sends through the checkpoint; otherwise a request goes only when the network allows it now, and never
 * after sign-out. */
private suspend fun UploadEngine.sendPlays(rows: List<Pair<String, TrackPlaysEntry>>, gated: Boolean) {
    for (batch in rows.chunked(PLAYS_BATCH)) {
        if (gated) checkpoint(betweenTracks = false)
        else if (wanted == Wanted.Ended || blocker(betweenTracks = false) != null) return
        orNull { cloud.sendPlays(playsDevice, batch.map { it.second }) } ?: return
        val sent = batch.mapTo(HashSet()) { it.first }
        queue = queue.copy(
            tracks = queue.tracks.map { track ->
                val state = track.state
                if (track.id in sent && state is TrackState.Done) track.copy(state = TrackState.Done(state.track.copy(playsSent = true))) else track
            },
        )
        store.save(queue)
    }
}
