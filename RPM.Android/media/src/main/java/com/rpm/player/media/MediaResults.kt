package com.rpm.player.media

import java.io.File

/** A canonical copy on disk. sha256 is lowercase hex; it is the key of the blob in rpm cloud. */
data class CanonicalCopy(val file: File, val sha256: String, val size: Long)

/** A Chromaprint fingerprint as the desktop's fpcalc makes it: the compressed text and the raw values. */
data class Fingerprint(val text: String, val raw: IntArray, val seconds: Double) {
    override fun equals(other: Any?): Boolean =
        other is Fingerprint && text == other.text && raw.contentEquals(other.raw) && seconds == other.seconds

    override fun hashCode(): Int = (text.hashCode() * 31 + raw.contentHashCode()) * 31 + seconds.hashCode()
}

/** Integrated loudness by ITU-R BS.1770 in LUFS, and the true peak as a linear amplitude. */
data class Loudness(val lufs: Double, val truePeak: Double)

data class Tag(val key: String, val value: String)

/** The cover picture stored in the file, with its MIME type (image/jpeg or image/png). */
class Picture(val bytes: ByteArray, val mime: String)

/**
 * A file's tags as FFmpeg reads them (the container's first, then the audio stream's), and what its audio is.
 *
 * @property codec FFmpeg's long name of the codec ("AAC (Advanced Audio Coding)"), empty when it is not known.
 * @property bitsPerSample the decoded sample size of a lossless or PCM codec; 0 for a lossy one.
 * @property bitRate bits per second: the audio stream's, or the whole file's when the stream does not say.
 */
data class FileTags(
    val entries: List<Tag>,
    val duration: Double,
    val picture: Picture?,
    val codec: String,
    val channels: Int,
    val sampleRate: Int,
    val bitsPerSample: Int,
    val bitRate: Long,
) {
    /** The first value for key. Keys compare without case: formats write TITLE, title and Title. */
    fun first(key: String): String? = entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value
}

/** A refusal from the media module. message is what FFmpeg said, or "FFmpeg error <code>" when it said nothing. */
class MediaException(val code: Int, message: String) : Exception(message)
