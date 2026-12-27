package com.rpm.player.phone.upload

import com.rpm.player.core.R
import com.rpm.player.core.cloud.CloudQuota
import com.rpm.player.core.upload.FailReason
import com.rpm.player.core.upload.UploadSnapshot
import com.rpm.player.core.upload.UploadSnapshot.Phase
import com.rpm.player.phone.settings.bytes

/** The texts of the upload sheet: the iPhone's `SheetText`. */
object SheetText {
    /** "2.1 GB of 6.2 GB, about 35 minutes left", or "2.1 GB of 6.2 GB" while there is no rate. */
    fun sizes(s: UploadSnapshot, secondsLeft: Double?, words: Words): String {
        val done = bytes(s.pickSentBytes)
        val total = bytes(s.pickSentBytes + s.bytesLeft)
        return if (secondsLeft == null) words.of(R.string.Upload_SizeOf, done, total)
        else words.of(R.string.Upload_SizeLeft, done, total, words.time(minutes(secondsLeft)))
    }

    /** Why nothing is sent while the upload runs, or null while it sends or the keys say it already (paused by the
     * person). Shown at once, so a Resume shows that it was taken. */
    fun status(s: UploadSnapshot, words: Words): String? = when (s.phase) {
        Phase.Checking -> R.string.CloudChip_SummaryPreparingUpload
        Phase.WaitingWifi -> R.string.Upload_WaitingWifi
        Phase.WaitingNetwork -> R.string.Upload_WaitingNetwork
        Phase.WaitingListing, Phase.WaitingService -> R.string.Upload_WaitingService
        else -> null
    }?.let { words.of(it) }

    /** The storage that a full store shows: the upload's quota, else the account's. The upload's is never older than
     * the account's, because the app passes every quota it reads to the upload, and the upload also reads the quota
     * itself when the store is full. */
    fun storeQuota(s: UploadSnapshot, account: CloudQuota?): CloudQuota? = s.quota ?: account

    /**
     * The failed tracks of one reason.
     *
     * @property title "Audio could not be read (7)".
     * @property line what the group means for the person, when there is more to say than the reason.
     * @property titles the first tracks' titles.
     * @property more "and 5 more", when there are more tracks than titles.
     * @property tryAgain the same files may pass another time.
     */
    data class FailGroup(val reason: FailReason, val title: String, val line: String?, val titles: List<String>, val more: String?, val tryAgain: Boolean)

    /** The titles shown in a group. */
    private const val TITLES_SHOWN = 2

    /** The failures by reason: those the same file would meet again first, then those that can be tried again, each in
     * the order the tracks failed. */
    fun groups(failed: List<UploadSnapshot.Failed>, words: Words): List<FailGroup> =
        failed.groupBy { it.permanent to it.reason }.map { (kind, tracks) ->
            val (permanent, reason) = kind
            val titles = tracks.mapNotNull { it.title?.ifEmpty { null } }.take(TITLES_SHOWN)
            FailGroup(
                reason,
                words.of(R.string.Upload_ReasonCount, words.of(reason.said), number(tracks.size)),
                line = when {
                    !permanent -> words.of(R.string.Upload_TryAgainLine)
                    reason == FailReason.Cloud_FailChannels -> words.of(R.string.Upload_ChannelsLine)
                    else -> null
                },
                titles = titles,
                more = if (tracks.size > titles.size) words.of(R.string.Upload_AndMore, number(tracks.size - titles.size)) else null,
                tryAgain = !permanent,
            )
        }.sortedBy { it.tryAgain }
}

/** The sentence for the reason. The names of [FailReason] are the keys of the shared strings. */
internal val FailReason.said: Int
    get() = when (this) {
        FailReason.Cloud_FailChannels -> R.string.Cloud_FailChannels
        FailReason.Cloud_FailUnreadable -> R.string.Cloud_FailUnreadable
        FailReason.Cloud_FailTranscode -> R.string.Cloud_FailTranscode
        FailReason.Cloud_FailUnknown -> R.string.Cloud_FailUnknown
    }
