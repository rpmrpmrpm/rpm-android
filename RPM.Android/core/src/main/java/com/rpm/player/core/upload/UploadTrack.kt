package com.rpm.player.core.upload

import com.rpm.player.core.auth.AuthClient
import com.rpm.player.core.cloud.ApiException
import com.rpm.player.core.cloud.FingerprintReport
import com.rpm.player.core.cloud.UploadComplete
import com.rpm.player.core.cloud.UploadInit
import com.rpm.player.core.cloud.UploadSlot
import com.rpm.player.core.library.AlbumArtKey
import com.rpm.player.core.library.RecordPicture
import com.rpm.player.core.upload.UploadSnapshot.Phase
import java.io.File
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException

// One track, in the order of the desktop's CloudSyncService.Upload and the web's importRow: the canonical copy, the
// check for a copy the account holds, init, the sidecar, the blob or the proof, complete, and then the parts that are
// best effort. A track counts as uploaded when complete has answered, and not before.

/** An answer from the server that lacks a part the sequence needs. */
internal class IncompleteAnswer(message: String) : Exception(message)

private const val TRIES = 3

/** The waits before the second and the third try. */
private val PAUSES = listOf(5_000L, 15_000L)
private const val HEAD_KILOBITS = 96
private const val HEAD_SECONDS = 3.0
private const val HEAD_RATE = -1
private const val FREE_KILOBITS = 128
private const val MAX_COVER_BYTES = 12 * 1024 * 1024

/** About a minute of fingerprint. The store files nothing shorter: it would match too much. */
private const val MIN_REPORT_FRAMES = 420

/** An upload address is not used in its last minute, so a PUT does not start just before it expires. */
private const val ADDRESS_MARGIN = 60_000L

/** How many times init is asked for addresses that expired before they were used. */
private const val ADDRESS_ASKS = 3

/**
 * Uploads one track, with up to three tries, 5 and then 15 seconds apart. A failure the same bytes would meet again
 * fails the track at once. A failure while the network does not allow uploads uses no try: the next checkpoint waits.
 *
 * When the last try met a failure of the service, the service is asked whether it answers at all: if it does not, the
 * run waits for it and the track gets new tries, so an outage or a refused token does not fail track after track. If it
 * answers at once, the failure was the track's. Throws [StorageFull] or [Halted]; every other failure is written to the
 * track.
 */
internal suspend fun UploadEngine.uploadWithTries(id: String) {
    var attempt = 1
    while (true) {
        haltIfWanted()
        try {
            uploadOne(id)
            return
        } catch (e: CancellationException) {
            throw e
        } catch (e: Halted) {
            throw e
        } catch (e: StorageFull) {
            throw e
        } catch (_: CancelledByEngine) {
            // A pause taken back before the run saw it costs no try.
        } catch (e: Exception) {
            if (Faults.meansStorageFull(e)) throw StorageFull(sizeInProgress ?: 0)
            // Says nothing about the track.
            if (Faults.isNetwork(e) && blocker(betweenTracks = false) != null) continue
            val (reason, permanent) = Failure.classify((e as? MediaFailure)?.message ?: e.toString())
            if (!permanent && attempt < TRIES) {
                waitForChange(PAUSES[attempt - 1])
                attempt++
                continue
            }
            if (!permanent && Faults.isService(e) && serviceWasDown()) {
                attempt = 1
                continue
            }
            change(id) { it.copy(state = TrackState.Failed(reason, permanent)) }
            return
        }
    }
}

/** Asks the service for the quota until it answers: 5, 10, 20 and then every 60 seconds, or sooner when something
 * changes. True when it did not answer at the first ask. */
private suspend fun UploadEngine.serviceWasDown(): Boolean {
    var failures = 0
    while (true) {
        checkpoint(betweenTracks = false)
        val said = orNull { cloud.quota() }
        if (said != null) {
            quota = said
            break
        }
        phase = Phase.WaitingService
        waitForChange(UploadEngine.listingDelay(failures++))
    }
    if (failures > 0) phase = Phase.Uploading
    return failures > 0
}

private suspend fun UploadEngine.uploadOne(id: String) {
    val queued = track(id) ?: return
    sizeInProgress = null
    // Read ahead while the track before it was sent, or read now: in a later try, or when nothing was read ahead.
    val ready = takeAhead(id) ?: makeReady(queued)
    // The folder goes with the tail when there is one; otherwise it is removed here.
    var handedOff = false
    try {
        startAhead(id)
        handedOff = send(queued, ready)
    } finally {
        if (!handedOff) ready.folder.deleteRecursively()
    }
}

/** Sends a track that is ready. True when its work folder now belongs to its tail. */
private suspend fun UploadEngine.send(queued: QueuedTrack, ready: ReadyTrack): Boolean {
    val id = queued.id
    val canonical = ready.copy
    val tags = ready.source.tags
    sizeInProgress = canonical.size
    val title = filled(tags.text(TagField.Title))
    val artist = filled(tags.text(TagField.Artist))
    val album = filled(tags.text(TagField.Album))
    val seconds = tags.real(TagField.DurationSeconds)
    current = UploadSnapshot.Current(id, title ?: current?.title, artist ?: current?.artist, sending = false, fraction = 0.0)

    val here = StoredCopy(
        rpmId = "",
        release = Release.of(tags.text(TagField.AlbumArtist), artist, album),
        track = maxOf(0, tags.whole(TagField.TrackNumber)),
        disc = maxOf(0, tags.whole(TagField.DiscNumber)),
    )
    val song = if (title != null && artist != null && album != null && seconds > 0) SongKey(title, artist, album, seconds) else null

    fun finish(rpmId: String, known: Boolean): StoredCopy {
        val copy = here.copy(rpmId = rpmId)
        // No longer in progress: the hand-over below can wait for an earlier tail, and the track would count twice.
        current = null
        val done = DoneTrack(rpmId, canonical.sha256, known, copy, song, plays = ready.source.plays)
        change(id) { it.copy(state = TrackState.Done(done)) }
        return copy
    }

    // The account may already hold this track, from a desktop, an earlier run or earlier in this one. The same audio on
    // another record is another track: it is uploaded as itself, and the store asks for proof instead of the bytes.
    val held = Release.sameReleaseCopy(holdings.copies(canonical.sha256), here, ownId = queued.rpmId ?: tags.text(TagField.RpmId))
        ?: holdings.sameSong(title, artist, album, seconds, here.track, here.disc)
    if (held != null && verified(held)) {
        // Held under the id this queue chose for the track: its complete answered and the app ended before the track
        // was saved as done. It is this phone's upload, and its tail is sent now.
        val own = held == queued.rpmId
        val copy = finish(held, known = !own)
        if (holdings.copies(canonical.sha256).none { it.rpmId == held }) holdings.add(canonical.sha256, copy, if (own) song else null)
        if (own) handOff(Tail(ready, held))
        return own
    }

    // After the check above: a track the account holds takes no room, so a full account still finds it.
    quota?.let { if (!it.unlimited && it.usedBytes + canonical.size > it.quotaBytes) throw StorageFull(canonical.size) }

    // Kept before init, so a track stopped between init and complete is sent again under the same id.
    val rpmId = queued.rpmId ?: TrackIds.idFor(tags.text(TagField.RpmId), mint)
    if (queued.rpmId == null) change(id) { it.copy(rpmId = rpmId) }

    val ext = ready.source.extension
    val path = Filing.relativePath(tags, queued.name, ext)
    // For the listing only. The sidecar and the fingerprint report keep what the file's tags say.
    val listed = Filing.listedTitle(tags, queued.name)
    val sidecar = File(ready.folder, "sidecar.json")
    withContext(Dispatchers.IO) { sidecar.writeText(Sidecar.json(tags, rpmId, path, ext, ready.source.cover)) }
    sendFiles(
        UploadInit(
            rpmId = rpmId,
            sha256 = canonical.sha256,
            canonicalSize = canonical.size,
            originalSize = ready.source.originalSize,
            extension = ext,
            title = listed,
            artist = tags.text(TagField.Artist),
            album = tags.text(TagField.Album),
            relativePath = path,
        ),
        sidecar,
        canonical,
    )

    checkpoint(betweenTracks = false)
    val answer = cloud.completeUpload(
        UploadComplete(
            rpmId = rpmId,
            sha256 = canonical.sha256,
            relativePath = path,
            title = listed,
            artist = tags.text(TagField.Artist),
            album = tags.text(TagField.Album),
            tags = Sidecar.catalogue(tags, ext),
            addedAt = 0,
        ),
    )

    // From here the track is in rpm cloud, and nothing below can undo that.
    val copy = finish(rpmId, known = false)
    quota = answer
    holdings.add(canonical.sha256, copy, song)
    handOff(Tail(ready, rpmId))
    return true
}

private suspend fun UploadEngine.verified(rpmId: String): Boolean {
    checkpoint(betweenTracks = false)
    return cloud.verify(listOf(rpmId))[rpmId] == true
}

/** init, the sidecar, then the blob or the proof. Addresses that are in their last minute are not used: init is asked
 * again, and the sidecar goes to the new address too. */
private suspend fun UploadEngine.sendFiles(ask: UploadInit, sidecar: File, canonical: CanonicalCopy) {
    repeat(ADDRESS_ASKS) {
        // Counted from the moment init is sent, which is no later than the moment the server signs.
        checkpoint(betweenTracks = false)
        val asked = now()
        val slot = cloud.beginUpload(ask)
        val usableUntil = asked + slot.expiresInSeconds * 1000 - ADDRESS_MARGIN
        try {
            transfer(sidecar, slot.sidecarUrl, "application/json", checksum = null, usableUntil, Lane.Track)
            when (slot.status) {
                UploadSlot.Status.Challenge -> prove(slot, canonical.file)
                UploadSlot.Status.Upload -> {
                    val blob = slot.blobUrl ?: throw IncompleteAnswer("The upload answer has no address for the audio.")
                    sendAudio(canonical, blob, slot.checksumSha256, usableUntil)
                }
            }
            return
        } catch (_: AddressExpired) {
            // Asked again.
        }
    }
    throw IncompleteAnswer("The upload addresses expired before they could be used.")
}

private suspend fun UploadEngine.prove(slot: UploadSlot, file: File) {
    val challenge = slot.challengeId
    val nonce = slot.nonce
    val ranges = slot.ranges
    if (challenge == null || nonce == null || ranges == null) throw IncompleteAnswer("The upload challenge arrived incomplete.")
    val answers = withContext(Dispatchers.IO) { Challenge.answers(file, Base64.getDecoder().decode(nonce), ranges) }
    checkpoint(betweenTracks = false)
    cloud.prove(challenge, answers)
}

/** The blob PUT, with its progress in the snapshot. */
private suspend fun UploadEngine.sendAudio(canonical: CanonicalCopy, address: String, checksum: String?, usableUntil: Long) {
    current = current?.copy(sending = true, fraction = 0.0)
    var open = true
    // Progress arrives on OkHttp's thread, one call at a time. A step of less than 1% is not passed on.
    var last = -1.0
    try {
        transfer(canonical.file, address, "application/octet-stream", checksum, usableUntil, Lane.Track) { fraction ->
            if (fraction - last < 0.01 && fraction < 1) return@transfer
            last = fraction
            scope.launch {
                val shown = current
                if (open && shown != null && fraction > shown.fraction) {
                    current = shown.copy(fraction = minOf(1.0, fraction))
                    inFlight = (canonical.size * minOf(1.0, fraction)).toLong()
                }
            }
        }
        sentDone += canonical.size
    } finally {
        open = false
        inFlight = 0
    }
}

// ── best effort: none of these fails a track that is in the cloud. A halt skips what is left. ──

/** What follows complete: the cover, the renditions, the loudness and the fingerprint report. It runs in the tail lane
 * ([handOff]), while the next track sends. */
internal suspend fun UploadEngine.sendTail(tail: Tail) {
    orNull { sendCover(tail) }
    orNull { sendRenditions(tail) }
    orNull { sendLoudness(tail) }
    orNull { addReport(tail) }
}

/** The record's cover, once per cover key per run. A cover that was not sent is tried again with the record's next
 * track. JPEG, PNG and WebP are sent as they are; the server signs for no other kind, so any other picture is sent as a
 * JPEG made from it. */
private suspend fun UploadEngine.sendCover(tail: Tail) {
    haltIfWanted()
    val tags = tail.ready.source.tags
    val key = AlbumArtKey.forTrack(RecordPicture.COVER, tags.text(TagField.AlbumArtist), tags.text(TagField.Artist), tags.text(TagField.Album))
    val given = tail.ready.source.cover
    if (given == null || key in coversDone) return
    val cover = (if (given.mime in SIGNED) given else media.jpeg(given)) ?: return
    if (cover.bytes.size > MAX_COVER_BYTES) return
    tailCheckpoint()
    val address = cloud.artSlot(key, cover.mime)
    val file = File(tail.ready.folder, "cover")
    withContext(Dispatchers.IO) { file.writeBytes(cover.bytes) }
    transfer(file, address, cover.mime, checksum = null, usableUntil = null, Lane.Tail)
    coversDone += key
}

private val SIGNED = setOf("image/jpeg", "image/png", "image/webp")

/** The head clip and the 128 kbit/s rendition, which the server would otherwise make itself. The server's own list of
 * missing renditions covers a track whose renditions were not sent. */
private suspend fun UploadEngine.sendRenditions(tail: Tail) {
    sendRendition(tail, "head.m4a", HEAD_KILOBITS, HEAD_SECONDS, HEAD_RATE)
    sendRendition(tail, "rendition.m4a", FREE_KILOBITS, 0.0, FREE_KILOBITS)
}

private suspend fun UploadEngine.sendRendition(tail: Tail, name: String, kilobits: Int, seconds: Double, rate: Int) {
    val file = File(tail.ready.folder, name)
    haltIfWanted()
    media.rendition(tail.ready.copy.file, file, kilobits, seconds)
    tailCheckpoint()
    val address = cloud.renditionSlot(tail.rpmId, rate)
    transfer(file, address, "audio/mp4", checksum = null, usableUntil = null, Lane.Tail)
    tailCheckpoint()
    cloud.renditionStored(tail.rpmId, rate)
}

/** The loudness, so every app plays the track at the same level. Without it the track plays unlevelled until something
 * measures it. */
private suspend fun UploadEngine.sendLoudness(tail: Tail) {
    haltIfWanted()
    val reading = media.loudness(tail.ready.copy.file) ?: return
    tailCheckpoint()
    cloud.sendLoudness(tail.rpmId, reading.lufs, reading.truePeak)
}

/** A report to rpm's recognition database that this audio is this song, sent in batches. */
private suspend fun UploadEngine.addReport(tail: Tail) {
    haltIfWanted()
    val tags = tail.ready.source.tags
    val title = filled(tags.text(TagField.Title)) ?: return
    val artist = filled(tags.text(TagField.Artist)) ?: return
    val print = media.fingerprint(tail.ready.copy.file)
    if (print.raw.size < MIN_REPORT_FRAMES || print.seconds <= 0) return
    reports += FingerprintReport(title, artist, filled(tags.text(TagField.Album)), tags.whole(TagField.Year), print.seconds, print.raw)
    sendFullReports()
}

/** What a failure says about the store, the network and the service. */
internal object Faults {
    fun meansStorageFull(e: Exception): Boolean = e is ApiException.Status && (e.code == 402 || e.code == 413 || e.code == 507)

    /** A failure that says nothing about the track when the phone is offline: no answer, not a refusal. */
    fun isNetwork(e: Exception): Boolean = e is IOException && e !is ApiException

    /** A failure of the service rather than of the track: no answer, a 5xx, too many requests, a refused token, or an
     * answer that cannot be read. */
    fun isService(e: Exception): Boolean = isNetwork(e) || when (e) {
        is ApiException.Unauthorized, is AuthClient.OtherAccount, is SerializationException -> true
        is ApiException.Status -> e.code >= 500 || e.code == 429
        is TransferRefused -> e.status >= 500 || e.status == 429
        else -> false
    }
}
