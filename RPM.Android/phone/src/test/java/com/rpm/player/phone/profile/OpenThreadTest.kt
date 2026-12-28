package com.rpm.player.phone.profile

import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import com.rpm.player.core.auth.AuthClient
import com.rpm.player.core.auth.AuthWire
import com.rpm.player.core.auth.Provider
import com.rpm.player.core.auth.Session
import com.rpm.player.core.auth.SessionStore
import com.rpm.player.core.auth.SocialReturn
import com.rpm.player.core.cloud.CommunityClient
import com.rpm.player.core.cloud.Post
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The open thread's replies: a post handed to the page opens with them, and a read that was stopped is not a failure. */
class OpenThreadTest {

    private class Signed : SessionStore {
        override fun read() = Session("u-me", "e", "n", accessToken = "t", refreshToken = "r", expiresAtMillis = Long.MAX_VALUE)
        override fun write(session: Session) {}
        override fun clear() {}
    }

    private object NoWire : AuthWire {
        override suspend fun login(email: String, password: String) = error("not used")
        override suspend fun startSocial(provider: Provider, returnTo: SocialReturn) = error("not used")
        override suspend fun poll(sessionId: String) = error("not used")
        override suspend fun collect(sessionId: String, code: String) = error("not used")
        override suspend fun refresh(refreshToken: String) = error("not used")
        override suspend fun revoke(refreshToken: String) = error("not used")
        override suspend fun deleteAccount(accessToken: String, confirmEmail: String) = error("not used")
        override suspend fun register(name: String, email: String, password: String) = error("not used")
        override suspend fun confirm(email: String, code: String) = error("not used")
        override suspend fun resendCode(email: String) = error("not used")
        override suspend fun forgotPassword(email: String) = error("not used")
        override suspend fun resetPassword(email: String, code: String, password: String) = error("not used")
    }

    /** Set when the server was asked for the replies. It answers when [answer] is released. */
    private val asked = CompletableDeferred<Unit>()
    private val answer = CountDownLatch(1)

    private val post = Post(ownerId = "u-me", postId = "p1")

    private val page = run {
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val replies = chain.request().url.encodedPath.endsWith("/replies")
                if (replies) {
                    asked.complete(Unit)
                    answer.await(5, TimeUnit.SECONDS)
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("")
                    .body((if (replies) """{"items":[{"postId":"p1","replyId":"r1"}]}""" else "{}").toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val auth = AuthClient(NoWire, Signed(), clock = { 0L }).apply { load() }
        PersonPage(CommunityClient(http, auth), "u-me", isOwn = true)
    }

    private suspend fun threadSettles() = withTimeout(5_000) {
        while (!page.threadAnswered && page.threadTrouble == null) delay(5)
    }

    /** The screen opens the post from an effect with [PersonPage.pendingPost] as its key: the effect stops when the post
     *  is taken, while its replies are still being read. */
    @Test fun aPostHandedToThePageOpensWithItsReplies() = runBlocking {
        page.read()
        page.pendingPost = post
        Snapshot.sendApplyNotifications()
        val screen = launch { snapshotFlow { page.pendingPost }.collectLatest { page.openPendingPost(this@runBlocking) } }

        withTimeout(5_000) { asked.await() }
        Snapshot.sendApplyNotifications()
        delay(100)
        answer.countDown()
        threadSettles()

        assertEquals(post, page.openPost)
        assertNull(page.threadTrouble)
        assertEquals(listOf("r1"), page.replies.map { it.replyId })
        screen.cancelAndJoin()
    }

    @Test fun aPostWaitsForThePageToBeRead() = runBlocking {
        page.pendingPost = post
        page.openPendingPost(this)
        assertEquals(post, page.pendingPost)
        assertNull(page.openPost)
    }

    @Test fun aReadThatIsStoppedIsNotAFailure() = runBlocking {
        val reading = launch { page.open(post) }
        withTimeout(5_000) { asked.await() }
        reading.cancelAndJoin()
        answer.countDown()

        assertNull(page.threadTrouble)
        assertFalse(page.threadAnswered)

        // The page opens again, with the thread still open on it.
        page.readUnansweredThread()
        assertTrue(page.threadAnswered)
        assertEquals(listOf("r1"), page.replies.map { it.replyId })
    }

    @Test fun aPageWithNoThreadOpenReadsNoReplies() = runBlocking {
        page.readUnansweredThread()
        assertFalse(asked.isCompleted)
    }
}
