package com.rpm.player.phone.coach

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rpm.player.core.R
import com.rpm.player.core.cloud.CloudQuota
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.Weight
import com.rpm.player.phone.design.display
import com.rpm.player.phone.design.displayBold
import com.rpm.player.phone.design.icon
import com.rpm.player.phone.design.rememberHaptics
import com.rpm.player.phone.design.system
import com.rpm.player.phone.ui.RecordSpinner
import com.rpm.player.phone.upload.FilePicking
import com.rpm.player.phone.upload.GlyphButton
import com.rpm.player.phone.upload.MusicAccess
import com.rpm.player.phone.upload.OneLine
import com.rpm.player.phone.upload.PhoneMusic
import com.rpm.player.phone.upload.PickTick
import com.rpm.player.phone.upload.SetupText
import com.rpm.player.phone.upload.UploadCentre
import com.rpm.player.phone.upload.WelcomeWait
import com.rpm.player.phone.upload.drawRing
import com.rpm.player.phone.upload.libraryLine
import com.rpm.player.phone.upload.rememberMusicAsk
import com.rpm.player.phone.upload.rememberWords

/**
 * The music step's choices: the music library of the phone, picked unless the person taps it away, and other audio files
 * from the system's file picker. Under them the storage after the upload, and that the upload goes on in the background.
 * The iPhone's `WelcomeMusic`.
 *
 * @param leavesLibraryOut the person tapped the library away.
 */
@Composable
internal fun WelcomeMusic(music: PhoneMusic, files: FilePicking, quota: CloudQuota?, leavesLibraryOut: Boolean, onLeaveLibraryOut: (Boolean) -> Unit) {
    val words = rememberWords()
    val ask = rememberMusicAsk()
    val granted = music.access == MusicAccess.Granted
    val includes = granted && !leavesLibraryOut
    val picked = includes && (music.count?.songs ?: 0) > 0
    val hasFiles = music.files?.tracks.orEmpty().isNotEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        WelcomeTile(
            Glyph.library,
            stringResource(R.string.Upload_LibraryTile),
            if (granted) libraryLine(music, words) else stringResource(R.string.Upload_LibraryTileLine),
            picked,
            onTap = { if (granted) onLeaveLibraryOut(!leavesLibraryOut) else ask() },
            mark = {
                when {
                    !granted -> Unit
                    music.count == null && !music.unreadable -> RecordSpinner(22.dp)
                    else -> PickTick(picked)
                }
            },
        ) {
            if (!granted) {
                Column(Modifier.padding(start = 60.dp, top = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    BasicText(stringResource(R.string.Upload_LibraryAccess), style = display(12.5f).copy(color = Ink.white(0x8C)))
                    GlyphButton(null, stringResource(R.string.Upload_AllowAccess), weight = Weight.Primary, inset = 22.dp, onClick = ask)
                }
            }
        }
        WelcomeTile(
            Glyph.folder,
            stringResource(R.string.Upload_FilesTile),
            files.problem?.let { stringResource(it) } ?: SetupText.filesLine(music.files, words) ?: stringResource(R.string.Upload_FilesTileLine),
            hasFiles,
            onTap = files::pick,
            mark = {
                when {
                    files.reading -> RecordSpinner(22.dp)
                    hasFiles -> PickTick(true)
                    else -> BasicText(Glyph.into, style = icon(13f).copy(color = Ink.white(0x87)))
                }
            },
        )
        Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val adding = (if (includes) music.count?.bytes ?: 0 else 0) + (music.files?.bytes ?: 0)
            SetupText.usedAfter(quota, adding, words)?.let { Note(Glyph.cloud, it) }
            Note(Glyph.clock, stringResource(R.string.Upload_ContinuesLine))
        }
    }
}

@Composable
private fun Note(glyph: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BasicText(glyph, Modifier.width(18.dp).padding(top = 2.dp), style = icon(13f).copy(color = Ink.white(0x87)))
        BasicText(text, style = display(13f).copy(color = Ink.white(0xB3)))
    }
}

/** A tile of the music step, with a cyan edge while it is picked, and room under its head for a line and a key. Only the
 * head is the tile's button, so the key under it can be pressed on its own. */
@Composable
private fun WelcomeTile(glyph: String, title: String, line: String, picked: Boolean, onTap: () -> Unit, mark: @Composable () -> Unit, under: @Composable () -> Unit = {}) {
    val shape = RoundedCornerShape(12.dp)
    val haptics = rememberHaptics()
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Ink.white(0x13))
            .border(2.dp, if (picked) WELCOME_ACCENT else Ink.white(0x2B), shape)
            .padding(start = 6.dp, top = 16.dp, end = 16.dp, bottom = 16.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                    haptics.pick()
                    onTap()
                }
                .semantics { selected = picked },
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) { BasicText(glyph, style = icon(30f).copy(color = WELCOME_ACCENT)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                BasicText(title, style = system(16f, FontWeight.SemiBold).copy(color = Color.White))
                BasicText(line, style = display(12.5f).copy(color = Ink.white(0x8C)))
            }
            mark()
        }
        under()
    }
}

/** The last step while the person's first song is still being uploaded: the empty sleeve with a ring for the track in
 * progress, and its name. The iPhone's `WelcomeWaiting`. */
@Composable
internal fun WelcomeWaiting(centre: UploadCentre) {
    val snapshot = centre.snapshot
    val through by animateFloatAsState((WelcomeWait.fraction(snapshot) ?: 0.0).toFloat(), tween(300), label = "first song")
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(200.dp).clip(shape).background(Color.Black.copy(alpha = 0x22 / 255f)).border(1.dp, Ink.cardBorder, shape), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(120.dp)) {
                drawRing(Ink.white(0x1F), 1f, 4.dp)
                drawRing(Ink.cyan, through, 4.dp)
            }
            BasicText(Glyph.record, style = icon(44f).copy(color = Ink.white(0x3A)))
        }
        BasicText(stringResource(R.string.Upload_SpinWaitingCover), style = displayBold(20f).copy(color = Color.White, textAlign = TextAlign.Center))
        WelcomeWait.trackLine(snapshot)?.let { OneLine(it, display(15f).copy(color = Ink.white(0xB3), textAlign = TextAlign.Center)) }
    }
}
