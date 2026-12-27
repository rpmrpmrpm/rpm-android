package com.rpm.player.core.upload

import com.rpm.player.core.net.escapeSegment
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The upload queue of one account, kept in its own file: `<folder>/uploads/<account>.json`.
 *
 * A file that does not parse, or that belongs to another account, is moved aside and the queue starts empty. A file
 * that cannot be read, that a newer app wrote, or that cannot be moved aside, is not written over in this process.
 *
 * A change to one track is added as one line to `<account>.changes` instead of writing the whole queue, which holds
 * every track and can be several megabytes. The change file starts with the SHA-256 of the queue file it belongs to,
 * and is read only over that file. Each whole write carries a new mark ([UploadQueue.written]), so the hash names one
 * write even when the tracks are the same as before. Writing the whole queue removes the change file.
 *
 * Used from one thread at a time: the engine calls it on its own.
 */
class UploadStore(private val folder: File, private val account: String, private val changeLimit: Int = 1000) {
    private val file = fileOf(folder, account, ".json")
    private val changes = fileOf(folder, account, ".changes")

    private var mayWrite = true

    /** The SHA-256 of the queue file as this store last read or wrote it. Null when there is no file. */
    private var base: String? = null

    /** The lines in the change file after its first, which names [base]. */
    private var lines = 0

    /** The account's queue with its changes, or an empty one when there is none. */
    fun load(): UploadQueue {
        mayWrite = true
        base = null
        lines = 0
        val none = UploadQueue(account)
        if (!file.exists()) return none
        val bytes = try {
            file.readBytes()
        } catch (e: IOException) {
            mayWrite = false
            return none
        }
        val queue = try {
            val text = bytes.decodeToString()
            val version = QueueJson.parseToJsonElement(text).jsonObject["version"]?.jsonPrimitive?.int ?: 1
            if (version > UploadQueue.VERSION) {
                mayWrite = false
                return none
            }
            QueueJson.decodeFromString(UploadQueue.serializer(), text).takeIf { it.account == account }
        } catch (e: IllegalArgumentException) {
            // SerializationException is one of these.
            null
        }
        if (queue == null) {
            mayWrite = moved(file, File(file.path + ".unread"))
            return none
        }
        val hash = sha256(bytes)
        base = hash
        return withChanges(queue.copy(written = null), hash)
    }

    /** Writes the whole queue in one step, and then removes the change file. An empty queue is not written when there
     * is no file yet, so a file is there only once something was queued. */
    fun save(queue: UploadQueue) {
        if (!mayWrite || queue.account != account) return
        if (!file.exists() && queue.tracks.isEmpty() && queue.playlists.isEmpty()) return
        val partial = File(file.path + ".part")
        try {
            val bytes = QueueJson.encodeToString(UploadQueue.serializer(), queue.copy(written = UUID.randomUUID().toString())).toByteArray()
            file.parentFile?.mkdirs()
            FileOutputStream(partial).use {
                it.write(bytes)
                it.fd.sync()
            }
            if (!moved(partial, file)) throw IOException("The queue could not be put in place.")
            base = sha256(bytes)
            lines = 0
            // After the queue file: a change file that a crash leaves here names the earlier queue file, and is not
            // read.
            changes.delete()
        } catch (e: IOException) {
            // Kept in memory and written with the next change.
            partial.delete()
        }
    }

    /** Keeps a change to one track: one line in the change file. The whole queue is written instead when there is no
     * queue file yet, after [changeLimit] changes, or when the change file cannot be written. */
    fun save(queue: UploadQueue, changed: QueuedTrack) {
        if (!mayWrite || queue.account != account) return
        val over = base
        if (over == null || lines >= changeLimit) return save(queue)
        try {
            // Each line starts with a line break, so a line that a crash cut short ends there and the next line is
            // read whole.
            val entry = "\n" + QueueJson.encodeToString(QueuedTrack.serializer(), changed)
            FileOutputStream(changes, lines > 0).use { it.write((if (lines == 0) over + entry else entry).toByteArray()) }
            lines++
        } catch (e: IOException) {
            save(queue)
        }
    }

    /** Puts the tracks of the change file over the queue, in order, when the file names [hash]. A line that does not
     * parse is left out. */
    private fun withChanges(queue: UploadQueue, hash: String): UploadQueue {
        val read = try {
            if (changes.exists()) changes.readText().split("\n") else return queue
        } catch (e: IOException) {
            return queue
        }
        if (read.first() != hash) return queue
        lines = read.size - 1
        val tracks = queue.tracks.toMutableList()
        val index = tracks.withIndex().associate { (at, track) -> track.id to at }
        for (line in read.drop(1)) {
            val track = try {
                QueueJson.decodeFromString(QueuedTrack.serializer(), line)
            } catch (e: IllegalArgumentException) {
                continue
            }
            tracks[index[track.id] ?: continue] = track
        }
        return queue.copy(tracks = tracks)
    }

    companion object {
        /** Whether this phone has made an upload queue for the account: queued, running, paused or finished. The file
         * stays when its tracks are cleared, so this stays true. */
        fun exists(folder: File, account: String): Boolean = fileOf(folder, account, ".json").exists()

        /** A file of the account's in `folder/uploads`. The account is percent-encoded, so any account id gives one
         * plain file name. */
        fun fileOf(folder: File, account: String, suffix: String): File =
            File(File(folder, "uploads"), escapeSegment(account) + suffix)

        internal fun moved(from: File, to: File): Boolean = try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            true
        } catch (e: IOException) {
            false
        }
    }
}
