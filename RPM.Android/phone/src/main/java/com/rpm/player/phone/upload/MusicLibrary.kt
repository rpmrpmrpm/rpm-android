package com.rpm.player.phone.upload

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.ContextCompat
import com.rpm.player.core.upload.LibraryFacts
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext

/** MediaStore gave no answer. This is not an empty library. */
class MusicLibraryUnreadable(cause: Throwable? = null) : Exception("The music library could not be read.", cause)

/** The phone's music library (MediaStore): its songs, its playlists, its covers, and when it changes. */
class MusicLibrary(private val context: Context) {
    private val resolver: ContentResolver get() = context.contentResolver

    /** Whether the person has let rpm read the library. */
    val mayRead: Boolean get() = ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Every song the store can keep. Read off the main thread: a large library takes a while. */
    suspend fun items(): List<LibraryItem> = read(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, COLUMNS, "${MediaStore.Audio.Media.IS_MUSIC} != 0") { row ->
        val path = row.text("_data").orEmpty()
        val name = row.text(MediaStore.Audio.Media.DISPLAY_NAME) ?: path.substringAfterLast('/')
        LibraryRow(
            id = row.whole(MediaStore.Audio.Media._ID),
            albumId = row.whole(MediaStore.Audio.Media.ALBUM_ID),
            fileName = name,
            folder = path.substringBeforeLast('/', "").substringAfterLast('/'),
            mime = row.text(MediaStore.Audio.Media.MIME_TYPE),
            title = row.text(MediaStore.Audio.Media.TITLE),
            artist = row.text(MediaStore.Audio.Media.ARTIST),
            albumArtist = row.text(ALBUM_ARTIST),
            album = row.text(MediaStore.Audio.Media.ALBUM),
            genre = row.text(GENRE),
            composer = row.text(MediaStore.Audio.Media.COMPOSER),
            track = row.whole(MediaStore.Audio.Media.TRACK).toInt(),
            year = row.whole(MediaStore.Audio.Media.YEAR).toInt(),
            milliseconds = row.whole(MediaStore.Audio.Media.DURATION),
            bytes = row.whole(MediaStore.Audio.Media.SIZE),
        ).item()
    }.filterNotNull()

    /** The person's playlists, with their songs in the playlist's order. Android files a playlist under its own kind of
     * media, and from Android 13 an app sees only those it may read, so this is often empty. */
    @Suppress("DEPRECATION")
    suspend fun playlists(): List<LibraryPlaylist> {
        val lists = read(MediaStore.Audio.Playlists.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Playlists._ID, MediaStore.Audio.Playlists.NAME)) { row ->
            row.whole(MediaStore.Audio.Playlists._ID) to row.text(MediaStore.Audio.Playlists.NAME).orEmpty()
        }
        return lists.map { (id, name) ->
            val songs = read(
                MediaStore.Audio.Playlists.Members.getContentUri("external", id),
                arrayOf(MediaStore.Audio.Playlists.Members.AUDIO_ID),
                order = MediaStore.Audio.Playlists.Members.PLAY_ORDER,
            ) { row -> row.getLong(0) }
            LibraryPlaylist(id.toString(), name, songs)
        }
    }

    /** One value each time the library changes. */
    val changes: Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        resolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }

    /** The cover of a song at about [edge] pixels, or null when it has none. [albumId] finds it on Android 9, and is
     * looked up when it is not given. */
    suspend fun cover(id: Long, edge: Int, albumId: Long? = null): Bitmap? = withContext(Dispatchers.IO) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.loadThumbnail(uriOf(id), Size(edge, edge), null)
            } else {
                val album = albumId ?: albumOf(id) ?: return@withContext null
                val art = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), album)
                val bytes = resolver.openInputStream(art)?.use { it.readBytes() } ?: return@withContext null
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample(bytes, edge) })
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun albumOf(id: Long): Long? =
        resolver.query(uriOf(id), arrayOf(MediaStore.Audio.Media.ALBUM_ID), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else null }

    private fun sample(bytes: ByteArray, edge: Int): Int {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var by = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (by * 2) >= edge) by *= 2
        return by
    }

    private suspend fun <T> read(uri: Uri, columns: Array<String>, where: String? = null, order: String? = null, row: (Cursor) -> T): List<T> =
        withContext(Dispatchers.IO) {
            try {
                val cursor = resolver.query(uri, columns, where, null, order) ?: throw MusicLibraryUnreadable()
                cursor.use { buildList { while (it.moveToNext()) add(row(it)) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RuntimeException) {
                // The media provider passes its own failures on as they are: SQLiteException, SecurityException.
                throw MusicLibraryUnreadable(e)
            }
        }

    private fun Cursor.text(column: String): String? = getColumnIndex(column).takeIf { it >= 0 }?.let(::getString)
    private fun Cursor.whole(column: String): Long = getColumnIndex(column).takeIf { it >= 0 }?.let(::getLong) ?: 0

    companion object {
        val PERMISSION: String =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

        fun uriOf(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

        /** Public from Android 11. The column is there before it too. */
        private const val ALBUM_ARTIST = "album_artist"
        private const val GENRE = "genre"

        private val COLUMNS: Array<String> = listOfNotNull(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DISPLAY_NAME, "_data",
            MediaStore.Audio.Media.MIME_TYPE, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, ALBUM_ARTIST,
            MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.COMPOSER, MediaStore.Audio.Media.TRACK, MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.SIZE,
            GENRE.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.R },
        ).toTypedArray()
    }
}

/** A song as MediaStore lists it. */
data class LibraryRow(
    val id: Long,
    val albumId: Long = 0,
    val fileName: String = "",
    val folder: String = "",
    val mime: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val albumArtist: String? = null,
    val album: String? = null,
    val genre: String? = null,
    val composer: String? = null,
    val track: Int = 0,
    val year: Int = 0,
    val milliseconds: Long = 0,
    val bytes: Long = 0,
) {
    /**
     * The song as rpm keeps it, or null for a file the store cannot keep.
     *
     * **MediaStore makes names up where the file has none**: the artist is then `<unknown>`, the title the file's name
     * and the album its folder's. These are left out. The title and the album are taken as made up only when the artist
     * is missing as well, because a properly named file is often in a folder with the album's name.
     */
    fun item(): LibraryItem? {
        val extension = FilePick.extension(fileName, mime)
        if (extension !in FilePick.AUDIO || extension in FilePick.CANNOT_STORE) return null
        val artist = known(artist)
        val untagged = artist == null
        val album = known(album)?.takeUnless { it == folder && (untagged || it in SHARED_FOLDERS) }
        return LibraryItem(
            id,
            albumId,
            LibraryFacts(
                title = known(title)?.takeUnless { untagged && it == fileName.substringBeforeLast('.') },
                artist = artist,
                albumArtist = known(albumArtist),
                album = album,
                genre = known(genre),
                composer = known(composer),
                // The disc number is in the thousands of the track number.
                trackNumber = track.coerceAtLeast(0) % 1000,
                discNumber = track.coerceAtLeast(0) / 1000,
                year = year.coerceAtLeast(0),
                duration = milliseconds.coerceAtLeast(0) / 1000.0,
                fileExtension = extension,
                bytes = bytes.coerceAtLeast(0),
            ),
            fileName,
            folder,
        )
    }

    private fun known(value: String?): String? = value?.trim()?.takeUnless { it.isEmpty() || it == MediaStore.UNKNOWN_STRING }

    private companion object {
        /** Folders that hold everything, so no record is named after them. */
        val SHARED_FOLDERS = setOf("Download", "Music", "0")
    }
}
