package com.rpm.player.core.upload

import com.rpm.player.core.cloud.ByteRange
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * The answer to the store's challenge: SHA-256 over the nonce and then the bytes of each range. Only someone who holds
 * the file can answer, which is what stops the shared store from handing out music for knowing a hash.
 */
internal object Challenge {
    /** A range the file does not hold. */
    class OutsideFile : Exception("The challenge asks for bytes outside the file.")

    /** Lower-case hex, one answer per range. The ranges are read from the file one at a time, so a large file is never
     * loaded whole. */
    fun answers(file: File, nonce: ByteArray, ranges: List<ByteRange>): List<String> = RandomAccessFile(file, "r").use { from ->
        val size = from.length()
        val part = ByteArray(1 shl 20)
        ranges.map { range ->
            if (range.offset < 0 || range.length <= 0 || range.offset > size - range.length) throw OutsideFile()
            val hash = MessageDigest.getInstance("SHA-256")
            hash.update(nonce)
            from.seek(range.offset)
            var left = range.length
            while (left > 0) {
                val read = from.read(part, 0, minOf(left, part.size.toLong()).toInt())
                // The file became shorter while it was read.
                if (read <= 0) throw OutsideFile()
                hash.update(part, 0, read)
                left -= read
            }
            hash.digest().hex()
        }
    }
}

internal fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }

internal fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).hex()
