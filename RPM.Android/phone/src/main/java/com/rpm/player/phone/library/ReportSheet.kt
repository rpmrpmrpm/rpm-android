package com.rpm.player.phone.library

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rpm.player.core.R
import com.rpm.player.core.cloud.ReportReasons
import com.rpm.player.phone.design.Backdrop
import com.rpm.player.phone.design.GlassButton
import com.rpm.player.phone.design.GlassCard
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.Weight
import com.rpm.player.phone.design.display
import com.rpm.player.phone.design.displayBold
import com.rpm.player.phone.ui.RecordSpinner
import kotlinx.coroutines.launch

/** The longest note the server takes, in characters. */
private const val LONGEST_NOTE = 2_000

/** The words for each reason the sheet offers, in the order it offers them ([ReportReasons.all]). */
@StringRes
internal fun reasonWords(reason: String): Int = when (reason) {
    ReportReasons.SPAM -> R.string.Report_ReasonSpam
    ReportReasons.HARASSMENT -> R.string.Report_ReasonHarassment
    ReportReasons.HATE -> R.string.Report_ReasonHate
    ReportReasons.SEXUAL -> R.string.Report_ReasonSexual
    ReportReasons.VIOLENCE -> R.string.Report_ReasonViolence
    ReportReasons.IMPERSONATION -> R.string.Report_ReasonImpersonation
    ReportReasons.SELF_HARM -> R.string.Report_ReasonSelfHarm
    else -> R.string.Report_ReasonOther
}

/**
 * A card over the page that asks why something is reported, and sends the report: the reasons to choose one from, an
 * optional note, and Send, which waits for a reason. After a report is sent the card says so and offers one key to
 * close it; with [onSent], the card closes at once instead and the page says so its own way (the Feed tab's bar).
 *
 * It is drawn over the page like [WriteReviewSheet], and not as a system dialog, so it has the app's own look. A tap on
 * the dim around it, or Back, closes it, except while the report is on its way. On a short screen the card scrolls.
 *
 * @param title the question at the top: "Why are you reporting this?", or the person's name for a person.
 * @param onSend sends the report with the reason chosen ([ReportReasons]) and the reader's note. Null when it was sent,
 *   or why it failed.
 */
@Composable
fun ReportSheet(
    title: String,
    backdrop: Backdrop,
    bottomRoom: Dp,
    onSend: suspend (reason: String, note: String) -> Said?,
    onClose: () -> Unit,
    onSent: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var reason by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<Said?>(null) }
    var opened by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { opened = true }
    val shown by animateFloatAsState(if (opened) 1f else 0f, tween(180), label = "report sheet")
    BackHandler { if (!busy) onClose() }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .alpha(shown)
            .background(Color.Black.copy(alpha = 0xB3 / 255f))
            .clickable(remember { MutableInteractionSource() }, indication = null) { if (!busy) onClose() }
            .statusBarsPadding()
            .padding(bottom = bottomRoom)
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        GlassCard(
            backdrop,
            Modifier
                .width(minOf(340.dp, maxWidth - 32.dp))
                .heightIn(max = maxHeight - 32.dp)
                .clickable(remember { MutableInteractionSource() }, indication = null) {},
            radius = 18.dp,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BasicText(title, style = displayBold(19f).copy(color = Color.White))
                if (sent) {
                    BasicText(stringResource(R.string.Album_ReportSent), style = display(14f).copy(color = Ink.white(0xCC)))
                    GlassButton(onClick = onClose, weight = Weight.Primary, height = 42.dp, radius = 10.dp, size = 14f) { style ->
                        BasicText(stringResource(R.string.Common_OK), style = style)
                    }
                } else {
                    BasicText(stringResource(R.string.Report_WhyBody), style = display(13f).copy(color = Ink.white(0xAA)))
                    Column {
                        for (choice in ReportReasons.all) {
                            ReasonRow(stringResource(reasonWords(choice)), picked = reason == choice, enabled = !busy) { reason = choice }
                        }
                    }
                    val well = RoundedCornerShape(10.dp)
                    BasicTextField(
                        note,
                        onValueChange = { note = it.take(LONGEST_NOTE) },
                        enabled = !busy,
                        textStyle = display(15f).copy(color = Color.White),
                        cursorBrush = SolidColor(Color.White),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(84.dp)
                            .clip(well)
                            .background(Color.Black.copy(alpha = 0x22 / 255f))
                            .border(1.dp, Ink.cardBorder, well)
                            .padding(12.dp),
                        decorationBox = { field ->
                            Box {
                                if (note.isEmpty()) BasicText(stringResource(R.string.Report_NotePrompt), style = display(14f).copy(color = Ink.white(0x66)))
                                field()
                            }
                        },
                    )
                    said?.let { BasicText(said(it), style = display(12f).copy(color = Color(0xFFFFB4A0))) }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton(onClick = onClose, modifier = Modifier.weight(1f), enabled = !busy, height = 42.dp, radius = 10.dp, size = 14f) { style ->
                            BasicText(stringResource(R.string.Common_Cancel), style = style)
                        }
                        GlassButton(
                            onClick = {
                                val why = reason
                                if (busy || why == null) return@GlassButton
                                busy = true
                                said = null
                                focus.clearFocus()
                                scope.launch {
                                    val trouble = onSend(why, note.trim())
                                    busy = false
                                    when {
                                        trouble != null -> said = trouble
                                        onSent != null -> onSent()
                                        else -> sent = true
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                            weight = Weight.Primary,
                            enabled = !busy && reason != null,
                            height = 42.dp,
                            radius = 10.dp,
                            size = 14f,
                        ) { style ->
                            if (busy) RecordSpinner(18.dp) else BasicText(stringResource(R.string.Report_Send), style = style)
                        }
                    }
                }
            }
        }
    }
}

/** One reason: a round mark, filled while it is the one chosen, and its words. The whole row chooses it. */
@Composable
private fun ReasonRow(words: String, picked: Boolean, enabled: Boolean, onPick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(remember { MutableInteractionSource() }, indication = null, enabled = enabled, role = Role.RadioButton, onClick = onPick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(20.dp).border(2.dp, Ink.white(if (picked) 0xF2 else 0x55), CircleShape), contentAlignment = Alignment.Center) {
            if (picked) Box(Modifier.size(10.dp).clip(CircleShape).background(Color.White))
        }
        BasicText(words, style = display(15f).copy(color = Ink.white(if (picked) 0xFF else 0xCC)))
    }
}
