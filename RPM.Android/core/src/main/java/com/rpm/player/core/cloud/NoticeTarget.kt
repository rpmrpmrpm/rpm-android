package com.rpm.player.core.cloud

/** What a notification opens, for a tap on its row in the bell and for a tap on its push. */
sealed interface NoticeTarget {
    /** The post, read by its ids ([post]) and opened on its owner's page. [otherwise] is the person to open when the
     *  post is gone. */
    data class OfPost(val ownerId: String, val postId: String, val otherwise: String) : NoticeTarget

    /** The edit page of the reader's own profile, where a new badge can be chosen. */
    data object EditPage : NoticeTarget

    /** A person's page. */
    data class Person(val userId: String) : NoticeTarget

    /** Nothing to open. */
    data object Nothing : NoticeTarget
}

/**
 * What a tap on this notification opens.
 *
 * A reply, a vote and a mention open their post. A row written without [Notice.ownerId] is read as the server writes
 * them: a reply or a vote is about a post on the reader's own page, and a mention is in a post on the sender's page. A
 * post that is gone opens the person who caused the notification instead.
 *
 * [me] is the reader's user id.
 */
fun Notice.target(me: String): NoticeTarget {
    val person = if (fromUserId.isEmpty()) NoticeTarget.Nothing else NoticeTarget.Person(fromUserId)
    val post = postId?.takeIf { it.isNotEmpty() }
    val owner = ownerId?.takeIf { it.isNotEmpty() }
    return when (kind) {
        Notice.REPLY, Notice.VOTE -> if (post == null) person else NoticeTarget.OfPost(owner ?: me, post, fromUserId)
        Notice.MENTION -> if (post == null) person else NoticeTarget.OfPost(owner ?: fromUserId, post, fromUserId)
        Notice.BADGE -> NoticeTarget.EditPage
        Notice.FRIEND_REQUEST, Notice.FRIEND_ACCEPTED, Notice.FRIEND_REVIEW -> person
        else -> NoticeTarget.Nothing
    }
}
