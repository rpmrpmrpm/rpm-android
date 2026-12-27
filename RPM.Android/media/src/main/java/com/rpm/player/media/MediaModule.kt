package com.rpm.player.media

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The only way to call rpm's media module (FFmpeg and Chromaprint behind a small C interface).
 *
 * The C module keeps the words of its last error in one global buffer and sets FFmpeg's global log
 * callback, so two calls at the same time would mix their errors. Every call therefore runs on one
 * dispatcher that runs one task at a time. The native functions are private to this class, so no other
 * code can reach them.
 *
 * Paths and text cross JNI as UTF-8 byte arrays, not as Java strings. JNI's string functions use modified
 * UTF-8, which writes characters outside the BMP (emoji, for example) differently from UTF-8, so a file
 * name with one would not open, and a tag with one could stop the app.
 */
class MediaModule private constructor() {
    companion object {
        val shared = MediaModule()

        /** Whether this build holds librpmmedia.so. A build without rpm.ffmpegRoot does not. */
        val isAvailable: Boolean by lazy {
            try {
                System.loadLibrary("rpmmedia")
                true
            } catch (e: UnsatisfiedLinkError) {
                false
            }
        }
    }

    private val dispatcher = Dispatchers.IO.limitedParallelism(1)

    /**
     * Writes the canonical copy of source to output and returns its hash. The extension of output chooses
     * the container, as it does for the desktop's ffmpeg: give it the extension of the source file.
     */
    suspend fun canonical(source: File, output: File): CanonicalCopy = call {
        var code = nativeCanonical(source.utf8(), output.utf8(), false)
        if (code < 0 && needsMp4Retry(output.extension, lastWords())) {
            code = nativeCanonical(source.utf8(), output.utf8(), true)
        }
        if (code < 0) {
            val error = lastError(code)
            output.delete()
            throw error
        }
        hashed(output)
    }

    suspend fun fingerprint(file: File): Fingerprint = call {
        val made = nativeFingerprint(file.utf8())
        if (made == 0L) throw lastError(-1)
        try {
            Fingerprint(
                text = nativeFingerprintText(made).text(),
                raw = nativeFingerprintRaw(made),
                seconds = nativeFingerprintSeconds(made),
            )
        } finally {
            nativeFingerprintClose(made)
        }
    }

    /**
     * Writes a rendition of file: AAC-LC at the given rate in a faststart MP4, 44.1 kHz stereo, as rpm
     * cloud streams it. seconds of 0 means the whole track, otherwise its first seconds.
     */
    suspend fun rendition(file: File, output: File, kilobits: Int, seconds: Double): Unit = call {
        val decoder = open(file, 44100)
        try {
            val code = nativeEncode(decoder, output.utf8(), kilobits, seconds)
            if (code < 0) {
                val error = lastError(code)
                output.delete()
                throw error
            }
        } finally {
            nativeClose(decoder)
        }
    }

    /** How many stereo frames file decodes to at sampleRate, with the encoder's padding removed. */
    suspend fun decodedFrames(file: File, sampleRate: Int): Long = call {
        val decoder = open(file, sampleRate)
        try {
            val frames = nativeCountFrames(decoder)
            if (frames < 0) throw lastError(frames.toInt())
            frames
        } finally {
            nativeClose(decoder)
        }
    }

    /** The loudness of file, or null when it holds nothing above the absolute gate (silence, or too short). */
    suspend fun loudness(file: File): Loudness? = call {
        // lufs, true peak, and 1 when there is signal.
        val measured = DoubleArray(3)
        val code = nativeLoudness(file.utf8(), measured)
        if (code < 0) throw lastError(code)
        if (measured[2] == 0.0) null else Loudness(lufs = measured[0], truePeak = measured[1])
    }

    /** The tags and the picture of file. */
    suspend fun tags(file: File): FileTags = call {
        val read = nativeTags(file.utf8())
        if (read == 0L) throw lastError(-1)
        try {
            val entries = (0 until nativeTagsCount(read)).map { index ->
                Tag(nativeTagsKey(read, index).text(), nativeTagsValue(read, index).text())
            }
            val bytes = nativeTagsPicture(read)
            val mime = nativeTagsPictureMime(read)
            val picture = if (bytes != null && mime != null) Picture(bytes, mime.text()) else null
            FileTags(
                entries = entries,
                duration = nativeTagsDuration(read),
                picture = picture,
                codec = nativeTagsCodec(read).text(),
                channels = nativeTagsChannels(read),
                sampleRate = nativeTagsSampleRate(read),
                bitsPerSample = nativeTagsBitsPerSample(read),
                bitRate = nativeTagsBitRate(read),
            )
        } finally {
            nativeTagsClose(read)
        }
    }

    /** Opens file for decoding. Runs inside call; the caller closes the decoder. */
    private fun open(file: File, sampleRate: Int): Long {
        val decoder = nativeOpen(file.utf8(), sampleRate)
        if (decoder == 0L) throw lastError(-1)
        return decoder
    }

    /** Runs work on the dispatcher. Call the native functions only inside work. */
    private suspend fun <T> call(work: () -> T): T {
        if (!isAvailable) throw MediaException(-1, "librpmmedia.so is not in this build")
        return withContext(dispatcher) { work() }
    }

    /** What FFmpeg said during the last call. Runs inside call. */
    private fun lastWords(): String = nativeLastError().text().trim()

    private fun lastError(code: Int): MediaException =
        MediaException(code, lastWords().ifEmpty { "FFmpeg error $code" })

    private external fun nativeCanonical(input: ByteArray, output: ByteArray, forceMp4: Boolean): Int
    private external fun nativeLastError(): ByteArray
    private external fun nativeFingerprint(path: ByteArray): Long
    private external fun nativeFingerprintText(fingerprint: Long): ByteArray
    private external fun nativeFingerprintRaw(fingerprint: Long): IntArray
    private external fun nativeFingerprintSeconds(fingerprint: Long): Double
    private external fun nativeFingerprintClose(fingerprint: Long)
    private external fun nativeOpen(path: ByteArray, sampleRate: Int): Long
    private external fun nativeCountFrames(decoder: Long): Long
    private external fun nativeEncode(decoder: Long, output: ByteArray, kilobits: Int, seconds: Double): Int
    private external fun nativeClose(decoder: Long)
    private external fun nativeLoudness(path: ByteArray, measured: DoubleArray): Int
    private external fun nativeTags(path: ByteArray): Long
    private external fun nativeTagsCount(tags: Long): Int
    private external fun nativeTagsKey(tags: Long, index: Int): ByteArray
    private external fun nativeTagsValue(tags: Long, index: Int): ByteArray
    private external fun nativeTagsDuration(tags: Long): Double
    private external fun nativeTagsCodec(tags: Long): ByteArray
    private external fun nativeTagsChannels(tags: Long): Int
    private external fun nativeTagsSampleRate(tags: Long): Int
    private external fun nativeTagsBitsPerSample(tags: Long): Int
    private external fun nativeTagsBitRate(tags: Long): Long
    private external fun nativeTagsPicture(tags: Long): ByteArray?
    private external fun nativeTagsPictureMime(tags: Long): ByteArray?
    private external fun nativeTagsClose(tags: Long)
}

private val mp4Family = setOf("m4a", "mp4", "m4b")

/**
 * Whether a refused canonical copy is tried again with the generic MP4 muxer, as the desktop's
 * CanonicalAudio does: the muxer that .m4a chooses refuses some codecs (E-AC-3, for example).
 */
internal fun needsMp4Retry(extension: String, error: String): Boolean {
    if (extension.lowercase() !in mp4Family) return false
    val said = error.lowercase()
    return "could not find tag for codec" in said || "could not write header" in said
}

/** The SHA-256 and size of a file, read in 1 MiB parts. */
private fun hashed(file: File): CanonicalCopy {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(1 shl 20)
    var size = 0L
    file.inputStream().use { input ->
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
            size += read
        }
    }
    val hex = digest.digest().joinToString("") { "%02x".format(it) }
    return CanonicalCopy(file, hex, size)
}

private fun File.utf8(): ByteArray = path.toByteArray(Charsets.UTF_8)

private fun ByteArray.text(): String = String(this, Charsets.UTF_8)
