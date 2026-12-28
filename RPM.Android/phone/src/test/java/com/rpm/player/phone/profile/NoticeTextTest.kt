package com.rpm.player.phone.profile

import com.rpm.player.core.R
import com.rpm.player.core.cloud.Notice
import com.rpm.player.phone.upload.TestWords
import org.junit.Assert.assertEquals
import org.junit.Test

/** The line of a notification, in the bell's list and in the phone's own notifications. */
class NoticeTextTest {
    private fun said(kind: String, name: String = "ben", count: Int = 1, album: String? = null, badge: String? = null) =
        noticeText(Notice(id = "n1", kind = kind, fromName = name, count = count, albumTitle = album, badgeId = badge), TestWords)

    @Test fun theLineNamesTheSender() {
        assertEquals("#${R.string.Rpm_Notify_Reply}|ben", said(Notice.REPLY))
        assertEquals("#${R.string.Rpm_Notify_Mention}|ben", said(Notice.MENTION))
        assertEquals("#${R.string.Rpm_Notify_FriendRequest}|ben", said(Notice.FRIEND_REQUEST))
        assertEquals("#${R.string.Rpm_Notify_FriendAccepted}|ben", said(Notice.FRIEND_ACCEPTED))
        assertEquals("#${R.string.Rpm_Notify_FriendReview}|ben|Boys for Pele", said(Notice.FRIEND_REVIEW, album = "Boys for Pele"))
    }

    @Test fun aSenderWithoutANameIsADeletedUser() {
        assertEquals("#${R.string.Rpm_Notify_Reply}|#${R.string.Community_DeletedUser}", said(Notice.REPLY, name = ""))
    }

    @Test fun manyVotesAreCounted() {
        assertEquals("#${R.string.Rpm_Notify_Vote}|ben", said(Notice.VOTE))
        assertEquals("#${R.string.Rpm_Notify_Votes}|3", said(Notice.VOTE, count = 3))
    }

    @Test fun aBadgeIsNamedWhenThisBuildKnowsIt() {
        assertEquals("#${R.string.Rpm_Notify_Badge}|#${R.string.Rpm_Badge_Omnivore}", said(Notice.BADGE, badge = "omnivore"))
        assertEquals("#${R.string.Rpm_Notify_BadgeNew}", said(Notice.BADGE, badge = "a-later-badge"))
        assertEquals("#${R.string.Rpm_Notify_BadgeNew}", said(Notice.BADGE))
    }
}
