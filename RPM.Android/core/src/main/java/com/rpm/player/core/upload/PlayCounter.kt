package com.rpm.player.core.upload

import java.io.EOFException
import java.io.InputStream

/**
 * The play counter that some players write into an MP3's tags: the ID3v2 frame PCNT, or the counter at the end of a
 * POPM frame (a rating). The phone's music library keeps no counts of its own, so this is the only place a count can
 * come from. FFmpeg does not report either frame, so they are read here.
 */
object PlayCounter {
    /** A tag that claims to be larger than this is not read. Pictures make a tag large; a counter does not. */
    private const val MOST_FRAMES = 2_000

    /** The largest counter in the tag at the start of [input], or 0 when there is none. It reads no further than the
     * tag. An input that ends early gives what was read. */
    fun read(input: InputStream): Int {
        val head = input.exactly(10) ?: return 0
        val version = head[3].toInt()
        val flags = head[5].toInt()
        // Version 2.2 names frames with three letters and few tools write counters in it. An unsynchronised tag has
        // bytes added in between, and an extended header moves the frames; both are rare, and are left alone.
        if (head[0] != 'I'.code.toByte() || head[1] != 'D'.code.toByte() || head[2] != '3'.code.toByte()) return 0
        if (version != 3 && version != 4 || flags and 0xC0 != 0) return 0

        var left = syncSafe(head, 6).toLong()
        var most = 0L
        var frames = 0
        while (left > 10 && frames++ < MOST_FRAMES) {
            val frame = input.exactly(10) ?: break
            // Padding after the last frame.
            if (frame[0].toInt() == 0) break
            val id = String(frame, 0, 4, Charsets.ISO_8859_1)
            val size = if (version == 4) syncSafe(frame, 4).toLong() else unsigned(frame, 4, 4)
            left -= 10 + size
            if (left < 0) break
            if ((id == "PCNT" || id == "POPM") && size in 1..1024 && frame[9].toInt() == 0) {
                val body = input.exactly(size.toInt()) ?: break
                most = maxOf(most, if (id == "PCNT") counter(body, 0) else afterRating(body))
            } else if (!input.pass(size)) {
                break
            }
        }
        return most.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    /** POPM is an address that ends with a zero, one byte of rating, and then the counter, which may be left out. */
    private fun afterRating(body: ByteArray): Long {
        val end = body.indexOf(0.toByte())
        return if (end < 0) 0 else counter(body, end + 2)
    }

    /** The counter is four bytes, or more once four are too few. */
    private fun counter(body: ByteArray, from: Int): Long =
        if (body.size - from !in 4..7) 0 else unsigned(body, from, body.size - from)

    private fun unsigned(bytes: ByteArray, from: Int, count: Int): Long =
        (from until from + count).fold(0L) { sum, at -> (sum shl 8) or (bytes[at].toLong() and 0xFF) }

    /** Four bytes of seven bits each. */
    private fun syncSafe(bytes: ByteArray, from: Int): Int =
        (from until from + 4).fold(0) { sum, at -> (sum shl 7) or (bytes[at].toInt() and 0x7F) }

    private fun InputStream.exactly(count: Int): ByteArray? {
        val bytes = ByteArray(count)
        var have = 0
        while (have < count) {
            val read = read(bytes, have, count - have)
            if (read < 0) return null
            have += read
        }
        return bytes
    }

    private fun InputStream.pass(count: Long): Boolean {
        var left = count
        while (left > 0) {
            val passed = try { skip(left) } catch (e: EOFException) { 0L }
            if (passed > 0) left -= passed else if (read() < 0) return false else left--
        }
        return true
    }
}
