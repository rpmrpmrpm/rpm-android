package com.rpm.player.core.upload

import com.rpm.player.core.net.EntryIds

/** The ids a track is stored under, and the ids that must not be sent as MusicBrainz ids. */
internal object TrackIds {
    private val GUID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}", RegexOption.IGNORE_CASE)

    /** The id to upload a track under. A GUID in the file's own tags is kept, lower-cased, so a file that came from a
     * desktop stays the same track. Anything else gets a new id from [mint]. */
    fun idFor(fileId: String?, mint: () -> String): String =
        if (fileId != null && GUID.matches(fileId)) fileId.lowercase() else mint()

    private val MUSICBRAINZ = listOf(
        TagField.MusicBrainzRecordingId, TagField.MusicBrainzArtistId, TagField.MusicBrainzReleaseId,
        TagField.MusicBrainzReleaseGroupId, TagField.MusicBrainzReleaseArtistId,
    )

    /** The tags with every MusicBrainz field that holds an rpm id left out. A computer that restores the track writes
     * those fields into the file's MusicBrainz tags, so an rpm id must never be in one. */
    fun withoutRpmIds(tags: TrackTags): TrackTags =
        TrackTags(tags.values.filterNot { (field, _) -> field in MUSICBRAINZ && EntryIds.isRpm(tags.text(field)) })
}
