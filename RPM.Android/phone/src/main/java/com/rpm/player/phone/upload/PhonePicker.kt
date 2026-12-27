package com.rpm.player.phone.upload

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rpm.player.core.R
import com.rpm.player.core.upload.QueuedPlaylist
import com.rpm.player.core.upload.QueuedTrack
import com.rpm.player.phone.PhoneApplication
import com.rpm.player.phone.design.Backdrop
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.Weight
import com.rpm.player.phone.design.display
import com.rpm.player.phone.design.displayBold
import com.rpm.player.phone.design.rememberHaptics
import com.rpm.player.phone.library.Segments
import com.rpm.player.phone.ui.RecordSpinner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What the picker shows and what is ticked. It lives with the sheet and not with the list, because the sheet's header
 * has the All key.
 *
 * @param waiting the tracks that wait, when the picker chooses what to upload to a full store: they start ticked. Null
 *   for Add music, where every album the collection does not hold starts ticked.
 */
@Stable
internal class PickerBook(private val waiting: Set<String>?) {
    enum class Tab { Albums, Playlists, Songs }
    enum class PlaylistsRead { Reading, Read, Failed }

    var tab by mutableStateOf(Tab.Albums)
    var list by mutableStateOf<PickerList?>(null)
        private set
    var playlistsRead by mutableStateOf(PlaylistsRead.Reading)
        private set

    /** The queued-track ids ticked: songs, and the songs of albums. */
    var tracks by mutableStateOf<Set<String>>(emptySet())

    /** The source ids of the playlists ticked. */
    var lists by mutableStateOf<Set<String>>(emptySet())

    /** Builds the list for the library as it is read now. Run again when it changes; the ticks stay. */
    suspend fun build(desk: UploadDesk) {
        val items = desk.music.items ?: return
        val playlists = try {
            desk.music.library.playlists().also { playlistsRead = PlaylistsRead.Read }
        } catch (_: MusicLibraryUnreadable) {
            playlistsRead = PlaylistsRead.Failed
            emptyList()
        }
        // Off the main thread: it sorts and compares every song of the phone.
        val (built, start) = withContext(Dispatchers.Default) {
            PickerList(items, playlists, desk.held()).let { it to (waiting ?: it.startTicks()) }
        }
        // The first list sets the ticks. Later lists keep what the person ticked.
        if (list == null) tracks = start
        list = built
    }

    /** Ticks everything in the tab shown that the collection does not hold. What is held is ticked by tapping it. */
    fun pickAll() {
        val list = list ?: return
        when (tab) {
            Tab.Albums -> tracks = tracks + list.startTicks()
            Tab.Playlists -> lists = lists + list.playlists.map { it.sourceId }.filter { it !in list.heldPlaylists }
            Tab.Songs -> tracks = tracks + list.songs.filter { it.id !in list.heldSongs }.map { it.trackId }
        }
    }
}

/** The picker's header: back to Add music, or close, and All. */
@Composable
internal fun PickerHeader(music: PhoneMusic, book: PickerBook, back: Boolean, onLeave: () -> Unit) {
    val haptics = rememberHaptics()
    val ready = book.list != null && music.access == MusicAccess.Granted
    SheetHeader(
        stringResource(R.string.Upload_LibraryTile),
        start = {
            // As wide as the All key, so the title stays in the middle.
            Box(Modifier.width(64.dp)) {
                if (back) SheetKey(Glyph.back, stringResource(R.string.Rpm_Profile_Back), onLeave) else CloseKey(onLeave)
            }
        },
    ) {
        Box(
            Modifier.width(64.dp).height(40.dp).clickable(remember { MutableInteractionSource() }, indication = null, enabled = ready, role = Role.Button) {
                haptics.pick()
                book.pickAll()
            },
            contentAlignment = Alignment.CenterEnd,
        ) { BasicText(stringResource(R.string.Upload_PickAll), maxLines = 1, style = displayBold(15f).copy(color = Ink.white(if (ready) 0xD9 else 0x59))) }
    }
}

/**
 * The picker of the phone's music library: its albums, playlists and songs, each with a tick, and a footer that says
 * what is picked, with the Upload key. The iPhone's `PhonePicker`.
 *
 * @param onUpload Upload was pressed with these tracks and playlists. The caller closes the picker.
 */
@Composable
internal fun PhonePicker(desk: UploadDesk, book: PickerBook, onUpload: suspend (List<QueuedTrack>, List<QueuedPlaylist>) -> Unit) {
    val music = desk.music
    LaunchedEffect(book, music.listing) { book.build(desk) }
    val list = book.list.takeIf { music.access == MusicAccess.Granted }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = 16.dp).padding(top = 10.dp, bottom = 10.dp)) {
            Segments(
                listOf(stringResource(R.string.Upload_TabAlbums), stringResource(R.string.Upload_TabPlaylists), stringResource(R.string.Upload_TabSongs)),
                book.tab.ordinal,
            ) { book.tab = PickerBook.Tab.entries[it] }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val ask = rememberMusicAsk()
            val scope = (LocalContext.current.applicationContext as PhoneApplication).services.scope
            when {
                music.access != MusicAccess.Granted -> Message(R.string.Upload_LibraryAccess, R.string.Upload_AllowAccess, ask)
                list != null -> Rows(list, book)
                music.unreadable -> Message(R.string.Upload_LibraryUnreadable, R.string.Rpm_Library_Retry) { scope.launch { music.read() } }
                else -> RecordSpinner(96.dp)
            }
        }
        if (list != null) Footer(list, book, onUpload)
    }
}

@Composable
private fun Rows(list: PickerList, book: PickerBook) {
    val words = rememberWords()
    val tab = book.tab
    // Each tab opens at its top.
    key(tab) {
        LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), contentPadding = PaddingValues(top = 8.dp, bottom = 12.dp)) {
            when (tab) {
                PickerBook.Tab.Albums -> {
                    items(list.albums, key = { it.id }) { AlbumRow(it, book, words) }
                    if (list.albums.isEmpty()) line(R.string.Upload_LibraryNoSongs)
                }
                PickerBook.Tab.Playlists -> when {
                    book.playlistsRead == PickerBook.PlaylistsRead.Failed -> line(R.string.Upload_PlaylistsUnreadable)
                    list.playlists.isEmpty() -> line(R.string.Upload_NoPlaylists)
                    else -> items(list.playlists, key = { it.sourceId }) { playlist ->
                        val ticked = playlist.sourceId in book.lists
                        PickRow(
                            null, null, Glyph.playlists, playlist.name,
                            words.count(playlist.items.size, R.string.Rpm_Profile_TracksOne, R.string.Rpm_Queue_Count),
                            ticked, playlist.sourceId in list.heldPlaylists,
                        ) { book.lists = if (ticked) book.lists - playlist.sourceId else book.lists + playlist.sourceId }
                    }
                }
                PickerBook.Tab.Songs -> {
                    items(list.songs, key = { it.id }) { song ->
                        val ticked = song.trackId in book.tracks
                        PickRow(song.id, song.albumId, Glyph.song, song.title, song.facts.artist.orEmpty(), ticked, song.id in list.heldSongs) {
                            book.tracks = if (ticked) book.tracks - song.trackId else book.tracks + song.trackId
                        }
                    }
                    if (list.songs.isEmpty()) line(R.string.Upload_LibraryNoSongs)
                }
            }
        }
    }
}

@Composable
private fun AlbumRow(album: PickerAlbum, book: PickerBook, words: Words) {
    val ids = album.trackIds
    val ticked = ids.all { it in book.tracks }
    val line = when {
        album.alreadyHeld -> stringResource(R.string.Web_ImportAlreadyThere)
        album.artist.isEmpty() -> words.count(ids.size, R.string.Rpm_Profile_TracksOne, R.string.Rpm_Queue_Count)
        ids.size == 1 -> words.of(R.string.Upload_NameCountOne, album.artist)
        else -> words.of(R.string.Upload_NameCount, album.artist, number(ids.size))
    }
    PickRow(album.tracks.first().id, album.id, Glyph.record, album.title, line, ticked, album.alreadyHeld) {
        book.tracks = if (ticked) book.tracks - ids.toSet() else book.tracks + ids
    }
}

/** An album, song or playlist with its tick. One the collection holds is dimmed while it is not picked. */
@Composable
private fun PickRow(cover: Long?, album: Long?, glyph: String, title: String, line: String, ticked: Boolean, held: Boolean, onToggle: () -> Unit) {
    val haptics = rememberHaptics()
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Checkbox) {
                haptics.pick()
                onToggle()
            }
            .semantics { selected = ticked }
            .alpha(if (held && !ticked) 0.55f else 1f)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PhoneSleeve(rememberPhoneCover(cover, 48.dp, album), 48.dp, glyph)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            OneLine(title, display(15f).copy(color = Color.White))
            if (line.isNotEmpty()) OneLine(line, display(12f).copy(color = Ink.white(0x87)))
        }
        PickTick(ticked)
    }
}

private fun LazyListScope.line(text: Int) = item {
    Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.TopCenter) {
        BasicText(stringResource(text), Modifier.widthIn(max = 300.dp), style = display(14f).copy(color = Ink.white(0x88), textAlign = TextAlign.Center))
    }
}

@Composable
private fun Message(text: Int, key: Int, onKey: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        BasicText(stringResource(text), Modifier.widthIn(max = 300.dp), style = display(14f).copy(color = Ink.white(0x88), textAlign = TextAlign.Center))
        GlyphButton(null, stringResource(key), onClick = onKey)
    }
}

@Composable
private fun Footer(list: PickerList, book: PickerBook, onUpload: suspend (List<QueuedTrack>, List<QueuedPlaylist>) -> Unit) {
    val words = rememberWords()
    val scope = (LocalContext.current.applicationContext as PhoneApplication).services.scope
    var sending by remember { mutableStateOf(false) }
    val said by remember(list, book, words) { derivedStateOf { list.footer(book.tracks, book.lists, words) } }
    Column(Modifier.fillMaxWidth().background(Color(0xDB0E131C))) {
        Rule(0x1F)
        Row(
            Modifier.navigationBarsPadding().padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                OneLine(said.first, displayBold(15f).copy(color = Color.White))
                OneLine(said.second, display(12f).copy(color = Ink.white(0x87)))
            }
            GlyphButton(
                Glyph.cloudUpload,
                stringResource(R.string.Upload_Upload),
                weight = Weight.Primary,
                // Dimmed with no tick. The tracks are put together only when it is pressed: a large pick is thousands
                // of them, and the footer is drawn again on every tick.
                enabled = !sending && (book.tracks.isNotEmpty() || book.lists.isNotEmpty()),
                inset = 22.dp,
            ) {
                sending = true
                val tracks = book.tracks
                val lists = book.lists
                // In the app's scope: the sheet closes while the tracks are queued.
                scope.launch {
                    val (queued, playlists) = withContext(Dispatchers.Default) { list.queued(tracks, lists) to list.queuedPlaylists(lists) }
                    onUpload(queued, playlists)
                    sending = false
                }
            }
        }
    }
}

/**
 * "Choose what to upload" from a full store: the picker, with the tracks that wait ticked. The files that wait are kept,
 * because the picker does not list them.
 *
 * @param waiting the tracks that waited when it was opened, or null while it is closed.
 */
@Composable
internal fun ChooseSheet(waiting: List<QueuedTrack>?, desk: UploadDesk, backdrop: Backdrop, onClose: () -> Unit) {
    val book = remember(waiting) { PickerBook(waiting.orEmpty().filter { QueuedTrack.libraryId(it.id) != null }.mapTo(HashSet()) { it.id }) }
    val files = remember(waiting) { waiting.orEmpty().filter { QueuedTrack.libraryId(it.id) == null } }
    RisingSheet(waiting != null, backdrop, onClose, header = { PickerHeader(desk.music, book, back = false, onClose) }) {
        PhonePicker(desk, book) { tracks, playlists ->
            desk.noteSeen(desk.music.items.orEmpty())
            onClose()
            desk.choose(tracks + files, playlists)
        }
    }
}
