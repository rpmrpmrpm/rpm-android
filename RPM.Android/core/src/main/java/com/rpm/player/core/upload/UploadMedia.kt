package com.rpm.player.core.upload

import java.io.File

/**
 * What the engine asks of the media module. The phone's `:media` module is the real one (`:core` does not depend on it,
 * because the TV app ships without it); the tests use a fake.
 */
interface UploadMedia {
    /** Writes the canonical copy of [source] to [output]: the bytes every rpm app makes of the same audio. */
    suspend fun canonical(source: File, output: File): CanonicalCopy
    suspend fun tags(file: File): FileTags
    suspend fun fingerprint(file: File): Fingerprint

    /** An AAC copy at [kilobits]. [seconds] of 0 is the whole track, otherwise its first seconds. */
    suspend fun rendition(file: File, output: File, kilobits: Int, seconds: Double)

    /** Null when the file holds nothing loud enough to measure. */
    suspend fun loudness(file: File): Loudness?

    /** A picture of another kind (GIF, BMP) as a JPEG, or null when it cannot be read. */
    suspend fun jpeg(picture: Picture): Picture?
}

/** A canonical copy on disk. [sha256] is lower-case hex; it is the key of the blob in rpm cloud. */
data class CanonicalCopy(val file: File, val sha256: String, val size: Long)

/** Chromaprint's raw values and the length they cover. */
class Fingerprint(val raw: List<Int>, val seconds: Double)

/** Integrated loudness in LUFS, and the true peak as a linear amplitude. */
data class Loudness(val lufs: Double, val truePeak: Double)

/** A picture and its MIME type. */
class Picture(val bytes: ByteArray, val mime: String)

/**
 * A file's tags as FFmpeg reads them, and what its audio stream is.
 *
 * @property duration seconds, or 0 when the file does not say.
 * @property codec FFmpeg's long name of the codec ("AAC (Advanced Audio Coding)"), empty when it is not known.
 * @property bitsPerSample the decoded sample size of a lossless or PCM codec; 0 for a lossy one.
 * @property bitRate bits per second: the audio stream's, or the whole file's when the stream does not say.
 */
data class FileTags(
    val entries: List<Pair<String, String>> = emptyList(),
    val duration: Double = 0.0,
    val picture: Picture? = null,
    val codec: String = "",
    val channels: Int = 0,
    val sampleRate: Int = 0,
    val bitsPerSample: Int = 0,
    val bitRate: Long = 0,
) {
    /** The first value for [key]. Keys compare without case: formats write TITLE, title and Title. */
    fun first(key: String): String? = entries.firstOrNull { it.first.equals(key, ignoreCase = true) }?.second
}

/** A refusal from the media module. The message is what FFmpeg said ([Failure] reads it). */
class MediaFailure(message: String) : Exception(message)
