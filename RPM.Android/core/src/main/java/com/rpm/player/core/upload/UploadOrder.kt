package com.rpm.player.core.upload

/**
 * The order a queue is uploaded in: whole records, in the order the source lists them, so a record is complete in rpm
 * cloud as soon as possible.
 */
internal object UploadOrder {
    fun arrange(tracks: List<QueuedTrack>): List<QueuedTrack> {
        // A track with no record is a group of its own.
        val records = LinkedHashMap<String, MutableList<QueuedTrack>>()
        for (track in tracks) {
            val release = releaseOf(track)
            records.getOrPut(release ?: "track:${track.id}") { mutableListOf() } += track
        }
        // Inside a record, by disc and then track. A 0 goes after the numbered ones.
        return records.values.flatMap { record ->
            record.sortedWith(compareBy({ position(it.facts?.discNumber) }, { position(it.facts?.trackNumber) }))
        }
    }

    fun releaseOf(track: QueuedTrack): String? = track.facts?.let { Release.of(it.albumArtist, it.artist, it.album) }

    private fun position(value: Int?): Int = value?.takeIf { it > 0 } ?: Int.MAX_VALUE
}
