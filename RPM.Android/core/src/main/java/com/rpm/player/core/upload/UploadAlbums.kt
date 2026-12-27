package com.rpm.player.core.upload

import com.rpm.player.core.library.CloudAlbum

/**
 * The albums of a pick that are still being uploaded, for the line under an album on the wall: "1 of 3 tracks".
 *
 * A track of the music library names its record (album artist and album). An album on the wall is matched by its tracks'
 * rpm ids: it is the record of a pick when one of its tracks is a done track of that record. So an album shows the line
 * only once its first track is in, which is when it appears on the wall. Picked files are left out: their record is
 * known only after the file is read.
 */
class UploadAlbums(pick: List<QueuedTrack>) {
    private data class Record(var done: Int = 0, var total: Int = 0, var waiting: Boolean = false)

    private val records: Map<String, Record>

    /** The record of each done track, by rpm id. */
    private val recordOf: Map<String, String>

    init {
        val all = HashMap<String, Record>()
        val ids = HashMap<String, String>()
        for (track in pick) {
            val release = UploadOrder.releaseOf(track) ?: continue
            val record = all.getOrPut(release) { Record() }
            record.total++
            when (val state = track.state) {
                TrackState.Waiting -> record.waiting = true
                is TrackState.Done -> {
                    record.done++
                    ids[state.track.rpmId] = release
                }
                is TrackState.Failed -> Unit
            }
        }
        records = all.filterValues { it.waiting }
        recordOf = ids.filterValues { it in records }
    }

    /** The pick's done and picked tracks of the album's record, while some of them still wait. Null for an album that
     * is not being uploaded. */
    fun progress(album: CloudAlbum): Pair<Int, Int>? {
        if (recordOf.isEmpty()) return null
        return album.tracks.firstNotNullOfOrNull { track -> recordOf[track.rpmId]?.let(records::get) }?.let { it.done to it.total }
    }

    override fun equals(other: Any?): Boolean = other is UploadAlbums && records == other.records && recordOf == other.recordOf

    override fun hashCode(): Int = records.hashCode() * 31 + recordOf.hashCode()

    companion object {
        val NONE = UploadAlbums(emptyList())
    }
}
