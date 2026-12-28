package com.rpm.player.phone.profile

import com.rpm.player.core.R
import com.rpm.player.core.cloud.Notice
import com.rpm.player.core.cloud.ProfileBadges
import com.rpm.player.phone.upload.Words
import com.rpm.player.phone.upload.number

/** What a notification says, in the bell's list and in the phone's own notifications. Empty for a kind this build does
 *  not know. */
internal fun noticeText(note: Notice, words: Words): String {
    val who = note.fromName.ifEmpty { words.of(R.string.Community_DeletedUser) }
    return when (note.kind) {
        Notice.REPLY -> words.of(R.string.Rpm_Notify_Reply, who)
        Notice.VOTE -> if (note.count > 1) words.of(R.string.Rpm_Notify_Votes, number(note.count)) else words.of(R.string.Rpm_Notify_Vote, who)
        Notice.FRIEND_REQUEST -> words.of(R.string.Rpm_Notify_FriendRequest, who)
        Notice.FRIEND_ACCEPTED -> words.of(R.string.Rpm_Notify_FriendAccepted, who)
        Notice.FRIEND_REVIEW -> words.of(R.string.Rpm_Notify_FriendReview, who, note.albumTitle.orEmpty())
        Notice.BADGE -> when (val badge = note.badgeId?.let(ProfileBadges::byId)) {
            // A badge that a later build brought.
            null -> words.of(R.string.Rpm_Notify_BadgeNew)
            else -> words.of(R.string.Rpm_Notify_Badge, words.of(badge.name))
        }
        Notice.MENTION -> words.of(R.string.Rpm_Notify_Mention, who)
        else -> ""
    }
}
