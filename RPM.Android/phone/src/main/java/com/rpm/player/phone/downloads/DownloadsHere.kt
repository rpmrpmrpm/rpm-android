package com.rpm.player.phone.downloads

import android.Manifest
import android.content.res.Resources
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rpm.player.core.cloud.CloudTrack
import com.rpm.player.core.cloud.Shelf
import com.rpm.player.core.downloads.AlbumDownloads
import com.rpm.player.core.downloads.DownloadBook
import com.rpm.player.core.downloads.SongOffer
import com.rpm.player.core.downloads.TrackDownload
import com.rpm.player.core.library.CloudAlbum
import com.rpm.player.core.library.StarterTracks
import com.rpm.player.core.library.TrackList
import com.rpm.player.core.net.Reach
import com.rpm.player.core.playback.PlaybackFailure
import com.rpm.player.core.playback.TrackSources
import com.rpm.player.core.services
import com.rpm.player.core.R
import com.rpm.player.phone.PhoneApplication
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.MenuItem

/**
 * The downloads as the shell reads them: what the iPhone's `RootView` takes from `model.downloads` and
 * `model.reading`. One object, so the shell's own file gains one line for it.
 *
 * Each value is read from its state when it is asked for, so only the composable that asks recomposes when it changes:
 * a ring that fills redraws the record page's key, not the shell.
 */
@Stable
class DownloadsHere internal constructor(
    val engine: AlbumDownloads,
    private val reach: State<Reach>,
    private val onPhone: State<Set<String>>,
    private val held: State<Set<String>>,
    private val shown: State<Map<String, AlbumDownloads.Standing>>,
    private val rowsNow: State<List<AlbumDownloads.Row>>,
    private val bytesNow: State<Long>,
    private val askToNotify: State<() -> Unit>,
    private val coming: State<Map<String, TrackDownload>>,
    private val bundled: State<Set<String>>,
    /** Why a linked track does not play on this phone, by its catalogue row, or null ([TrackSources.refusalOf]). */
    private val refusal: (CloudTrack) -> PlaybackFailure?,
) {
    /** Where one song stands on the phone, for the mark at the end of its row ([RowDownloadMark]). It reads the states it
     * needs when it is asked, so only the mark that asks recomposes when they change. */
    private val track: (String) -> TrackDownload = { rpmId -> AlbumDownloads.trackOf(rpmId, coming.value, held.value) }

    /** Whether one song was downloaded on its own, for the same mark. Read when it is asked, as [track] is. */
    private val alone: (String) -> Boolean = { rpmId -> DownloadBook.songKey(rpmId) in shown.value }

    /** The settled reading ([PhoneApplication.line]): what the offline bar shows. */
    val online: Boolean get() = reach.value.isOnline

    /** What plays here, for the record tiles ([LocalPlayable]). */
    val playable: PlayableHere get() = PlayableHere(online, onPhone.value)

    /** Whether one song plays now: a song with a file on the phone, and online any other song, except a linked one
     * that does not play here (its provider needs a new sign-in, or its format does not decode on this phone). */
    val canPlay: (CloudTrack) -> Boolean = { track -> track.rpmId in held.value || (online && refusal(track) == null) }

    /** The albums, playlists and songs asked for, newest first: the downloads page. */
    val rows: List<AlbumDownloads.Row> get() = rowsNow.value

    /** Everything the downloads take on the phone, a track that an album and a playlist share counted once. */
    val total: Long get() = bytesNow.value

    /** How many albums, playlists and songs are downloaded and what they take: the profile tab's downloads row. */
    val downloaded: Downloaded get() = Downloaded.of(rowsNow.value.map { it.album.key }, bytesNow.value)

    /**
     * The download key for a record's page, or null on a shelf another account shares: a download is signed as one of
     * the account's own tracks, and another person's record is not one.
     */
    fun key(album: CloudAlbum, shelf: Shelf): DownloadKey? {
        // A starter record is in the app already, and the cloud has nothing to download for it.
        if (shelf != Shelf.Own || StarterTracks.isStarter(album)) return null
        return DownloadKey(
            standing = shown.value[album.key],
            onDownload = {
                askToNotify.value()
                engine.download(album)
            },
            onRemove = { engine.remove(setOf(album.key)) },
            track = track,
            alone = alone,
        )
    }

    /**
     * The download marks of songs shown outside a record's or a playlist's page ([LocalSongDownloads]): no album or
     * playlist stands behind those rows, so a song is marked only when it is on the phone. Null on a shelf another
     * account shares, as [key] is.
     */
    fun songs(shelf: Shelf): DownloadKey? =
        if (shelf != Shelf.Own) null else DownloadKey(standing = null, onDownload = {}, onRemove = {}, track = track, alone = alone)

    /**
     * The download item of a song's long-press menu (the iPhone's `SongDownloads`): Download song, Stop download or
     * Remove download, as [SongOffer] decides, or null for none. The song menu asks only for a song of the person's own
     * shelf that is not a starter track, so the song can be signed as this account's own.
     *
     * The song downloads by itself, through the same downloader, rate setting and network rules as a record, and its
     * row's mark shows it coming ([DownloadKey.alone]). Stopping or removing it asks nothing first, as the downloads
     * page's swipe asks nothing: the item names what it does, and a song is quickly downloaded again.
     */
    fun songItem(song: CloudTrack, resources: Resources): MenuItem? {
        val key = DownloadBook.songKey(song.rpmId)
        return when (SongOffer.of(shown.value[key], song.rpmId in bundled.value)) {
            null -> null
            SongOffer.Download -> MenuItem(resources.getString(R.string.Rpm_Track_Download), Glyph.download) {
                askToNotify.value()
                engine.download(song)
            }
            SongOffer.Stop -> MenuItem(resources.getString(R.string.Rpm_Download_Stop), Glyph.close) { engine.remove(setOf(key)) }
            SongOffer.Remove -> MenuItem(resources.getString(R.string.Rpm_Download_Remove), Glyph.remove) { engine.remove(setOf(key)) }
        }
    }

    /**
     * The download key for a playlist's page, as a record's page has one (the iPhone's `RootView.downloadKey(for:)`).
     *
     * Only for a list on the person's own shelf: a download is signed as one of this account's tracks. None for a list
     * with nothing to download (no songs, or only starter tracks), unless it is downloaded already and can still be
     * removed. The queue, the favourite songs and the songs played lately are not lists here, so they never get one.
     *
     * @param name the list's name as its page shows it, which the downloads page shows.
     */
    fun key(list: TrackList, shelf: Shelf, name: String): DownloadKey? {
        if (shelf != Shelf.Own) return null
        val key = DownloadBook.playlistKey(list.id)
        val standing = shown.value[key]
        if (standing == null && AlbumDownloads.entry(list, name).tracks.isEmpty()) return null
        return DownloadKey(
            standing = standing,
            onDownload = {
                askToNotify.value()
                engine.download(list, name)
            },
            onRemove = { engine.remove(setOf(key)) },
            isPlaylist = true,
            track = track,
            alone = alone,
        )
    }
}

/**
 * The downloads for the shell. It starts the downloader once the app is showing (`AppModel.show` on the iPhone begins
 * it behind the wall), asks for whatever is missing each time the app comes forward (`downloads.pump()` on the
 * iPhone's return to the foreground), and asks once a session for the permission to show the downloads notification,
 * the first time a download starts (Android 13 and later; the downloads run without it).
 */
@Composable
fun rememberDownloadsHere(): DownloadsHere {
    val context = LocalContext.current
    val app = context.applicationContext as PhoneApplication
    val engine = app.downloads
    val reach = app.line.collectAsStateWithLifecycle()
    val onPhone = engine.onPhone.collectAsStateWithLifecycle()
    val held = engine.held.collectAsStateWithLifecycle()
    val shown = engine.shown.collectAsStateWithLifecycle()
    val rows = engine.rows.collectAsStateWithLifecycle()
    val bytes = engine.bytes.collectAsStateWithLifecycle()
    val coming = engine.coming.collectAsStateWithLifecycle()
    val bundled = engine.bundled.collectAsStateWithLifecycle()

    LaunchedEffect(engine) { engine.begin() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { engine.pump() }

    val asker = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val asked = remember { booleanArrayOf(false) }
    val askToNotify = rememberUpdatedState {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !asked[0] &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            asked[0] = true
            asker.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val sources = app.services.trackSources
    return remember(engine) { DownloadsHere(engine, reach, onPhone, held, shown, rows, bytes, askToNotify, coming, bundled, sources::refusalOf) }
}
