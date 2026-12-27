package com.rpm.player.core.upload

import com.rpm.player.core.net.await
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source

/** Sends a file to a presigned address in rpm's store. The address carries its own permission, so the request carries
 * no credential of rpm's. */
interface Transfers {
    /** [progress] is the part of the file handed to the network, from 0 to 1, on any thread. Throws [TransferRefused]
     * or an [IOException]. Cancelling the caller cancels the transfer. */
    suspend fun put(file: File, address: String, contentType: String, checksum: String?, progress: (Double) -> Unit)
}

/** The store answered with a status that is not a success. */
class TransferRefused(val status: Int) : Exception("The store answered $status.")

/** Sends through OkHttp. [http] must not add rpm's headers to a request for the store. */
class StoreTransfers(http: OkHttpClient) : Transfers {
    // The store answers a large file only after it has checked all of it.
    private val http = http.newBuilder().readTimeout(2, TimeUnit.MINUTES).writeTimeout(1, TimeUnit.MINUTES).build()

    override suspend fun put(file: File, address: String, contentType: String, checksum: String?, progress: (Double) -> Unit) {
        val request = Request.Builder().url(address).put(FileBody(file, contentType, progress))
            .apply { if (checksum != null) header("x-amz-checksum-sha256", checksum) }
            .build()
        http.newCall(request).await().use { if (it.code !in 200..299) throw TransferRefused(it.code) }
        progress(1.0)
    }

    private class FileBody(private val file: File, private val type: String, private val progress: (Double) -> Unit) : RequestBody() {
        private val size = file.length()

        override fun contentType() = type.toMediaType()

        override fun contentLength() = size

        override fun writeTo(sink: BufferedSink) {
            file.source().use { from ->
                var sent = 0L
                while (true) {
                    val read = from.read(sink.buffer, PART)
                    if (read < 0) break
                    sent += read
                    // Past the buffer, so the progress is what the network took and not what was read from disk.
                    sink.flush()
                    if (size > 0) progress(sent.toDouble() / size)
                }
            }
        }
    }

    private companion object {
        const val PART = 64L * 1024
    }
}

/** Runs [work] and gives null for a failure. A cancellation is not a failure and goes on. */
internal suspend fun <T> orNull(work: suspend () -> T): T? = try {
    work()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    null
}
