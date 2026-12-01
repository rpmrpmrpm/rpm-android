package com.rpm.player.core.library

import com.rpm.player.core.cloud.CloudClient
import com.rpm.player.core.cloud.ListPlaysEntry
import com.rpm.player.core.cloud.ListPlaysReport
import com.rpm.player.core.diag.Diag

/**
 * Shares the list plays with the person's other devices through `cloud/list-plays`, as
 * [com.rpm.player.core.radio.StationListensSync] shares the station listens: one step reads every row written since the
 * cursor and moves the cursor to the newest that arrived, then sends this device's totals that changed since they were
 * last sent (at most 200 per report, most recently played first).
 *
 * Run by [com.rpm.player.core.playback.TrackPlaysSync] in each of its passes, under the device id the listens go under,
 * so it is sent at the moments the listening log is: at launch, when the app comes back to the front, and a few minutes
 * after a play. A step that fails marks nothing as sent and leaves the cursor; the next pass tries again.
 */
class ListPlaysSync(private val cloud: CloudClient, private val plays: ListPlays) {

    /**
     * One step for [userId] under [deviceId]. A device with no id yet (it has not counted a song for this account) reads
     * the other devices' rows and sends nothing: its plays wait for the id, as its listens do. Throws what the network
     * throws; the caller's pass catches it.
     */
    suspend fun run(userId: String, deviceId: String?) {
        val since = plays.forSync {
            if (deviceId != null) forDevice(userId, deviceId) else forAccount(userId)
            cursor
        }
        val rows = cloud.listPlays(since)
        plays.forSync {
            // Only for the account the rows were read for: one signed in since starts from its own cursor.
            if (!holds(userId)) return@forSync
            apply(rows)
            // Every row that arrived moves the cursor, this device's own included.
            rows.maxOfOrNull { it.updatedAt }?.let(::noteCursor)
        }
        if (deviceId == null) return
        repeat(MAX_REPORTS) {
            val due = plays.forSync { unsent(userId, MAX_ROWS) }
            if (due.isEmpty()) return
            cloud.putListPlays(ListPlaysReport(deviceId, due.map { (key, row) -> ListPlaysEntry(key, row.plays, row.lastPlayedAt) }))
            plays.forSync { noteSent(due) }
            Diag.i(TAG, "sent ${due.size} list play totals")
            if (due.size < MAX_ROWS) return
        }
    }

    companion object {
        /** The store's limit per report. A report over it is refused whole. */
        const val MAX_ROWS = 200

        /** Reports per pass. */
        const val MAX_REPORTS = 5

        const val TAG = "rpm.plays"
    }
}
