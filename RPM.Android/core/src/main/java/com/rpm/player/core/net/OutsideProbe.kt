package com.rpm.player.core.net

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Asks hosts outside rpm whether the internet carries traffic, as the iPhone's `OutsideProbe` (RPMKit/Net).
 *
 * The system says a network is there as long as the radio is connected. With weak mobile reception, or on Wi-Fi whose
 * line is down, it says so while nothing gets through, and `NET_CAPABILITY_VALIDATED` keeps the answer of an earlier
 * check. A failed request to rpm cannot tell the two apart either, because rpm can be down while the internet works.
 * So "does the internet work?" is asked of somebody else.
 *
 * It is asked only after a request failed and while the player waits for the network, never while everything works.
 */
fun interface OutsideProbe {
    /** Whether any of the hosts answered. A probe that failed is a no; it does not throw. */
    suspend fun anyoneAnswers(): Boolean
}

/**
 * The pages Android itself loads to check a network. The phone already asks them, so using them tells no new company
 * that the phone exists. The one on google.cn answers in China, where the others can be blocked.
 *
 * They are asked at the same time and the first answer wins. **Any HTTP answer counts**, even an error page: an answer
 * means the internet carried the request there and back. The addresses are HTTPS, so the sign-in page of a hotspot
 * cannot answer in their place.
 */
class SystemPages(http: OkHttpClient, private val pages: List<String> = PAGES) : OutsideProbe {

    // No connection is kept: one from before the network failed would be tried first and wait out the limit.
    private val http = http.newBuilder()
        .callTimeout(LIMIT_MS, TimeUnit.MILLISECONDS)
        .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
        .build()

    override suspend fun anyoneAnswers(): Boolean = withContext(Dispatchers.IO) {
        val answers = Channel<Boolean>(pages.size)
        pages.forEach { page -> launch { answers.send(answers(page)) } }
        var left = pages.size
        var answered = false
        while (left-- > 0 && !answered) answered = answers.receive()
        coroutineContext.cancelChildren()
        answered
    }

    private suspend fun answers(page: String): Boolean = try {
        http.newCall(Request.Builder().url(page).build()).await().close()
        true
    } catch (_: IOException) {
        false
    }

    companion object {
        /** The longest a page may take. The player waits for the answer. */
        const val LIMIT_MS = 3_000L

        val PAGES = listOf(
            "https://connectivitycheck.gstatic.com/generate_204",
            "https://www.google.com/generate_204",
            "https://www.google.cn/generate_204",
        )
    }
}

/**
 * The last answer from outside, and the one measurement that can be under way at a time.
 *
 * @param scope where a measurement runs. It goes on when whoever asked for it is gone, because others share it.
 */
class OutsideReach(private val probe: OutsideProbe, private val scope: CoroutineScope, private val clock: () -> Long) {

    /** What one measurement found, and when. */
    data class Sighting(val at: Long, val answered: Boolean)

    private val seen = MutableStateFlow<Sighting?>(null)

    /** The last sighting, or null before the first measurement. */
    val sighting: StateFlow<Sighting?> = seen.asStateFlow()

    private val lock = Any()
    private var underWay: Deferred<Boolean>? = null

    /** Whether the last measurement is recent and nobody answered: the internet does not carry anything now. */
    val isSilent: Boolean get() = seen.value?.let { !it.answered && clock() - it.at < FRESH_MS } == true

    /** A request failed on its way: measures, unless a measurement is under way. Can be called on any thread. */
    fun doubt() {
        begin()
    }

    /** Whether anybody outside answers now. Shares the measurement under way. */
    suspend fun measure(): Boolean = begin().await()

    private fun begin(): Deferred<Boolean> = synchronized(lock) {
        underWay?.takeIf { it.isActive } ?: scope.async {
            probe.anyoneAnswers().also { seen.value = Sighting(clock(), it) }
        }.also { underWay = it }
    }

    companion object {
        /** How long a sighting is believed. */
        const val FRESH_MS = 10_000L
    }
}

/** Whether rpm can serve a stream now. */
fun interface RpmHealth {
    /** Never throws: a failure is a no. */
    suspend fun answers(): Boolean
}

/**
 * `GET /health/stream`, which reads the table that a stream is signed from. The player asks it when a record failed
 * several times while the internet worked, because a failed request cannot tell rpm failing from one track failing.
 * It is asked once and without a token: a retry or a token refresh would be part of the answer. Only 200 is a yes.
 */
class StreamHealth(http: OkHttpClient, private val base: String = Hosts.API) : RpmHealth {
    private val http = http.newBuilder().callTimeout(LIMIT_MS, TimeUnit.MILLISECONDS).retryOnConnectionFailure(false).build()

    override suspend fun answers(): Boolean = withContext(Dispatchers.IO) { ask() }

    private suspend fun ask(): Boolean = try {
        val request = Request.Builder().url(base + "health/stream")
            .header(AppKey.HEADER, AppKey.VALUE).header("Cache-Control", "no-cache").build()
        http.newCall(request).await().use { it.code == 200 }
    } catch (_: IOException) {
        false
    }

    private companion object {
        /** The API answers well inside this, also from a cold start, and the player waits for the answer. */
        const val LIMIT_MS = 5_000L
    }
}
