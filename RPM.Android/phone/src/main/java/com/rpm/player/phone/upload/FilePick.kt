package com.rpm.player.phone.upload

import android.content.ContentResolver
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.rpm.player.core.upload.LibraryFacts
import com.rpm.player.core.upload.QueuedTrack
import com.rpm.player.core.upload.TrackOrigin
import java.io.IOException

/**
 * What the system's file picker gave, as queued tracks.
 *
 * @property refused audio files rpm cloud cannot store, so they were not queued.
 * @property sizes the size of each queued file, by track id.
 */
data class FilePickResult(val tracks: List<QueuedTrack>, val refused: Int, val sizes: Map<String, Long>) {
    /** The size of the queued files. */
    val bytes: Long get() = sizes.values.sum()

    /** This pick and a later one. A file of [later] that is queued here already is left out, so its size is counted
     * once. */
    fun adding(later: FilePickResult): FilePickResult {
        val fresh = later.tracks.filter { it.id !in sizes }
        return FilePickResult(tracks + fresh, refused + later.refused, sizes + fresh.associate { it.id to (later.sizes[it.id] ?: 0) })
    }
}

/**
 * Turns picked files and folders into queued tracks. The files stay where they are: a queued track holds the document's
 * address, which the app keeps access to ([DocumentFiles.keep]).
 */
object FilePick {
    /** The web's list of audio extensions. */
    val AUDIO = setOf(".mp3", ".m4a", ".aac", ".flac", ".ogg", ".oga", ".opus", ".wav", ".aif", ".aiff", ".wma", ".alac", ".ape", ".wv", ".mpc")

    /** Audio that the store does not accept. */
    val CANNOT_STORE = setOf(".alac", ".ape", ".mpc")

    /** A file as the document provider describes it. [path] is where it is under the picked folder, or its name. */
    data class Found(val uri: String, val path: String, val mime: String?, val size: Long) {
        val name: String get() = path.substringAfterLast('/')
    }

    /** The audio in [files], in their order. Names that start with "." are skipped, and a file is taken once. */
    fun tracks(files: List<Found>): FilePickResult {
        val tracks = mutableListOf<QueuedTrack>()
        val sizes = LinkedHashMap<String, Long>()
        var refused = 0
        for (file in files) {
            if (file.name.startsWith(".")) continue
            val extension = extension(file.name, file.mime)
            if (extension !in AUDIO) continue
            if (extension in CANNOT_STORE) {
                refused++
                continue
            }
            // The queue needs the size for the time left, so it goes along as the one fact known.
            val track = QueuedTrack(TrackOrigin.File(file.uri), named(file.name, extension), LibraryFacts(fileExtension = extension, bytes = file.size))
            if (track.id in sizes) continue
            tracks += track
            sizes[track.id] = file.size
        }
        return FilePickResult(tracks, refused, sizes)
    }

    /** The file's extension with the dot, in small letters. A provider may show a name without one, and then the type
     * it gives says which it is. */
    fun extension(name: String, mime: String?): String {
        val said = name.substringAfterLast('.', "").lowercase()
        if (said.isNotEmpty() && ".$said" in AUDIO) return ".$said"
        return BY_TYPE[mime?.lowercase()] ?: if (said.isEmpty()) "" else ".$said"
    }

    private fun named(name: String, extension: String): String = if (name.lowercase().endsWith(extension)) name else name + extension

    private val BY_TYPE = mapOf(
        "audio/mpeg" to ".mp3", "audio/mp3" to ".mp3",
        "audio/mp4" to ".m4a", "audio/x-m4a" to ".m4a", "audio/m4a" to ".m4a",
        "audio/aac" to ".aac", "audio/x-aac" to ".aac", "audio/aac-adts" to ".aac",
        "audio/flac" to ".flac", "audio/x-flac" to ".flac", "application/x-flac" to ".flac",
        "audio/ogg" to ".ogg", "application/ogg" to ".ogg", "audio/vorbis" to ".ogg", "audio/opus" to ".opus",
        "audio/wav" to ".wav", "audio/x-wav" to ".wav", "audio/vnd.wave" to ".wav",
        "audio/aiff" to ".aif", "audio/x-aiff" to ".aif",
        "audio/x-ms-wma" to ".wma", "audio/x-wavpack" to ".wv",
    )
}

/** Reads what the system's file picker gave. Everything here blocks, so it is called off the main thread. */
class DocumentFiles(private val resolver: ContentResolver) {
    /** Picked files, in the order they were picked. */
    fun files(picked: List<Uri>): FilePickResult {
        picked.forEach(::keep)
        return FilePick.tracks(
            picked.map { uri ->
                query(uri) { row -> FilePick.Found(uri.toString(), row.getString(1) ?: uri.lastPathSegment.orEmpty(), row.getString(2), row.size()) }
                    .firstOrNull() ?: throw IOException("The picked file could not be read.")
            },
        )
    }

    /** The files under a picked folder, sorted by path. Folders whose names start with "." are not entered. */
    fun folder(tree: Uri): FilePickResult {
        keep(tree)
        val found = mutableListOf<FilePick.Found>()
        val folders = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree) to ""))
        // A provider can list a folder inside itself; each is entered once.
        val entered = HashSet<String>()
        while (folders.isNotEmpty()) {
            val (id, path) = folders.removeFirst()
            if (!entered.add(id)) continue
            query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)) { row ->
                val child = row.getString(0)
                val name = row.getString(1).orEmpty()
                if (row.getString(2) == Document.MIME_TYPE_DIR) {
                    if (!name.startsWith(".")) folders += child to "$path$name/"
                } else {
                    found += FilePick.Found(DocumentsContract.buildDocumentUriUsingTree(tree, child).toString(), path + name, row.getString(2), row.size())
                }
            }
        }
        return FilePick.tracks(found.sortedBy { it.path })
    }

    /** Lets go of the grants no waiting track needs. The system keeps a limited number for each app. */
    fun release(waiting: List<QueuedTrack>) {
        val used = waiting.mapNotNull { (it.origin as? TrackOrigin.File)?.uri }
        for (grant in resolver.persistedUriPermissions) {
            val granted = grant.uri.toString()
            if (used.any { it == granted || it.startsWith("$granted/") }) continue
            try {
                resolver.releasePersistableUriPermission(grant.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
                // The grant went by itself, with the file or its provider.
            }
        }
    }

    /** Keeps access after the app is closed, so a queue goes on at the next start. A provider that does not offer it
     * still lets the app read until then. */
    private fun keep(uri: Uri) {
        try {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
        }
    }

    private fun Cursor.size(): Long = if (isNull(3)) 0 else getLong(3)

    /** A provider belongs to another app and can throw anything of its own; all of it means "not readable". */
    private fun <T> query(uri: Uri, row: (Cursor) -> T): List<T> = try {
        val cursor = resolver.query(uri, COLUMNS, null, null, null) ?: throw IOException("The provider did not answer.")
        cursor.use { buildList { while (it.moveToNext()) add(row(it)) } }
    } catch (e: RuntimeException) {
        throw IOException("The picked files could not be read.", e)
    }

    private companion object {
        val COLUMNS = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
    }
}
