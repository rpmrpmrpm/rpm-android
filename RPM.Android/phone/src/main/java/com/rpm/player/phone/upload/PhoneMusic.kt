package com.rpm.player.phone.upload

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.rpm.player.core.upload.QueuedTrack
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The music on this phone, for the welcome's music step, the Add music sheet and the check for new music: whether rpm
 * may read the music library, its songs and their size, and the files picked.
 *
 * The library is read again when it changes and when the app comes to the screen ([read]), so the counts follow it. All
 * of it is on the main thread but the reads themselves.
 */
class PhoneMusic(context: Context, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("rpm.upload", Context.MODE_PRIVATE)
    private val documents = DocumentFiles(context.contentResolver)
    val library = MusicLibrary(context)

    var access by mutableStateOf(accessNow())
        private set

    /** The library's songs. Null until a read answered, and while rpm may not read the library. */
    var items by mutableStateOf<List<LibraryItem>?>(null)
        private set

    /** The last read failed. [items] keeps the answer before it, if there was one. */
    var unreadable by mutableStateOf(false)
        private set
    var count by mutableStateOf<LibraryCount?>(null)
        private set

    /** Counts the reads that answered. */
    var listing by mutableIntStateOf(0)
        private set

    /** The files picked in this launch, all picks together. Null until the first pick. */
    var files by mutableStateOf<FilePickResult?>(null)
        private set

    /** The last pick could not be read (a file or folder that cannot be opened). */
    var filesUnreadable by mutableStateOf(false)
        private set

    /** Counts the reads that started. A read applies only while it is the newest, so a slow read cannot put an older
     * listing over a newer one. */
    private var reads = 0
    private var listener: Job? = null
    private var afterChange: Job? = null

    /** The person answered Android's question. [mayAskAgain] is false once Android will not show it again. */
    suspend fun answered(mayAskAgain: Boolean) {
        prefs.edit().putBoolean(KEY_REFUSED, !library.mayRead && !mayAskAgain).apply()
        read()
    }

    /** Reads the library, when rpm may. The person can change the access in the phone's settings at any time, so it is
     * checked on each read. */
    suspend fun read() {
        access = accessNow()
        val asked = ++reads
        if (access != MusicAccess.Granted) {
            items = null
            count = null
            unreadable = false
            return
        }
        listen()
        try {
            val read = library.items()
            if (asked != reads) return
            items = read
            count = LibraryCount.of(read)
            unreadable = false
            listing++
        } catch (_: MusicLibraryUnreadable) {
            if (asked == reads) unreadable = true
        }
    }

    /** The library's playlists that hold some of [tracks]. A failed read gives none: the tracks are uploaded all the
     * same, and the person can make the playlists in rpm. */
    suspend fun playlists(tracks: List<QueuedTrack>) = try {
        val ids = tracks.mapTo(HashSet()) { it.id }
        val songs = items.orEmpty().filter { it.trackId in ids }
        val lists = library.playlists()
        PickerList(songs, lists, null).run { queuedPlaylists(lists.mapTo(HashSet()) { it.sourceId }) }.filter { it.members.isNotEmpty() }
    } catch (_: MusicLibraryUnreadable) {
        emptyList()
    }

    /** Files the system's picker gave. They are added to the files picked before. */
    suspend fun pickFiles(picked: List<Uri>) = pick { documents.files(picked) }

    /** A folder the system's picker gave, with everything under it. */
    suspend fun pickFolder(tree: Uri) = pick { documents.folder(tree) }

    private suspend fun pick(read: () -> FilePickResult) {
        try {
            val picked = withContext(Dispatchers.IO) { read() }
            files = files?.adding(picked) ?: picked
            filesUnreadable = false
        } catch (_: IOException) {
            filesUnreadable = true
        }
    }

    /** The upload took the picked files: the next pick starts empty. */
    fun forgetFiles() {
        files = null
        filesUnreadable = false
    }

    suspend fun releaseFiles(waiting: List<QueuedTrack>) = withContext(Dispatchers.IO) { documents.release(waiting) }

    /** Reads again when the library changes. Started by the first read with access, and kept for the life of the app.
     * Copying music to the phone changes the library many times in a row, so the read waits until no change came for
     * [SETTLE_MS]. */
    private fun listen() {
        if (listener != null) return
        listener = scope.launch {
            library.changes.collect {
                afterChange?.cancel()
                afterChange = scope.launch {
                    delay(SETTLE_MS)
                    read()
                }
            }
        }
    }

    private fun accessNow(): MusicAccess = when {
        library.mayRead -> MusicAccess.Granted
        prefs.getBoolean(KEY_REFUSED, false) -> MusicAccess.Refused
        else -> MusicAccess.NotAsked
    }

    private companion object {
        const val KEY_REFUSED = "music.refused"
        const val SETTLE_MS = 2_000L
    }
}
