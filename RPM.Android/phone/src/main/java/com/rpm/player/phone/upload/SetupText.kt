package com.rpm.player.phone.upload

import com.rpm.player.core.R
import com.rpm.player.core.cloud.CloudQuota
import com.rpm.player.phone.settings.bytes

/** Whether rpm may read the phone's music. [Refused]: Android no longer shows its question, so only the app's page in the
 * phone's settings can give the access. */
enum class MusicAccess { NotAsked, Refused, Granted }

/** The texts of the welcome's music step and the Add music sheet: the iPhone's `SetupText`. */
object SetupText {
    /** The lines of the "Music on this phone" tile. [count] is null while the library is read, and when it could not be
     * read: nothing is said about counts then. */
    fun libraryLines(count: LibraryCount?, access: MusicAccess, words: Words): List<String> = when {
        access != MusicAccess.Granted -> listOf(words.of(R.string.Upload_LibraryAccess))
        count == null -> emptyList()
        else -> listOf(tracks(count.songs, count.bytes, words))
    }

    /** The "Other music on this phone" tile's line once files are picked. */
    fun filesLine(picked: FilePickResult?, words: Words): String? =
        picked?.takeIf { it.tracks.isNotEmpty() }?.let { tracks(it.tracks.size, it.bytes, words) }

    /** "6.2 GB of 25 GB used after this upload". Null while the quota is not known, and for unlimited storage, where the
     * line says nothing useful. */
    fun usedAfter(quota: CloudQuota?, adding: Long, words: Words): String? {
        if (quota == null || quota.unlimited) return null
        return words.of(R.string.Upload_UsedAfter, bytes(quota.usedBytes + adding.coerceAtLeast(0)), bytes(quota.quotaBytes))
    }

    /** "Upload 1,284 tracks". The key is dimmed when there is nothing to upload. */
    fun uploadKey(tracks: Int, words: Words): String = words.count(tracks, R.string.Upload_UploadCountOne, R.string.Upload_UploadCount)

    /** "214 tracks (1.1 GB)". */
    fun tracks(count: Int, size: Long, words: Words): String = words.count(count, R.string.Upload_TracksSizeOne, R.string.Upload_TracksSize, bytes(size))
}
