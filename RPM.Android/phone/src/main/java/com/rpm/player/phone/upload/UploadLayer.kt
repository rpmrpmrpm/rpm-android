package com.rpm.player.phone.upload

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rpm.player.core.Services
import com.rpm.player.core.upload.QueuedTrack
import com.rpm.player.core.upload.UploadAlbums
import com.rpm.player.phone.MainActivity
import com.rpm.player.phone.design.Backdrop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The albums of an upload from this phone that still wait for tracks, for the line under their covers. The shell sets it
 * on the own collection only. */
val LocalUploadAlbums = staticCompositionLocalOf { UploadAlbums.NONE }

/** What the own collection offers for uploads from this phone: the Add music key, and what the empty wall says. A shared
 * collection has none. */
class LibraryUpload(val centre: UploadCentre, val onAdd: () -> Unit)

/** Which of the upload's sheets is open. */
@Stable
class UploadSheets(upload: Boolean = false, adding: Boolean = false) {
    var upload by mutableStateOf(upload)
    var adding by mutableStateOf(adding)
    var askingStop by mutableStateOf(false)

    /** The tracks that waited when "Choose what to upload" opened the picker. */
    var choosing by mutableStateOf<List<QueuedTrack>?>(null)

    val anyOpen: Boolean get() = upload || adding || choosing != null

    companion object {
        /** Kept when Android makes the activity again, so the answer of the system's file picker finds its sheet. */
        val saver = listSaver<UploadSheets, Boolean>({ listOf(it.upload, it.adding) }, { UploadSheets(it[0], it[1]) })
    }
}

@Composable
fun rememberUploadSheets(): UploadSheets = rememberSaveable(saver = UploadSheets.saver) { UploadSheets() }

/** Whether the strip or the ring shows. Read through this, so the shell is not drawn again with each step of the
 * progress. */
@Composable
internal fun rememberUploadShows(centre: UploadCentre?): Boolean {
    val shows by remember(centre) { derivedStateOf { centre != null && centre.snapshot.total > 0 } }
    return shows
}

/** The pages under the new-music card, dimmed, and closed to touches until it is answered. The chrome is over it. */
@Composable
internal fun NewMusicDim(desk: UploadDesk) {
    AnimatedVisibility(desk.newMusic.isNotEmpty(), enter = fadeIn(tween(250)), exit = fadeOut(tween(250))) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)).clickable(remember { MutableInteractionSource() }, indication = null) {})
    }
}

/**
 * What stands over the pages just above the strip or the mini player, and takes no room from them: the ring while music
 * plays, and the new-music card above it.
 */
@Composable
internal fun AboveChrome(desk: UploadDesk, playing: Boolean, backdrop: Backdrop, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val centre = desk.centre ?: return
    val ring = rememberUploadShows(centre) && playing
    Box(modifier, contentAlignment = Alignment.BottomEnd) {
        if (ring) UploadRing(centre, backdrop, onOpen = onOpen)
        Column {
            NewMusicCardView(desk, backdrop)
            if (ring && desk.newMusic.isNotEmpty()) Spacer(Modifier.height(RING_EDGE + RING_GAP))
        }
    }
}

/**
 * The upload's sheets, over the app and over the welcome, and the asks of its notifications.
 *
 * @param solid the welcome is what the sheets rise over.
 * @param onStorage opens the supporter sheet.
 * @param onCollection shows the collection.
 */
@Composable
internal fun UploadLayer(services: Services, desk: UploadDesk, sheets: UploadSheets, backdrop: Backdrop, solid: Boolean, onStorage: () -> Unit, onCollection: () -> Unit) {
    NewMusicCheck(services, desk)
    TappedNotification(desk, sheets)
    val centre = desk.centre ?: return
    val quota by services.ownFace.quota.collectAsStateWithLifecycle()
    AskToNotifyOfUploads(centre)
    AddMusicSheet(sheets.adding, desk, quota, backdrop, onClose = { sheets.adding = false })
    UploadSheet(
        sheets.upload, centre, quota, backdrop, solid,
        askingStop = sheets.askingStop,
        onAskStop = { sheets.askingStop = it },
        onStorage = {
            sheets.upload = false
            onStorage()
        },
        // The picker lists the music library, so the key needs access to it.
        onChoose = if (desk.music.access != MusicAccess.Granted) null else {
            {
                services.scope.launch {
                    sheets.choosing = centre.engine.waitingTracks()
                    sheets.upload = false
                }
            }
        },
        onCollection = onCollection,
        onClose = {
            sheets.upload = false
            sheets.askingStop = false
        },
    )
    ChooseSheet(sheets.choosing, desk, backdrop, onClose = { sheets.choosing = null })
}

/** Runs the check for new music on the phone whenever what it reads changes. Its own composable, because it reads the
 * collection, which changes as tracks land. */
@Composable
private fun NewMusicCheck(services: Services, desk: UploadDesk) {
    val library by services.library.state.collectAsStateWithLifecycle()
    LaunchedEffect(desk.newMusicFacts(library)) { desk.checkNewMusic() }
}

/** How long a tap on a notification waits for what it asks for: at a cold start the stored upload, the library and the
 * collection are still being read. */
private const val TAP_WAITS_MS = 30_000L

/** Carries out what a tap on one of the upload's notifications asked for. */
@Composable
private fun TappedNotification(desk: UploadDesk, sheets: UploadSheets) {
    val asked = desk.asked
    LaunchedEffect(asked) {
        if (asked == null) return@LaunchedEffect
        withTimeoutOrNull(TAP_WAITS_MS) {
            when (asked) {
                MainActivity.SHOW_UPLOAD, MainActivity.ASK_STOP_UPLOAD -> {
                    snapshotFlow { (desk.centre?.snapshot?.total ?: 0) > 0 }.first { it }
                    sheets.upload = true
                    sheets.askingStop = asked == MainActivity.ASK_STOP_UPLOAD
                }
                // The card shows by itself once the check has run.
                MainActivity.UPLOAD_NEW_MUSIC -> {
                    snapshotFlow { desk.newMusic.isNotEmpty() }.first { it }
                    desk.uploadNewMusic()
                }
            }
        }
        desk.asked = null
    }
}
