package com.rpm.player.phone.profile

import com.rpm.player.core.cloud.Notice
import com.rpm.player.core.cloud.Post
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Test

/** A tap on a row of the bell and a tap on a push open the same thing, and only the latest tap opens anything. */
class NoticeOpenerTest {
    private val opened = ArrayList<String>()
    private val reads = HashMap<String, CompletableDeferred<Post?>>()
    private var held: Post? = null

    private val opener = NoticeOpener(
        CoroutineScope(Job() + Dispatchers.Unconfined),
        readPost = { owner, post -> reads.getOrPut("$owner/$post") { CompletableDeferred() }.await() },
        held = { id -> held?.takeIf { it.postId == id } },
        onPost = { opened += "post ${it.ownerId}/${it.postId}" },
        onPerson = { opened += "person $it" },
        onEditPage = { opened += "edit page" },
    )

    private fun post(owner: String, id: String) = Post(postId = id, ownerId = owner)

    private fun note(kind: String, owner: String? = null, post: String? = null, from: String = "u-ben") =
        Notice(id = "n-$kind-$post", kind = kind, fromUserId = from, fromName = "ben", ownerId = owner, postId = post)

    private fun open(note: Notice) = opener.open(note, reader = "u-me")

    @Test fun aReplyOpensItsPostOnceItIsRead() {
        open(note(Notice.REPLY, owner = "u-me", post = "p1"))
        assertEquals(emptyList<String>(), opened)

        reads.getValue("u-me/p1").complete(post("u-me", "p1"))

        assertEquals(listOf("post u-me/p1"), opened)
    }

    @Test fun aPostThatIsGoneOpensThePerson() {
        open(note(Notice.REPLY, owner = "u-me", post = "p1"))
        reads.getValue("u-me/p1").complete(null)
        assertEquals(listOf("person u-ben"), opened)
    }

    @Test fun aFailedReadOpensTheCopyMyOwnPageHolds() {
        held = post("u-me", "p1")
        open(note(Notice.REPLY, owner = "u-me", post = "p1"))
        reads.getValue("u-me/p1").completeExceptionally(IOException("no network"))
        assertEquals(listOf("post u-me/p1"), opened)
    }

    @Test fun onlyTheLatestTapOpensAnything() {
        open(note(Notice.REPLY, owner = "u-me", post = "p1"))
        open(note(Notice.MENTION, owner = "u-ben", post = "p2"))

        reads.getValue("u-ben/p2").complete(post("u-ben", "p2"))
        reads.getValue("u-me/p1").complete(post("u-me", "p1"))

        assertEquals(listOf("post u-ben/p2"), opened)
    }

    @Test fun aTapThatNeedsNoReadAlsoEndsTheOneBeforeIt() {
        open(note(Notice.REPLY, owner = "u-me", post = "p1"))
        open(note(Notice.FRIEND_REQUEST))
        reads.getValue("u-me/p1").complete(post("u-me", "p1"))
        assertEquals(listOf("person u-ben"), opened)
    }

    /** The list was opened again, the page was closed, or another account signed in. */
    @Test fun aPostStillBeingReadIsNotOpenedOverSomethingElse() {
        open(note(Notice.REPLY, owner = "u-me", post = "p1"))
        opener.drop()
        reads.getValue("u-me/p1").complete(post("u-me", "p1"))
        assertEquals(emptyList<String>(), opened)
    }

    @Test fun aBadgeOpensTheEditPage() {
        open(note(Notice.BADGE, from = ""))
        assertEquals(listOf("edit page"), opened)
    }

    @Test fun aKindWithNothingToOpenOpensNothing() {
        open(note("somethingNew"))
        assertEquals(emptyList<String>(), opened)
    }
}
