package com.rpm.player.core.net

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.util.Collections

/** A client that answers each request with the next of [answers] (the last one repeats), and keeps the requests. */
class Scripted(private vararg val answers: Answer) {
    data class Answer(val code: Int = 200, val json: String = "{}", val headers: Map<String, String> = emptyMap())

    val asked: MutableList<Request> = Collections.synchronizedList(mutableListOf())

    val http: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val n = synchronized(asked) {
                asked += chain.request()
                asked.size
            }
            val answer = answers[minOf(n, answers.size) - 1]
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(answer.code)
                .message("")
                .apply { answer.headers.forEach { (name, value) -> header(name, value) } }
                .body(answer.json.toResponseBody("application/json".toMediaType()))
                .build()
        }
        .build()

    companion object {
        fun whole(json: String) = Answer(json = json)
        fun partial(json: String, retryAfter: String = "5") =
            Answer(json = json, headers = mapOf(AnswerMarks.PARTIAL_HEADER to "1", "Retry-After" to retryAfter))
        fun busy(retryAfter: String) = Answer(code = 503, headers = mapOf("Retry-After" to retryAfter))
    }
}
