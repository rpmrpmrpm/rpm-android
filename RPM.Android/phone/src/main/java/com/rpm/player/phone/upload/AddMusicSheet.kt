package com.rpm.player.phone.upload

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import com.rpm.player.core.R
import com.rpm.player.core.cloud.CloudQuota
import com.rpm.player.phone.design.Backdrop
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.display
import com.rpm.player.phone.design.displayBold
import com.rpm.player.phone.design.icon
import com.rpm.player.phone.settings.storageSaid
import com.rpm.player.phone.ui.RecordSpinner

/** The download page of the rpm website. */
private const val DOWNLOAD_PAGE = "https://rpmrpmrpm.com/download"

/**
 * Add music, from the collection's + key and its empty wall: the music library of the phone, which opens the picker, and
 * other audio files, which open the system's file picker and are uploaded at once. Below them, a line about rpm on a
 * computer, and the rpm cloud storage. The iPhone's `AddMusicSheet`.
 *
 * The picker is a page of this sheet, so its back key returns here.
 */
@Composable
internal fun AddMusicSheet(open: Boolean, desk: UploadDesk, quota: CloudQuota?, backdrop: Backdrop, onClose: () -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    // Each opening starts on the menu.
    LaunchedEffect(open) { if (!open) picking = false }
    val book = remember(open, picking) { PickerBook(null) }
    // Outside the sheet, because the answer of the system's picker can arrive after the activity was made again.
    val files = rememberFilePicking(fresh = true) {
        val tracks = desk.music.files?.tracks.orEmpty()
        desk.music.forgetFiles()
        onClose()
        desk.upload(tracks)
    }
    val ask = rememberMusicAsk { picking = true }
    LaunchedEffect(open) { if (open) files.problem = null }
    RisingSheet(
        open,
        backdrop,
        onClose,
        part = if (picking) 1f else MENU_PART,
        onBack = { if (picking) picking = false else onClose() },
        header = {
            if (picking) {
                PickerHeader(desk.music, book, back = true) { picking = false }
            } else {
                SheetHeader(stringResource(R.string.Upload_AddMusic)) { CloseKey(onClose) }
            }
        },
        over = { FileQuestion(files, backdrop) },
    ) {
        AnimatedContent(
            picking,
            transitionSpec = {
                if (targetState) slideInHorizontally(tween(250)) { it } togetherWith slideOutHorizontally(tween(250)) { -it }
                else slideInHorizontally(tween(250)) { -it } togetherWith slideOutHorizontally(tween(250)) { it }
            },
            label = "add music",
        ) { onPicker ->
            if (onPicker) {
                PhonePicker(desk, book) { tracks, playlists ->
                    // Noted before anything waits, so a check meanwhile does not offer these songs.
                    desk.noteSeen(desk.music.items.orEmpty())
                    onClose()
                    desk.upload(tracks, playlists)
                }
            } else {
                Menu(desk.music, files, quota) { if (desk.music.access == MusicAccess.Granted) picking = true else ask() }
            }
        }
    }
}

/** How much of the screen the menu takes. */
private const val MENU_PART = 0.62f

@Composable
private fun Menu(music: PhoneMusic, files: FilePicking, quota: CloudQuota?, onLibrary: () -> Unit) {
    val words = rememberWords()
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp).padding(top = 14.dp, bottom = 24.dp)) {
        Column(Modifier.fillMaxWidth().clip(shape).background(Ink.white(0x14)).border(1.dp, Ink.white(0x21), shape)) {
            Tile(Glyph.library, stringResource(R.string.Upload_LibraryTile), libraryLine(music, words), busy = false, onLibrary)
            Rule(0x1A)
            Tile(Glyph.folder, stringResource(R.string.Upload_FilesTile), stringResource(files.problem ?: R.string.Upload_FilesTileLine), files.reading, files::pick)
        }
        Row(Modifier.padding(horizontal = 4.dp).padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BasicText(Glyph.desktop, Modifier.width(20.dp).padding(top = 2.dp), style = icon(15f).copy(color = Ink.white(0x87), textAlign = TextAlign.Center))
            val link = stringResource(R.string.Upload_GetForComputer)
            val line = stringResource(R.string.Upload_ComputerLine)
            val bold = displayBold(13f).copy(color = Ink.cyan).toSpanStyle()
            BasicText(
                buildAnnotatedString {
                    append("$line ")
                    withLink(LinkAnnotation.Url(DOWNLOAD_PAGE, TextLinkStyles(bold))) { append(link) }
                },
                Modifier.weight(1f),
                style = display(13f).copy(color = Ink.white(0xB3)),
            )
        }
        if (quota != null) {
            Column(Modifier.padding(horizontal = 4.dp).padding(top = 22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Kicker(stringResource(R.string.CloudChip_Title))
                if (!quota.unlimited && quota.quotaBytes > 0) {
                    val full = quota.usedBytes.toDouble() / quota.quotaBytes
                    UploadBar(full, if (full > 0.9) Ink.red else Ink.cyan, glows = false)
                }
                BasicText(storageSaid(quota), style = display(13f).copy(color = Ink.white(0xB3)))
            }
        }
    }
}

/** What the library holds, or what keeps it from being read. */
@Composable
internal fun libraryLine(music: PhoneMusic, words: Words): String =
    if (music.access == MusicAccess.Granted && music.count == null && music.unreadable) stringResource(R.string.Upload_LibraryUnreadable)
    else SetupText.libraryLines(music.count, music.access, words).firstOrNull() ?: stringResource(R.string.Upload_LibraryTileLine)

@Composable
private fun Tile(glyph: String, title: String, line: String, busy: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(remember { MutableInteractionSource() }, indication = null, enabled = !busy, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(36.dp), contentAlignment = Alignment.Center) { BasicText(glyph, style = icon(22f).copy(color = Ink.cyan)) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(title, style = displayBold(16f).copy(color = Color.White))
            BasicText(line, style = display(12.5f).copy(color = Ink.white(0x8C)))
        }
        if (busy) RecordSpinner(22.dp) else BasicText(Glyph.into, style = icon(13f).copy(color = Ink.white(0x87)))
    }
}
