package com.rpm.player.core.cloud

import com.rpm.player.core.auth.AuthClient
import com.rpm.player.core.auth.AuthWire
import com.rpm.player.core.auth.Provider
import com.rpm.player.core.auth.Session
import com.rpm.player.core.auth.SessionStore
import com.rpm.player.core.auth.SocialReturn
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Linked storage as this app reads it: the linked rows of the list, the stream answer and its refusals, and the mark. */
class LinkedStorageClientTest {
    private fun body(request: Request): String = Buffer().also { request.body?.writeTo(it) }.readUtf8()

    @Test fun theListAsksForLinkedTracksAndReadsWhereEachOneIs() = runTest {
        val asked = mutableListOf<Request>()
        val cloud = client(asked) {
            200 to """{"files":[
                {"rpmId":"b1","sha256":"abc","relativePath":"A/B/01.flac"},
                {"rpmId":"l1","sha256":null,"relativePath":"Music/01.flac","source":"linked","provider":"onedrive","state":"available"},
                {"rpmId":"l2","sha256":null,"relativePath":"Music/02.flac","source":"linked","provider":"dropbox","state":"needs-signin"}
            ]}"""
        }

        val rows = cloud.list(Shelf.Own) {}

        assertEquals("1", asked.single().url.queryParameter("linked"))
        val (blob, linked, waiting) = rows
        assertEquals(FileSource.Blob, blob.source)
        assertFalse(blob.isLinked)
        assertTrue(linked.isLinked)
        assertEquals("onedrive", linked.provider)
        assertEquals(LinkedState.Available, linked.state)
        // A linked file has no hash of its bytes in rpm's storage.
        assertEquals("", linked.sha256)
        assertEquals(LinkedState.NeedsSignin, waiting.state)
    }

    /** A linked file that is gone is not shown anywhere: no wall, queue or playlist on the phone holds it. */
    @Test fun theListLeavesOutLinkedFilesThatAreGone() = runTest {
        val cloud = client(mutableListOf()) {
            200 to """{"files":[
                {"rpmId":"l1","source":"linked","provider":"onedrive","state":"missing"},
                {"rpmId":"l2","source":"linked","provider":"onedrive","state":"available"}
            ]}"""
        }

        assertEquals(listOf("l2"), cloud.list(Shelf.Own) {}.map { it.rpmId })
    }

    /** A value this build does not know reads as the plain case, so a new kind of row is not dropped. */
    @Test fun anUnknownSourceOrStateReadsAsTheDefault() = runTest {
        val cloud = client(mutableListOf()) { 200 to """{"files":[{"rpmId":"x","source":"tape","state":"dusty"}]}""" }

        val row = cloud.list(Shelf.Own) {}.single()
        assertEquals(FileSource.Blob, row.source)
        assertEquals(LinkedState.Available, row.state)
    }

    @Test fun aLinkedStreamCarriesTheLifeTheCloudGave() = runTest {
        val cloud = client(mutableListOf()) {
            200 to """{"url":"https://onedrive.invalid/x","expiresInSeconds":3000,"sizeBytes":123,"kilobits":0,"live":false}"""
        }

        val ticket = cloud.stream(Shelf.Own, "l1", 0)
        assertEquals("https://onedrive.invalid/x", ticket.url)
        assertEquals(3000L, ticket.expiresInSeconds)
        assertEquals(0, ticket.kilobits)
    }

    @Test fun aRefusedLinkedStreamThrowsItsReason() = runTest {
        val cases = listOf(
            404 to """{"reason":"missing"}""" to LinkedRefusal.Missing,
            404 to """{"reason":"unlinked"}""" to LinkedRefusal.Unlinked,
            409 to """{"reason":"needs-signin"}""" to LinkedRefusal.NeedsSignin,
        )
        for ((answer, reason) in cases) {
            val cloud = client(mutableListOf()) { answer }
            try {
                cloud.stream(Shelf.Own, "l1", 0)
                fail("no refusal for $answer")
            } catch (e: ApiException.LinkedRefused) {
                assertEquals(reason, e.refusal)
            }
        }
    }

    /** An answer without a reason is not a linked refusal: it is reported as the status it is. */
    @Test fun aPlainNotFoundIsARefusalLikeAnyOther() = runTest {
        val notFound = client(mutableListOf()) { 404 to "" }
        try {
            notFound.stream(Shelf.Own, "b1", 320)
            fail("no refusal")
        } catch (e: ApiException.NotFound) {
            // Expected.
        }

        val busy = client(mutableListOf()) { 503 to """{"reason":"unavailable"}""" }
        try {
            busy.stream(Shelf.Own, "l1", 0)
            fail("no refusal")
        } catch (e: ApiException.Status) {
            assertEquals(503, e.code)
        }
    }

    /** The tags push ignores a linked row, so the mark goes to `cloud/track-mark`, which writes it on any row. */
    @Test fun aFavouriteIsPutThroughTheMarkRoute() = runTest {
        val asked = mutableListOf<Request>()
        val cloud = client(asked) { 200 to """{"updatedAt":77}""" }

        assertEquals(77L, cloud.markFavourite("l 1", favourite = true, favoritedUtcTicks = 639_000_000_000_000_000))
        assertEquals(77L, cloud.markFavourite("l 1", favourite = false, favoritedUtcTicks = 639_000_000_000_000_000))

        val (on, off) = asked
        assertEquals("PUT", on.method)
        assertEquals("/cloud/track-mark/l%201", on.url.encodedPath)
        val onBody = Json.parseToJsonElement(body(on)).jsonObject
        assertEquals(true, onBody["favorite"]!!.jsonPrimitive.boolean)
        assertEquals(639_000_000_000_000_000L, onBody["favoritedAt"]!!.jsonPrimitive.long)
        val offBody = Json.parseToJsonElement(body(off)).jsonObject
        assertEquals(false, offBody["favorite"]!!.jsonPrimitive.boolean)
        assertEquals(0L, offBody["favoritedAt"]!!.jsonPrimitive.long)
    }

    @Test fun aFavouriteOnATrackTheCloudDoesNotHoldSavesNothing() = runTest {
        val cloud = client(mutableListOf()) { 404 to "" }
        assertNull(cloud.markFavourite("t1", favourite = true, favoritedUtcTicks = 1))
    }

    private fun client(asked: MutableList<Request>, answer: (Request) -> Pair<Int, String>): CloudClient {
        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val request = chain.request()
                asked += request
                val (code, body) = answer(request)
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("answer")
                    .body(body.toResponseBody())
                    .build()
            })
            .build()
        val session = Session("u", "e", "n", accessToken = "token", refreshToken = "", expiresAtMillis = Long.MAX_VALUE)
        val auth = AuthClient(NoWire, Holding(session), clock = { 0L }).apply { load() }
        return CloudClient(http, auth)
    }

    private class Holding(private val session: Session) : SessionStore {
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
}
