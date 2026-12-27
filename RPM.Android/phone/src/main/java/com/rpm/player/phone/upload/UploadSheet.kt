package com.rpm.player.phone.upload

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rpm.player.core.R
import com.rpm.player.core.cloud.CloudQuota
import com.rpm.player.core.upload.QueuedTrack
import com.rpm.player.core.upload.UploadSnapshot
import com.rpm.player.phone.design.ActionSheet
import com.rpm.player.phone.design.Backdrop
import com.rpm.player.phone.design.DialogKey
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.KeyRole
import com.rpm.player.phone.design.Weight
import com.rpm.player.phone.design.display
import com.rpm.player.phone.design.displayBold
import com.rpm.player.phone.design.icon
import com.rpm.player.phone.settings.bytes
import com.rpm.player.phone.ui.RecordSpinner

/**
 * The upload from this phone, in full: how far it is and the time left, Pause and Stop, the mobile data switch, and the
 * tracks (now, could not be uploaded, waiting, done). A full store shows what to do about it, and a finished upload shows
 * its counts and its problems by reason. It opens from the strip and the ring, from the welcome's strip and from the
 * notification. The iPhone's `UploadSheet`.
 *
 * @param quota the account's storage, for a full store while the upload has no quota of its own.
 * @param askingStop whether the question before the upload is stopped shows.
 * @param onStorage opens the supporter sheet. The sheet closes first.
 * @param onChoose opens the picker, to choose what to upload when the store is full. Null leaves the key out.
 * @param onCollection shows the collection. The sheet closes first.
 */
@Composable
internal fun UploadSheet(
    open: Boolean,
    centre: UploadCentre,
    quota: CloudQuota?,
    backdrop: Backdrop,
    solid: Boolean,
    askingStop: Boolean,
    onAskStop: (Boolean) -> Unit,
    onStorage: () -> Unit,
    onChoose: (() -> Unit)?,
    onCollection: () -> Unit,
    onClose: () -> Unit,
) {
    RisingSheet(
        open,
        backdrop,
        onClose,
        solid = solid,
        header = { SheetHeader(stringResource(R.string.CloudChip_Title)) { CloseKey(onClose) } },
        over = {
            if (askingStop) {
                ActionSheet(
                    backdrop,
                    stringResource(R.string.Upload_StopAsk),
                    stringResource(R.string.Upload_StopAskLine),
                    listOf(
                        DialogKey(stringResource(R.string.Upload_Stop), KeyRole.Destructive) {
                            onAskStop(false)
                            centre.stop()
                        },
                    ),
                    cancel = DialogKey(stringResource(R.string.Common_Cancel), KeyRole.Cancel) { onAskStop(false) },
                )
            }
        },
    ) {
        // The last snapshot that had tracks. A pick can end while the sheet is open: the strip ends a pick that finished
        // without problems after a few seconds. The sheet then goes on showing the finished pick until it is closed.
        var held by remember { mutableStateOf<UploadSnapshot?>(null) }
        val now = centre.snapshot
        LaunchedEffect(now) {
            if (now.total > 0) held = now
            // A pick that ended before it finished (Stop with nothing uploaded) has nothing to show.
            else if (held?.phase != UploadSnapshot.Phase.Finished) onClose()
        }
        val s = if (now.total > 0) now else held ?: now
        val foot = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Column(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 24.dp + foot)) {
                when (s.phase) {
                    UploadSnapshot.Phase.StorageFull -> item { StorageFull(s, quota, onStorage, onChoose) { onAskStop(true) } }
                    UploadSnapshot.Phase.Finished -> item { Finished(s, centre) }
                    else -> running(s, centre) { onAskStop(true) }
                }
            }
            if (s.phase == UploadSnapshot.Phase.Finished) {
                Column(Modifier.navigationBarsPadding().padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlyphButton(null, stringResource(R.string.CloudChip_StageDone), weight = Weight.Primary, stretches = true) {
                        centre.endPick()
                        onClose()
                    }
                    GlyphButton(null, stringResource(R.string.Upload_ShowInCollection), stretches = true) {
                        onClose()
                        onCollection()
                    }
                }
            }
        }
    }
}

// ── while it runs ──

private fun LazyListScope.running(s: UploadSnapshot, centre: UploadCentre, onStop: () -> Unit) {
    item(key = "progress") {
        val words = rememberWords()
        val quiet = display(13f).copy(color = Ink.white(0xB3))
        Column {
            BasicText(StripFace.count(s, words), style = displayBold(22f).copy(color = Color.White))
            BasicText(SheetText.sizes(s, centre.secondsLeft, words), Modifier.padding(top = 4.dp), style = quiet)
            SheetText.status(s, words)?.let { status ->
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RecordSpinner(18.dp)
                    BasicText(status, style = display(13f).copy(color = Color.White))
                }
            }
            UploadBar(centre.face(words)?.fraction ?: 0.0, Ink.cyan, glows = true, Modifier.padding(top = 12.dp))
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (s.phase == UploadSnapshot.Phase.PausedByPerson) {
                    GlyphButton(Glyph.play, stringResource(R.string.CloudChip_Resume)) { centre.resume() }
                } else {
                    GlyphButton(Glyph.pause, stringResource(R.string.CloudChip_Pause)) { centre.pause() }
                }
                GlyphButton(Glyph.stop, stringResource(R.string.Upload_Stop), onClick = onStop)
            }
            SwitchRow(
                s.overMobileData,
                centre::changeOverMobileData,
                Modifier.padding(top = 14.dp).clip(RoundedCornerShape(12.dp)).background(Ink.white(0x0F)).padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BasicText(stringResource(R.string.Upload_MobileData), style = displayBold(15f).copy(color = Color.White))
                    if (!s.overMobileData) BasicText(stringResource(R.string.Upload_MobileDataOff), style = display(12f).copy(color = Ink.white(0x87)))
                }
            }
        }
    }
    s.current?.let { current ->
        item(key = "now") {
            Kicker(stringResource(R.string.Upload_Now), Modifier.padding(top = 18.dp))
            TrackRow(
                current.trackId, current.title, current.artist,
                note = stringResource(if (current.sending) R.string.CloudChip_StageUploading else R.string.Web_ImportStagePreparing),
                noteInk = Ink.white(0xB8),
                fraction = current.fraction,
            )
        }
    }
    if (s.failed.isNotEmpty()) {
        heading("failed", R.string.Upload_CouldNot, s.failed.size)
        itemsIndexed(s.failed, key = { at, _ -> "failed $at" }) { at, failure ->
            if (at > 0) Rule()
            TrackRow(failure.trackId, failure.title, null, stringResource(failure.reason.said), Ink.red)
        }
    }
    val waiting = centre.waiting.without(s.current?.trackId)
    if (waiting.count > 0) {
        heading("waiting", R.string.Upload_WaitingHeading, waiting.count)
        itemsIndexed(waiting.rows, key = { _, row -> "waiting ${row.trackId}" }) { at, row ->
            if (at > 0) Rule()
            TrackRow(row.trackId, row.title, row.artist, bytes(row.bytes), Ink.white(0x87))
        }
    }
    val done = centre.done
    if (done.isNotEmpty()) {
        heading("done", R.string.Upload_DoneCount, done.size)
        itemsIndexed(done, key = { _, row -> "done ${row.trackId}" }) { at, row ->
            if (at > 0) Rule()
            TrackRow(row.trackId, row.title, row.artist, stringResource(if (row.known) R.string.Web_ImportAlreadyThere else R.string.Upload_Uploaded), Ink.white(0x87))
        }
    }
}

private fun LazyListScope.heading(key: String, text: Int, count: Int) =
    item(key = "$key heading") { Kicker(stringResource(text, number(count)), Modifier.padding(top = 14.dp)) }

/** One track: its cover, title and artist, what happened to it, and, for the track in progress, its own bar. */
@Composable
private fun TrackRow(trackId: String, title: String?, artist: String?, note: String, noteInk: Color, fraction: Double? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PhoneSleeve(rememberPhoneCover(QueuedTrack.libraryId(trackId), 40.dp), 40.dp, radius = 6.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            OneLine(title.orEmpty(), display(14f).copy(color = Color.White))
            if (!artist.isNullOrEmpty()) OneLine(artist, display(11.5f).copy(color = Ink.white(0x87)))
            if (fraction != null) UploadBar(fraction, Ink.cyan, glows = true, Modifier.padding(top = 6.dp), height = 3.dp)
        }
        BasicText(note, Modifier.widthIn(max = 120.dp), style = display(12f).copy(color = noteInk, textAlign = TextAlign.End))
    }
}

@Composable
internal fun OneLine(text: String, style: TextStyle) = BasicText(text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style)

// ── a full store ──

@Composable
private fun StorageFull(s: UploadSnapshot, account: CloudQuota?, onStorage: () -> Unit, onChoose: (() -> Unit)?, onStop: () -> Unit) {
    val words = rememberWords()
    val waiting = (s.total - s.uploaded - s.known - s.failed.size).coerceAtLeast(0)
    val shape = RoundedCornerShape(18.dp)
    val quiet = display(13f).copy(color = Ink.white(0xB3))
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clip(shape).background(Ink.red.copy(alpha = 0.12f)).border(1.dp, Ink.red.copy(alpha = 0.45f), shape).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BasicText(Glyph.warning, Modifier.padding(top = 1.dp), style = icon(18f).copy(color = Ink.red))
            BasicText(stringResource(R.string.Cloud_StorageFull), Modifier.weight(1f), style = display(15f).copy(color = Color.White))
        }
        BasicText(StripFace.count(s, words), Modifier.padding(top = 18.dp), style = displayBold(22f).copy(color = Color.White))
        BasicText(words.count(waiting, R.string.Upload_WaitingCountOne, R.string.Upload_WaitingCount), Modifier.padding(top = 4.dp), style = quiet)
        Kicker(stringResource(R.string.CloudChip_Title), Modifier.padding(top = 16.dp))
        UploadBar(1.0, Ink.red, glows = false, Modifier.padding(top = 8.dp))
        SheetText.storeQuota(s, account)?.let { quota ->
            BasicText(stringResource(R.string.Cloud_UsageFull, bytes(quota.usedBytes), bytes(quota.quotaBytes)), Modifier.padding(top = 8.dp), style = quiet)
        }
        Column(Modifier.padding(top = 20.dp).fillMaxWidth().clip(shape).background(Ink.white(0x14)).border(1.dp, Ink.chromeEdge, shape).padding(16.dp)) {
            BasicText(stringResource(R.string.Supporter_PerkStorageRange), style = displayBold(16f).copy(color = Color.White))
            BasicText(stringResource(R.string.Upload_SupporterStorage), Modifier.padding(top = 4.dp), style = quiet)
            GlyphButton(Glyph.heart, stringResource(R.string.Upload_GetMoreStorage), Modifier.padding(top = 14.dp), Weight.Primary, stretches = true, onClick = onStorage)
        }
        if (onChoose != null) GlyphButton(null, stringResource(R.string.Upload_ChooseWhat), Modifier.padding(top = 12.dp), stretches = true, onClick = onChoose)
        GlyphButton(Glyph.stop, stringResource(R.string.Upload_Stop), Modifier.padding(top = 10.dp), stretches = true, onClick = onStop)
    }
}

// ── when it is through ──

@Composable
private fun Finished(s: UploadSnapshot, centre: UploadCentre) {
    val words = rememberWords()
    Column(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).border(2.5.dp, Ink.cyan, CircleShape), contentAlignment = Alignment.Center) {
                BasicText(Glyph.check, style = icon(20f).copy(color = Ink.cyan))
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                BasicText(StripFace.count(s, words), style = displayBold(22f).copy(color = Color.White))
                if (s.known > 0) BasicText(words.count(s.known, R.string.Upload_KnownCountOne, R.string.Upload_KnownCount), style = display(13f).copy(color = Ink.white(0xB3)))
            }
        }
        if (s.failed.isNotEmpty()) {
            Kicker(stringResource(R.string.Upload_CouldNot, number(s.failed.size)), Modifier.padding(top = 22.dp))
            for (group in SheetText.groups(s.failed, words)) FailedGroup(group) { centre.tryAgain() }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun FailedGroup(group: SheetText.FailGroup, onAgain: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(group.title, Modifier.weight(1f), style = displayBold(15f).copy(color = Color.White))
            if (group.tryAgain) GlyphButton(Glyph.again, stringResource(R.string.Rpm_Library_Retry), onClick = onAgain)
        }
        group.line?.let { BasicText(it, Modifier.padding(top = 4.dp), style = display(12.5f).copy(color = Ink.white(0x8C))) }
        for (title in group.titles) Box(Modifier.padding(top = 8.dp)) { OneLine(title, display(14f).copy(color = Color.White)) }
        group.more?.let { BasicText(it, Modifier.padding(top = 4.dp), style = display(13f).copy(color = Ink.white(0x87))) }
    }
}
