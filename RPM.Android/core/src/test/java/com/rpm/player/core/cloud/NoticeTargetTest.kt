package com.rpm.player.core.cloud

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test

/** What a notification opens: its post, the edit page or a person. The bell and the push tap both use it. */
class NoticeTargetTest {

    private val me = "u-me"

    private fun note(kind: String, from: String = "u-ben", owner: String? = null, post: String? = null) =
        Notice(id = "n1", kind = kind, fromUserId = from, fromName = "ben", ownerId = owner, postId = post, createdAt = 1)

    @Test fun aReplyOpensItsPostOnTheOwnersPage() {
        assertEquals(NoticeTarget.OfPost("u-ana", "p1", "u-ben"), note(Notice.REPLY, owner = "u-ana", post = "p1").target(me))
    }

    @Test fun aVoteOpensItsPostLikeAReply() {
        assertEquals(NoticeTarget.OfPost("u-ana", "p1", "u-ben"), note(Notice.VOTE, owner = "u-ana", post = "p1").target(me))
    }

    @Test fun aMentionOpensItsPost() {
        assertEquals(NoticeTarget.OfPost("u-cat", "p2", "u-ben"), note(Notice.MENTION, owner = "u-cat", post = "p2").target(me))
    }

    /** A row written without an owner: a reply or a vote is about a post on the reader's own page, and a mention is in
     *  a post on the sender's page. */
    @Test fun withoutAnOwnerAReplyIsOnMyPageAndAMentionOnTheSenders() {
        assertEquals(NoticeTarget.OfPost(me, "p1", "u-ben"), note(Notice.REPLY, post = "p1").target(me))
        assertEquals(NoticeTarget.OfPost("u-ben", "p2", "u-ben"), note(Notice.MENTION, post = "p2").target(me))
    }

    @Test fun withoutAPostAMentionOpensTheSender() {
        assertEquals(NoticeTarget.Person("u-ben"), note(Notice.MENTION).target(me))
    }

    @Test fun aBadgeOpensTheEditPage() {
        assertEquals(NoticeTarget.EditPage, note(Notice.BADGE, from = "").target(me))
    }

    @Test fun friendKindsOpenTheSender() {
        for (kind in listOf(Notice.FRIEND_REQUEST, Notice.FRIEND_ACCEPTED, Notice.FRIEND_REVIEW)) {
            assertEquals(NoticeTarget.Person("u-ben"), note(kind).target(me))
        }
    }

    @Test fun nobodyToOpenIsNothing() {
        assertEquals(NoticeTarget.Nothing, note(Notice.FRIEND_REQUEST, from = "").target(me))
        assertEquals(NoticeTarget.Nothing, note("somethingNew").target(me))
    }

    @Test fun withoutAPostAReplyOpensTheSender() {
        assertEquals(NoticeTarget.Person("u-ben"), note(Notice.REPLY).target(me))
    }

    @Test fun anEmptyOwnerIsReadAsNoOwner() {
        assertEquals(NoticeTarget.OfPost(me, "p1", "u-ben"), note(Notice.REPLY, owner = "", post = "p1").target(me))
    }

    // ── once the post was asked for ──

    private fun opening(read: Result<Post?>, owner: String, loaded: Post? = null) =
        PostOpening.of(read, ownerId = owner, otherwise = "u-ben", me = me, loaded = loaded)

    @Test fun aPostThatWasReadOpens() {
        val post = Post(ownerId = "u-ana", postId = "p1")
        assertEquals(PostOpening.Open(post), opening(Result.success(post), owner = "u-ana"))
    }

    @Test fun aPostThatIsGoneOpensThePersonWhoCausedIt() {
        assertEquals(PostOpening.Person("u-ben"), opening(Result.success(null), owner = "u-ana"))
    }

    /** Someone else's page is read fresh when it opens, so it shows its own trouble line. */
    @Test fun aFailedReadOfSomeoneElsesPostOpensTheirPage() {
        assertEquals(PostOpening.Person("u-ana"), opening(Result.failure(IOException()), owner = "u-ana"))
    }

    /** The reader's own page is already open and is not read again, so opening it would show nothing. The copy it
     *  holds opens instead, and its thread shows its own trouble line. */
    @Test fun aFailedReadOfMyOwnPostOpensTheCopyThePageHolds() {
        val loaded = Post(ownerId = me, postId = "p1")
        assertEquals(PostOpening.Open(loaded), opening(Result.failure(IOException()), owner = me, loaded = loaded))
    }

    @Test fun aFailedReadOfMyOwnPostThePageDoesNotHoldOpensNothing() {
        assertEquals(PostOpening.Nothing, opening(Result.failure(IOException()), owner = me))
    }
}
