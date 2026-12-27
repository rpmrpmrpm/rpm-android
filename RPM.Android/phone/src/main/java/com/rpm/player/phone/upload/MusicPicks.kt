package com.rpm.player.phone.upload

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import com.rpm.player.core.R
import com.rpm.player.phone.PhoneApplication
import com.rpm.player.phone.design.ActionSheet
import com.rpm.player.phone.design.Backdrop
import com.rpm.player.phone.design.DialogKey
import com.rpm.player.phone.design.KeyRole
import com.rpm.player.phone.stage.findActivity
import kotlinx.coroutines.launch

/**
 * Asks for the access to the phone's music. Once Android no longer shows its question, the app's page in the phone's
 * settings opens instead; the app reads the access again when it comes back to the screen.
 *
 * @param onGranted runs when the person allowed it here.
 */
@Composable
internal fun rememberMusicAsk(onGranted: () -> Unit = {}): () -> Unit {
    val context = LocalContext.current
    val app = context.applicationContext as PhoneApplication
    val music = app.uploads.music
    val granted by rememberUpdatedState(onGranted)
    val asker = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        val mayAskAgain = context.findActivity()?.shouldShowRequestPermissionRationale(MusicLibrary.PERMISSION) == true
        app.services.scope.launch {
            music.answered(mayAskAgain)
            if (music.access == MusicAccess.Granted) granted()
        }
    }
    return {
        if (music.access == MusicAccess.Refused) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        } else {
            asker.launch(MusicLibrary.PERMISSION)
        }
    }
}

/** The types the system's file picker offers. Some providers give FLAC and Ogg files, and files they do not know, a type
 * of their own, so those are offered too and the files are sorted out by their names after the pick. */
private val AUDIO_TYPES = arrayOf("audio/*", "application/ogg", "application/x-flac", "application/octet-stream")

/** Picking files or a folder with the system's picker. */
internal class FilePicking {
    /** Opens [FileQuestion]. */
    fun pick() {
        asking = true
    }

    /** The picked files are being read. */
    var reading by mutableStateOf(false)
        internal set

    /** Why the last pick gave nothing: a string of the app. */
    var problem by mutableStateOf<Int?>(null)
        internal set
    internal var asking by mutableStateOf(false)
    internal var openFiles: () -> Unit = {}
    internal var openFolder: () -> Unit = {}
}

/**
 * The system's picker for other music on the phone. Android picks files and folders in two different screens, so
 * [FileQuestion] asks which first.
 *
 * @param fresh the pick stands alone: files picked before are forgotten. Otherwise it is added to them.
 * @param onRead runs with the files read, when some of them can be uploaded.
 */
@Composable
internal fun rememberFilePicking(fresh: Boolean, onRead: suspend () -> Unit = {}): FilePicking {
    val app = LocalContext.current.applicationContext as PhoneApplication
    val music = app.uploads.music
    val read by rememberUpdatedState(onRead)
    val picking = remember { FilePicking() }
    // In the app's scope: a pick is read to the end when the sheet it came from is put down meanwhile.
    fun take(work: suspend () -> Unit) {
        picking.reading = true
        app.services.scope.launch {
            try {
                if (fresh) music.forgetFiles()
                work()
            } finally {
                picking.reading = false
            }
            picking.problem = when {
                music.filesUnreadable -> R.string.Upload_FilesUnreadable
                music.files?.tracks.isNullOrEmpty() -> R.string.Upload_FilesNone
                else -> null
            }
            if (picking.problem == null) read()
        }
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) take { music.pickFiles(uris) }
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) take { music.pickFolder(tree) }
    }
    picking.openFiles = { open(picking) { files.launch(AUDIO_TYPES) } }
    picking.openFolder = { open(picking) { folder.launch(null) } }
    return picking
}

/** A phone can be without the system's file picker. */
private fun open(picking: FilePicking, launch: () -> Unit) = try {
    launch()
} catch (_: ActivityNotFoundException) {
    picking.problem = R.string.Upload_FilesUnreadable
}

/** The question whether to pick files or a folder, over the whole screen. */
@Composable
internal fun FileQuestion(picking: FilePicking, backdrop: Backdrop) {
    if (!picking.asking) return
    ActionSheet(
        backdrop,
        stringResource(R.string.Upload_FilesTile),
        null,
        listOf(
            DialogKey(stringResource(R.string.Web_ImportAddFiles)) {
                picking.asking = false
                picking.openFiles()
            },
            DialogKey(stringResource(R.string.Web_ImportAddFolder)) {
                picking.asking = false
                picking.openFolder()
            },
        ),
        cancel = DialogKey(stringResource(R.string.Common_Cancel), KeyRole.Cancel) { picking.asking = false },
    )
}

/** Asks once, the first time an upload runs while the app is on the screen, for the permission to show its notification
 * (Android 13 and later). The upload runs without it too. */
@Composable
internal fun AskToNotifyOfUploads(centre: UploadCentre) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val asker = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    var asked by rememberSaveable { mutableStateOf(false) }
    val runs by remember(centre) { derivedStateOf { centre.snapshot.wantsBackground } }
    LaunchedEffect(runs) {
        if (!runs || asked) return@LaunchedEffect
        asked = true
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            asker.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
