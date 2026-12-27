package com.rpm.player.phone.upload

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.rpm.player.core.upload.CanonicalCopy
import com.rpm.player.core.upload.FileTagReader
import com.rpm.player.core.upload.FileTags
import com.rpm.player.core.upload.Fingerprint
import com.rpm.player.core.upload.Loudness
import com.rpm.player.core.upload.MediaFailure
import com.rpm.player.core.upload.Picture
import com.rpm.player.core.upload.PlayCounter
import com.rpm.player.core.upload.PreparedTrack
import com.rpm.player.core.upload.QueuedTrack
import com.rpm.player.core.upload.SourceUnreadable
import com.rpm.player.core.upload.TrackOrigin
import com.rpm.player.core.upload.TrackReader
import com.rpm.player.core.upload.UploadMedia
import com.rpm.player.core.upload.filledFrom
import com.rpm.player.media.MediaException
import com.rpm.player.media.MediaModule
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The media module as the upload engine asks for it. */
class PhoneMedia(private val module: MediaModule = MediaModule.shared) : UploadMedia {
    override suspend fun canonical(source: File, output: File) = said { module.canonical(source, output).let { CanonicalCopy(it.file, it.sha256, it.size) } }

    override suspend fun tags(file: File) = said {
        module.tags(file).let { tags ->
            FileTags(
                entries = tags.entries.map { it.key to it.value },
                duration = tags.duration,
                picture = tags.picture?.let { Picture(it.bytes, it.mime) },
                codec = tags.codec,
                channels = tags.channels,
                sampleRate = tags.sampleRate,
                bitsPerSample = tags.bitsPerSample,
                bitRate = tags.bitRate,
            )
        }
    }

    override suspend fun fingerprint(file: File) = said { module.fingerprint(file).let { Fingerprint(it.raw.asList(), it.seconds) } }

    override suspend fun rendition(file: File, output: File, kilobits: Int, seconds: Double) = said { module.rendition(file, output, kilobits, seconds) }

    override suspend fun loudness(file: File) = said { module.loudness(file)?.let { Loudness(it.lufs, it.truePeak) } }

    override suspend fun jpeg(picture: Picture): Picture? = withContext(Dispatchers.Default) {
        BitmapFactory.decodeByteArray(picture.bytes, 0, picture.bytes.size)?.let(::jpegOf)
    }

    private suspend fun <T> said(work: suspend () -> T): T = try {
        work()
    } catch (e: MediaException) {
        throw MediaFailure(e.message.orEmpty())
    }
}

internal fun jpegOf(bitmap: Bitmap): Picture? {
    val bytes = ByteArrayOutputStream()
    return if (bitmap.compress(Bitmap.CompressFormat.JPEG, 90, bytes)) Picture(bytes.toByteArray(), "image/jpeg") else null
}

/**
 * Reads a queued song or file through its content address. The media module needs a file it can open by name, so it is
 * given the open descriptor's name (`/proc/self/fd/<n>`). Some providers hand out a descriptor that cannot be opened
 * again, or a stream; that audio is copied into the track's own folder first.
 */
class PhoneReader(private val resolver: ContentResolver, private val library: MusicLibrary, private val media: UploadMedia) : TrackReader {
    override suspend fun prepare(track: QueuedTrack, folder: File): PreparedTrack = when (val origin = track.origin) {
        is TrackOrigin.Library -> {
            val facts = track.facts
            val read = open(MusicLibrary.uriOf(origin.id), facts?.fileExtension.orEmpty(), folder)
            read.prepared { tags ->
                val cover = tags.picture ?: library.cover(origin.id, COVER_EDGE)?.let(::jpegOf)
                PreparedTrack(
                    read.file, read.extension, read.size,
                    FileTagReader.tags(tags).let { own -> facts?.let(own::filledFrom) ?: own },
                    cover, plays(read), read.close,
                )
            }
        }
        // No title is made up for a file without one: the file name is used in its place when it is filed.
        is TrackOrigin.File -> {
            val read = open(Uri.parse(origin.uri), track.facts?.fileExtension?.ifEmpty { null } ?: FilePick.extension(track.name, null), folder)
            read.prepared { tags -> PreparedTrack(read.file, read.extension, read.size, FileTagReader.tags(tags), tags.picture, plays(read), read.close) }
        }
    }

    private class Opened(val file: File, val extension: String, val size: Long, val close: () -> Unit)

    private suspend fun Opened.prepared(make: suspend (FileTags) -> PreparedTrack): PreparedTrack = try {
        make(media.tags(file))
    } catch (e: Throwable) {
        close()
        throw e
    }

    private suspend fun open(uri: Uri, extension: String, folder: File): Opened = withContext(Dispatchers.IO) {
        val descriptor = try {
            resolver.openFileDescriptor(uri, "r")
        } catch (e: IOException) {
            throw SourceUnreadable("The file is no longer there: ${e.javaClass.simpleName}")
        } catch (e: RuntimeException) {
            // Another app's provider can throw anything; SecurityException means the access is gone.
            throw SourceUnreadable("The file cannot be opened: ${e.javaClass.simpleName}")
        } ?: throw SourceUnreadable("The file cannot be opened.")
        val named = File("/proc/self/fd/${descriptor.fd}")
        if (descriptor.statSize > 0 && opens(named)) {
            Opened(named, extension, descriptor.statSize, close = { runCatching { descriptor.close() } })
        } else {
            val copy = File(folder, "source$extension")
            try {
                ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { from -> copy.outputStream().use { from.copyTo(it) } }
            } catch (e: IOException) {
                copy.delete()
                throw SourceUnreadable("The file could not be read to its end.")
            }
            Opened(copy, extension, copy.length(), close = { copy.delete() })
        }
    }

    private fun opens(file: File): Boolean = try {
        FileInputStream(file).use { it.read() >= 0 }
    } catch (_: IOException) {
        false
    }

    /** Only an MP3's tags carry a counter that rpm reads. */
    private suspend fun plays(read: Opened): Int = if (read.extension != ".mp3") 0 else withContext(Dispatchers.IO) {
        try {
            FileInputStream(read.file).buffered().use { it: InputStream -> PlayCounter.read(it) }
        } catch (_: IOException) {
            0
        }
    }

    private companion object {
        /** The longest edge asked of the library's cover, as the iPhone's. */
        const val COVER_EDGE = 1200
    }
}
