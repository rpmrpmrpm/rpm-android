package com.rpm.player.core.library

import com.rpm.player.core.auth.AuthClient
import com.rpm.player.core.cloud.ListPlaysRow
import com.rpm.player.core.cloud.Shelf
import com.rpm.player.core.net.WireJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.File

/**
 * Where every app counts a list being started: its Play key, Shuffle, a song tapped in the list's own page, and any card
 * that plays a whole list. One call per start; opening the page, adding to the queue or Play next is not a start.
 *
 * Only the signed-in person's own lists are counted, never a borrowed shelf's. Each count asks for a sync pass a few
 * minutes later ([soon]), as a counted song does.
 */
class ListStarts(
    private val auth: AuthClient,
    private val plays: ListPlays,
    private val clock: () -> Long,
    private val soon: () -> Unit,
) {
    /** Counts one start of [list], on [shelf]. Nothing for a borrowed shelf, signed out, or a list with no key. */
    fun started(shelf: Shelf, list: TrackList) {
        if (shelf != Shelf.Own) return
        val userId = auth.session.value?.userId ?: return
        val key = ListPlays.keyOf(list) ?: return
        plays.note(userId, key, clock())
        soon()
    }
}

/** How often a list has been started, on every device, and when last (Unix milliseconds). */
@Serializable
data class ListPlay(val plays: Long, val lastPlayedAt: Long)

/**
 * How often each of the person's lists was started: this device's own running totals, and the other devices' totals as
 * `cloud/list-plays` last gave them. Home's Quick selection ranks the lists by the merged last play
 * ([HomeShelf.quickLists]), so a list played on the desktop comes up on the phone and the other way round.
 *
 * A list is counted under its key ([keyOf]), the same on every app. Only the person's own lists are counted; the caller
 * checks the shelf.
 *
 * **The totals belong to one account**, as [com.rpm.player.core.playback.TrackPlayLog]'s do: a play noted for another
 * account starts the file over. They are sent under the device id the listens and the play totals go under
 * ([SyncView.forDevice]).
 *
 * The total for a key is this device's own total plus every other device's row; this device's own row in the store is
 * replaced by the local total. The last play is the newest of them.
 *
 * Kept in one file, written through a temporary file, under one lock. Nothing held by the lock waits for the network: a
 * sync pass reads and writes in short steps. A file that cannot be read is never written over.
 */
class ListPlays(private val file: File, private val scope: CoroutineScope) {

    @Serializable
    private data class OwnRow(val key: String, val plays: Long, val lastPlayedAt: Long)

    @Serializable
    private data class TheirRow(val key: String, val device: String, val plays: Long, val lastPlayedAt: Long)

    @Serializable
    private data class Model(
        val account: String? = null,
        /** The device id the own totals were last sent under. */
        val device: String? = null,
        val cursor: Long = 0,
        val own: List<OwnRow> = emptyList(),
        val sent: Map<String, Long> = emptyMap(),
        val theirs: List<TheirRow> = emptyList(),
    )

    private val lock = Any()
    private var read = false
    private var mayWrite = true
    private var account: String? = null
    private var device: String? = null
    private var cursor = 0L
    private val own = LinkedHashMap<String, ListPlay>()
    private val sent = HashMap<String, Long>()
    private val theirs = LinkedHashMap<Pair<String, String>, ListPlay>()

    /** [merged], worked out once after each change. Null when it must be worked out again. */
    private var mergedCache: Map<String, ListPlay>? = null

    /** Counts one start of the list under [key], at [at] (Unix ms), for [userId]. Written on a background thread. */
    fun note(userId: String, key: String, at: Long) {
        if (!isKey(key)) return
        scope.launch(Dispatchers.IO) { noteNow(userId, key, at) }
    }

    /** [note], at once on this thread. */
    fun noteNow(userId: String, key: String, at: Long) {
        if (!isKey(key)) return
        synchronized(lock) {
            readOnce()
            if (!mayWrite) return
            adopt(userId)
            val was = own[key]
            own[key] = ListPlay((was?.plays ?: 0) + 1, maxOf(was?.lastPlayedAt ?: 0, at))
            changed()
        }
    }

    /** Every list's total for [userId], every device's together, by key. Empty for an account the file does not hold.
     * Reads the file the first time, so it is called off the main thread. */
    fun merged(userId: String): Map<String, ListPlay> = synchronized(lock) {
        readOnce()
        if (account != userId) return emptyMap()
        mergedCache ?: merge().also { mergedCache = it }
    }

    /** The newest play held, of any device: what tells home that something was played since it was built. 0 until the
     * file has been read. Never waits for the lock, so the main thread may ask. */
    fun newestAt(): Long = newest

    @Volatile
    private var newest = 0L

    /** What a sync pass reads and writes, under the lock. */
    fun <T> forSync(block: SyncView.() -> T): T = synchronized(lock) {
        readOnce()
        SyncView().block()
    }

    /** The file as a sync pass sees it; only reachable inside [forSync]. */
    inner class SyncView internal constructor() {
        val cursor: Long get() = this@ListPlays.cursor

        /** Whether the file holds [userId]'s totals. */
        fun holds(userId: String): Boolean = account == userId

        /** Readies the file for a pass for [userId] that has no device id to send under: another account's totals are
         * dropped, as at a play. */
        fun forAccount(userId: String) {
            if (account == userId) return
            adopt(userId)
            changed()
        }

        /** Readies the file for a pass for [userId] under [deviceId]: another account's totals are dropped, as at a
         * play. What was already sent under another device id of this account stays in the store under that id, so it is
         * kept here as that device's row, and only the plays never sent stay this device's own: nothing is counted
         * twice. */
        fun forDevice(userId: String, deviceId: String) {
            adopt(userId)
            val was = device
            if (was == deviceId) return
            if (was != null) {
                val left = LinkedHashMap<String, ListPlay>()
                for ((key, row) in own) {
                    val gone = sent[key] ?: 0
                    if (gone > 0) theirs[key to was] = ListPlay(gone, row.lastPlayedAt)
                    if (row.plays > gone) left[key] = ListPlay(row.plays - gone, row.lastPlayedAt)
                }
                own.clear()
                own.putAll(left)
                sent.clear()
                this@ListPlays.cursor = 0
            }
            device = deviceId
            changed()
        }

        /**
         * Takes the rows the store gave. Another device's row replaces what was held for it. A row of this device's own
         * that is ahead of the local total (the local file was lost or started over) is taken as the local total, so the
         * next report does not write a smaller one over it.
         */
        fun apply(rows: List<ListPlaysRow>) {
            var taken = 0
            for (row in rows) {
                if (!isKey(row.key) || row.deviceId.isBlank() || row.plays < 0 || row.lastPlayedAt < 0) continue
                val next = ListPlay(row.plays, row.lastPlayedAt)
                if (row.deviceId == device) {
                    val mine = own[row.key]
                    if (mine == null || mine.plays < row.plays) {
                        own[row.key] = ListPlay(row.plays, maxOf(row.lastPlayedAt, mine?.lastPlayedAt ?: 0))
                        sent[row.key] = row.plays
                        taken++
                    }
                    continue
                }
                val at = row.key to row.deviceId
                if (theirs[at] == next) continue
                theirs[at] = next
                taken++
            }
            if (taken > 0) {
                trimTheirs()
                changed()
            }
        }

        fun noteCursor(stamp: Long) {
            if (stamp <= this@ListPlays.cursor) return
            this@ListPlays.cursor = stamp
            changed()
        }

        /** [userId]'s own totals that differ from what was last sent, most recently played first, at most [limit]. None
         * for an account the file does not hold. */
        fun unsent(userId: String, limit: Int): List<Pair<String, ListPlay>> {
            if (account != userId || !mayWrite) return emptyList()
            return own.entries
                .filter { sent[it.key] != it.value.plays }
                .sortedByDescending { it.value.lastPlayedAt }
                .take(limit.coerceAtLeast(0))
                .map { it.key to it.value }
        }

        /** Marks the totals that were sent, as they were sent: a play counted since still differs. */
        fun noteSent(rows: List<Pair<String, ListPlay>>) {
            if (rows.isEmpty()) return
            for ((key, row) in rows) sent[key] = row.plays
            changed()
        }
    }

    private fun merge(): Map<String, ListPlay> {
        val all = HashMap<String, ListPlay>(own)
        for ((at, row) in theirs) {
            if (at.second == device) continue
            val before = all[at.first]
            all[at.first] = if (before == null) row else ListPlay(before.plays + row.plays, maxOf(before.lastPlayedAt, row.lastPlayedAt))
        }
        return all
    }

    // Starts over for an account that is not the file's own: its totals, the other devices' rows, the cursor and the
    // device id go.
    private fun adopt(userId: String) {
        if (account == userId) return
        account = userId
        device = null
        cursor = 0
        own.clear()
        sent.clear()
        theirs.clear()
        mergedCache = null
    }

    private fun trimTheirs() {
        if (theirs.size <= KEPT_THEIRS) return
        val kept = theirs.entries.sortedByDescending { it.value.lastPlayedAt }.take(KEPT_THEIRS).map { it.key to it.value }
        theirs.clear()
        kept.forEach { (k, v) -> theirs[k] = v }
    }

    private fun readOnce() {
        if (read) return
        read = true
        if (!file.exists()) return
        val model = try {
            WireJson.decodeFromString(Model.serializer(), file.readText())
        } catch (_: Exception) {
            mayWrite = false
            return
        }
        account = model.account
        device = model.device
        cursor = model.cursor
        model.own.forEach { own[it.key] = ListPlay(it.plays, it.lastPlayedAt) }
        sent.putAll(model.sent)
        model.theirs.forEach { theirs[it.key to it.device] = ListPlay(it.plays, it.lastPlayedAt) }
        noteNewest()
    }

    private fun changed() {
        mergedCache = null
        noteNewest()
        save()
    }

    private fun noteNewest() {
        newest = maxOf(own.values.maxOfOrNull { it.lastPlayedAt } ?: 0, theirs.values.maxOfOrNull { it.lastPlayedAt } ?: 0)
    }

    private fun save() {
        if (!mayWrite) return
        try {
            val model = Model(
                account = account,
                device = device,
                cursor = cursor,
                own = own.map { (key, row) -> OwnRow(key, row.plays, row.lastPlayedAt) },
                sent = HashMap(sent),
                theirs = theirs.map { (at, row) -> TheirRow(at.first, at.second, row.plays, row.lastPlayedAt) },
            )
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(WireJson.encodeToString(Model.serializer(), model))
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        } catch (_: Exception) {
            // Kept in memory and written with the next change.
        }
    }

    companion object {
        /** The longest key the store takes. */
        const val MOST_KEY = 300

        /** The other devices' rows kept, the most recently played. */
        const val KEPT_THEIRS = 2_000

        private const val GENERATED = "generated:"
        private const val PLAYLIST = "playlist:"

        /**
         * The key [list] is counted under, the same on every app: `generated:<Kind>|<genre>|<decade>` for a list the
         * computer generated (the kind as the desktop's `SmartPlaylistKind` names it, the genre or nothing, the decade or
         * 0), `playlist:<cloud playlist id>` for one the person made. Null for a list that has none, or one too long for
         * the store.
         */
        fun keyOf(list: TrackList): String? {
            val key = if (list.generated) {
                val kind = list.kind?.takeIf { it.isNotBlank() } ?: return null
                GENERATED + kind + "|" + list.genre.orEmpty() + "|" + list.decade
            } else {
                if (list.storeId.isBlank()) return null
                PLAYLIST + list.storeId
            }
            return key.takeIf(::isKey)
        }

        /** Whether the store takes [key]. */
        fun isKey(key: String): Boolean =
            key.length in 1..MOST_KEY && (key.startsWith(GENERATED) || key.startsWith(PLAYLIST))
    }
}
