package com.rpm.player.core.net

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class OutsideProbeTest {

    @Test fun anyHttpAnswerCounts() = runBlocking {
        assertTrue(SystemPages(Scripted(Scripted.Answer(code = 500)).http).anyoneAnswers())
    }

    @Test fun oneOfThePagesIsEnough() = runBlocking {
        val http = Scripted(Scripted.Answer(code = 204)).http.newBuilder().apply {
            interceptors().add(0) { chain -> if (chain.request().url.host.endsWith(".cn")) chain.proceed(chain.request()) else throw IOException("blocked") }
        }.build()
        assertTrue(SystemPages(http).anyoneAnswers())
    }

    @Test fun noAnswerIsANo() = runBlocking {
        assertFalse(SystemPages(OkHttpClient.Builder().addInterceptor { throw IOException("down") }.build()).anyoneAnswers())
    }

    @Test fun onlyA200FromTheHealthRouteIsAYes() = runBlocking {
        val asked = Scripted(Scripted.Answer(code = 200))
        assertTrue(StreamHealth(asked.http).answers())
        assertEquals("/health/stream", asked.asked.single().url.encodedPath)
        assertNull(asked.asked.single().header("Authorization"))
        for (code in listOf(500, 503, 401, 404)) assertFalse(StreamHealth(Scripted(Scripted.Answer(code = code)).http).answers())
    }

    @Test fun oneMeasurementIsSharedAndBelievedForTenSeconds() = runTest {
        var asked = 0
        var now = 0L
        val answer = CompletableDeferred<Boolean>()
        val reach = OutsideReach({ asked++; answer.await() }, backgroundScope) { now }
        reach.doubt()
        val waiting = async { reach.measure() }
        runCurrent()
        assertFalse(reach.isSilent)
        answer.complete(false)
        assertFalse(waiting.await())
        assertEquals(1, asked)
        assertTrue(reach.isSilent)
        now = OutsideReach.FRESH_MS
        assertFalse(reach.isSilent)
    }
}
