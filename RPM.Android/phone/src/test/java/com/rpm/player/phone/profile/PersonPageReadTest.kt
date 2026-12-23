package com.rpm.player.phone.profile

import com.rpm.player.core.auth.AuthClient
import com.rpm.player.core.auth.AuthWire
import com.rpm.player.core.auth.Provider
import com.rpm.player.core.auth.Session
import com.rpm.player.core.auth.SessionStore
import com.rpm.player.core.auth.SocialReturn
import com.rpm.player.core.cloud.CommunityClient
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When a page's read has finished, which is when a post handed to it ([PersonPage.pendingPost]) opens. A page whose
 * read failed opens the post too: the post was read on its own, and its thread shows its own trouble line.
 */
class PersonPageReadTest {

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

    /** The reader's own page, on a server that answers every request with [code] and an empty object. */
    private fun ownPage(code: Int): PersonPage {
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val auth = AuthClient(NoWire, Signed(), clock = { 0L }).apply { load() }
        return PersonPage(CommunityClient(http, auth), "u-me", isOwn = true)
    }

    @Test fun aPageNotReadYetHasNotFinished() {
        assertFalse(ownPage(200).readFinished)
    }

    @Test fun aPageThatWasReadHasFinished() = runBlocking {
        val page = ownPage(200)
        page.read()
        assertTrue(page.answered)
        assertTrue(page.readFinished)
    }

    @Test fun aPageWhoseReadFailedHasFinished() = runBlocking {
        val page = ownPage(500)
        page.read()
        assertFalse(page.answered)
        assertTrue(page.readFinished)
    }
}
