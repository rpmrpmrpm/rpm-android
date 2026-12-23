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

/** What a [NoticeTarget.OfPost] target opens once its post has been asked for. */
sealed interface PostOpening {
    /** The post, on its owner's page. */
    data class Open(val post: Post) : PostOpening

    /** A person's page. */
    data class Person(val userId: String) : PostOpening

    /** Nothing to open. */
    data object Nothing : PostOpening

    companion object {
        /**
         * [read] is the answer to [post]; a null post means the post is gone, and then [otherwise] opens. [ownerId] is
         * the owner of the post that was asked for, [me] the reader's user id, and [loaded] the copy of the post that
         * the open page already holds, if it holds one.
         *
         * When the read fails, someone else's page opens: it is read fresh when it opens and shows its own trouble
         * line. The reader's own page is already open and is not read again, so opening it would show nothing. The
         * copy it holds opens instead, or nothing when it holds none.
         */
        fun of(read: Result<Post?>, ownerId: String, otherwise: String, me: String, loaded: Post?): PostOpening =
            read.fold(
                onSuccess = { post -> if (post != null) Open(post) else Person(otherwise) },
                onFailure = { if (ownerId != me) Person(ownerId) else loaded?.let(::Open) ?: Nothing },
            )
    }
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
