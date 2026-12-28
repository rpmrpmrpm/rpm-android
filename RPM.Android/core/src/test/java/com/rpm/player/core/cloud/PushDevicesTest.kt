package com.rpm.player.core.cloud

import com.rpm.player.core.auth.AuthClient
import com.rpm.player.core.auth.AuthWire
import com.rpm.player.core.auth.Provider
import com.rpm.player.core.auth.Session
import com.rpm.player.core.auth.SessionStore
import com.rpm.player.core.auth.SocialReturn
import com.rpm.player.core.net.AppKey
import com.rpm.player.core.net.Scripted
import com.rpm.player.core.net.WireJson
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.Request
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** The two calls that register and remove this phone's push token. */
class PushDevicesTest {

    private class Kept(private val session: Session?) : SessionStore {
        override fun read() = session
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

    private val signedIn = Session("u", "e", "n", accessToken = "session", refreshToken = "r", expiresAtMillis = Long.MAX_VALUE)

    private fun community(server: Scripted, session: Session? = signedIn) =
        CommunityClient(server.http, AuthClient(NoWire, Kept(session), clock = { 0L }).apply { load() })

    private fun body(request: Request): Map<String, String> {
        val buffer = Buffer()
        request.body!!.writeTo(buffer)
        return WireJson.parseToJsonElement(buffer.readUtf8()).jsonObject.mapValues { (it.value as JsonPrimitive).content }
    }

    @Test fun registeringPutsTheToken() = runTest {
        val server = Scripted(Scripted.Answer(code = 204, json = ""))
        community(server).registerPushDevice("abc:t1", appVersion = "1.3.0")

        val request = server.asked.single()
        assertEquals("PUT", request.method)
        assertEquals("/push/device", request.url.encodedPath)
        assertEquals("Bearer session", request.header("Authorization"))
        assertEquals(mapOf("token" to "abc:t1", "platform" to "android", "appVersion" to "1.3.0"), body(request))
    }

    /** A Firebase token holds a colon, which is escaped in the path. */
    @Test fun removingDeletesTheToken() = runTest {
        val server = Scripted(Scripted.Answer(code = 204, json = ""))
        community(server, session = null).removePushDevice("abc:t1")

        val request = server.asked.single()
        assertEquals("DELETE", request.method)
        assertEquals("/push/device/abc%3At1", request.url.encodedPath)
        assertNotNull(request.header(AppKey.HEADER))
        assertNull(request.header("Authorization"))
    }

    /** Removal never sends a session's token, even while one is signed in: the token removed may be another account's. */
    @Test fun removingSendsNoSignInEvenWhenSignedIn() = runTest {
        val server = Scripted(Scripted.Answer(code = 204, json = ""))
        community(server).removePushDevice("t1")
        assertNull(server.asked.single().header("Authorization"))
    }

    @Test fun aRefusedRemovalThrows() {
        val server = Scripted(Scripted.Answer(code = 500, json = ""))
        assertThrows(ApiException::class.java) { runTest { community(server).removePushDevice("t1") } }
    }
}
