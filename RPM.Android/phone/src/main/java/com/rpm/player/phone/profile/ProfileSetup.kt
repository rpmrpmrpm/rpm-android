@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.rpm.player.phone.profile

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import com.rpm.player.core.R
import com.rpm.player.core.cloud.Song
import com.rpm.player.phone.design.Alert
import com.rpm.player.phone.design.DialogKey
import com.rpm.player.phone.design.GlassButton
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.KeyRole
import com.rpm.player.phone.design.Weight
import com.rpm.player.phone.design.backdropSource
import com.rpm.player.phone.design.display
import com.rpm.player.phone.design.displayBold
import com.rpm.player.phone.design.kicker
import com.rpm.player.phone.design.rememberBackdrop
import com.rpm.player.phone.design.system
import com.rpm.player.phone.player.Spinner
import com.rpm.player.phone.settings.Switch
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The steps of the profile setup, in order. */
internal enum class SetupStep(@StringRes val title: Int, @StringRes val body: Int) {
    NAME(R.string.ProfileSetup_NameTitle, R.string.ProfileSetup_NameBody),
    PICTURES(R.string.ProfileSetup_PicturesTitle, R.string.ProfileSetup_PicturesBody),
    BADGE(R.string.ProfileSetup_BadgeTitle, R.string.ProfileSetup_BadgeBody),
    BACKGROUND(R.string.ProfileSetup_BackgroundTitle, R.string.ProfileSetup_BackgroundBody),
    ONLINE(R.string.ProfileSetup_OnlineTitle, R.string.ProfileSetup_OnlineBody),
    POST(R.string.ProfileSetup_PostTitle, R.string.ProfileSetup_PostBody),
}

/** What [PersonPage.save] says when the name step has to be done again. */
private val NAME_TROUBLES = setOf(R.string.Profile_NameTaken, R.string.Profile_NameNotAllowed, R.string.Profile_NameTooSoon)

/** The first words a first post can start from, on the last step. */
private val IDEAS = listOf(R.string.ProfileSetup_IdeaHello, R.string.ProfileSetup_IdeaSpinning, R.string.ProfileSetup_IdeaAlways)

private val ACCENT = Color(0xFF04C8FF)
private val MARGIN = 24.dp

/**
 * The profile setup, opened from the last page of the Feed tab's introduction: the edit page's cards ([EditPage]), one
 * step at a time, with the welcome's "Step 2 of 6", its dots and its key that goes on.
 *
 * 1. **Name**: the @username, chosen once and checked with the server as it is typed, and the display name. The key
 *    that goes on waits for a username that is free and a display name the server takes.
 * 2. **Pictures**: the profile photo and the banner.
 * 3. **Badge**: the badge under the name and its colour.
 * 4. **Background**: what the page is drawn on. Every step stands on the background chosen, so a choice shows at once.
 *    Going on from the background saves the steps before it, so the first post goes out under the new name.
 * 5. **Online**: whether the dot by the name shows when the reader has rpm open. Off unless they turn it on; it is saved
 *    on its own (`profile/presence-sharing`) when the step is left with the switch changed.
 * 6. **First post**: the post box, with a few first words to start from.
 *
 * Closing (the cross, or Back on the first step) with changes not saved asks first, as the edit page does.
 *
 * @param keep where the online switch is saved: a scope that outlives the setup, so closing it does not drop the write.
 * @param onDone ends the setup; true when it was gone through to the end, false when it was closed early.
 */
@Composable
internal fun ProfileSetup(
    page: PersonPage,
    images: ImageLoader,
    ownBadges: List<String>,
    playing: Song?,
    artistPhoto: (suspend (artist: String, album: String) -> String?)?,
    keep: CoroutineScope,
    onDone: (finished: Boolean) -> Unit,
) {
    LaunchedEffect(page.userId) { if (page.profile == null) page.read() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            // Every touch stops here: the feed under the setup is not in play.
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
    ) {
        if (page.profile == null) {
            Waiting(page, onClose = { onDone(false) })
        } else {
            Steps(page, images, ownBadges, playing, artistPhoto, keep, onDone)
        }
    }
}

/** While the reader's page is read: the wheel, or why it could not be read, and the cross to leave. */
@Composable
private fun Waiting(page: PersonPage, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { CloseKey(onClose) }
        Box(Modifier.align(Alignment.Center).padding(MARGIN)) {
            val trouble = page.trouble
            if (trouble != null) Quiet(stringResource(trouble)) else Spinner(22.dp, Color.White)
        }
    }
}

@Composable
private fun Steps(
    page: PersonPage,
    images: ImageLoader,
    ownBadges: List<String>,
    playing: Song?,
    artistPhoto: (suspend (artist: String, album: String) -> String?)?,
    keep: CoroutineScope,
    onDone: (finished: Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val backdrop = rememberBackdrop()
    // Made again after each save, so what was saved is what the next change is measured against.
    var edit by remember(page.userId) { mutableStateOf(PageEdit(page)) }
    var step by remember { mutableStateOf(SetupStep.NAME) }
    // The online switch: off unless the reader already has it on.
    var online by remember(page.userId) { mutableStateOf(page.profile?.sharesPresence == true) }
    var asking by remember { mutableStateOf(false) }
    var pictureFailed by remember { mutableStateOf(false) }
    // The first post, found to be one that may offend, waiting on the writer.
    var offending by remember { mutableStateOf(false) }
    val pick = rememberPicturePicker(edit) { failed -> pictureFailed = failed }
    val listening = page.profile?.listening
    val playingPhoto by produceState<String?>(null, listening?.artist) {
        value = if (listening != null) artistPhoto?.invoke(listening.artist, listening.album) else null
    }

    /** Saves the online switch when the step is left with it changed. The own page follows at once. */
    fun leaveOnline() {
        if (step != SetupStep.ONLINE || online == (page.profile?.sharesPresence == true)) return
        keep.launch { page.sharePresence(online) }
    }
    fun close() {
        leaveOnline()
        if (edit.changed) asking = true else onDone(false)
    }
    /** Saves what changed; true when there was nothing to save or all of it was saved. */
    suspend fun save(): Boolean {
        if (!edit.changed) return true
        if (!page.save(edit, ownBadges)) return false
        edit = PageEdit(page)
        return true
    }
    fun forward() {
        page.editTrouble = null
        pictureFailed = false
        when (step) {
            SetupStep.BACKGROUND -> scope.launch {
                when {
                    save() -> step = SetupStep.ONLINE
                    // A username taken in the meantime, or a name refused: back to the step that has it.
                    page.editTrouble in NAME_TROUBLES -> step = SetupStep.NAME
                }
            }
            SetupStep.ONLINE -> {
                leaveOnline()
                step = SetupStep.POST
            }
            SetupStep.POST -> scope.launch {
                if (page.draft.isBlank()) {
                    onDone(true)
                    return@launch
                }
                when (page.post(playing)) {
                    PostResult.Posted -> onDone(true)
                    PostResult.MayOffend -> offending = true
                    else -> Unit
                }
            }
            else -> step = SetupStep.entries[step.ordinal + 1]
        }
    }
    BackHandler {
        if (step == SetupStep.NAME) {
            close()
        } else {
            leaveOnline()
            step = SetupStep.entries[step.ordinal - 1]
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().backdropSource(backdrop)) {
            PageGroundView(edit.ground.wire)
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(start = MARGIN, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        stringResource(R.string.Wizard_StepOf, step.ordinal + 1, SetupStep.entries.size).uppercase(),
                        Modifier.weight(1f),
                        style = kicker(),
                    )
                    CloseKey(::close)
                }
                AnimatedContent(
                    step,
                    Modifier.weight(1f),
                    transitionSpec = { fadeIn(tween(240, delayMillis = 120)) togetherWith fadeOut(tween(120)) },
                    label = "setup step",
                ) { on ->
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = MARGIN).padding(top = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        BasicText(stringResource(on.title), style = displayBold(28f).copy(color = Color.White, lineHeight = 34.sp))
                        BasicText(stringResource(on.body), style = display(14f).copy(color = Ink.white(0xC4), lineHeight = 20.sp))
                        Spacer(Modifier.height(6.dp))
                        when (on) {
                            SetupStep.NAME -> {
                                NameCard(edit, page)
                                BioCard(edit)
                            }
                            SetupStep.PICTURES -> {
                                PhotoCard(edit, page, images, onPick = { pick(Picked.Photo) })
                                BannerCard(edit, page, images, playingPhoto, onPick = { pick(Picked.Banner) })
                            }
                            SetupStep.BADGE -> BadgesCard(edit, unlocked = (page.profile?.badges.orEmpty() + ownBadges).distinct())
                            SetupStep.BACKGROUND -> BackgroundCard(edit, gold = page.profile?.supporter == true)
                            SetupStep.ONLINE -> OnlineCard(online) { online = it }
                            SetupStep.POST -> FirstPost(page, playing)
                        }
                        val trouble = if (pictureFailed) R.string.Rpm_Profile_PictureFailed else page.editTrouble
                        trouble?.let { said -> BasicText(stringResource(said), style = display(13f).copy(color = Ink.red)) }
                        Spacer(Modifier.height(16.dp))
                    }
                }
                // An idea tapped and left as it was is not kept: the feed's post box would hold it after the setup.
                val ideas = IDEAS.map { stringResource(it) }
                Foot(step, edit, page, onNext = ::forward, onSkip = {
                    if (page.draft in ideas) page.draft = ""
                    onDone(true)
                })
            }
        }
        if (offending) {
            MayOffendSheet(
                backdrop,
                onPostAnyway = {
                    offending = false
                    scope.launch { if (page.post(playing, ask = false) == PostResult.Posted) onDone(true) }
                },
                onEdit = { offending = false },
            )
        }
        if (asking) {
            Alert(
                backdrop,
                stringResource(R.string.Rpm_Profile_UnsavedTitle),
                null,
                listOf(
                    DialogKey(stringResource(R.string.Rpm_Profile_Discard), KeyRole.Destructive) {
                        asking = false
                        onDone(false)
                    },
                    DialogKey(stringResource(R.string.Rpm_Profile_ApplyChanges)) {
                        asking = false
                        // A name the server would refuse stays on the step, to be put right first.
                        if (edit.nameValid) scope.launch { if (save()) onDone(false) } else step = SetupStep.NAME
                    },
                ),
            )
        }
    }
}

/** The online step's one switch, on a card as the other steps' are. */
@Composable
private fun OnlineCard(on: Boolean, onChange: (Boolean) -> Unit) {
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Ink.white(0x12))
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Switch) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onChange(!on)
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(stringResource(R.string.Rpm_Settings_ShowOnline), Modifier.weight(1f), style = display(15f).copy(color = Color.White))
        Spacer(Modifier.width(10.dp))
        Switch(on)
    }
}

/** The last step: the post box, and the first words to start from. A tap on one puts it in the box. */
@Composable
private fun FirstPost(page: PersonPage, playing: Song?) {
    PostBox(page, playing, Modifier, showSend = false, onSend = {})
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (idea in IDEAS) {
            val words = stringResource(idea)
            val shape = RoundedCornerShape(16.dp)
            BasicText(
                words.trim(),
                Modifier
                    .clip(shape)
                    .background(Ink.white(0x14))
                    .border(1.dp, Ink.white(0x2A), shape)
                    .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) { page.draft = words }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                style = display(13f).copy(color = Ink.white(0xDD)),
            )
        }
    }
}

/**
 * The foot: the dots, lit up to the step showing, and the key that goes on. The name step's key waits for a name the
 * server takes; the last step's says whether it posts, and has Skip for now under it.
 */
@Composable
private fun Foot(step: SetupStep, edit: PageEdit, page: PersonPage, onNext: () -> Unit, onSkip: () -> Unit) {
    val last = step == SetupStep.POST
    val busy = page.saving || page.sending
    val label = when {
        !last -> stringResource(R.string.Wizard_Next)
        page.draft.isBlank() -> stringResource(R.string.ProfileSetup_Finish)
        else -> stringResource(R.string.ProfileSetup_PostAndFinish)
    }
    val enabled = !busy && (step != SetupStep.NAME || (edit.nameValid && edit.usernameChosen))
    Column(Modifier.fillMaxWidth().padding(horizontal = MARGIN).padding(top = 12.dp, bottom = if (last) 4.dp else 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                for (dot in SetupStep.entries) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(if (dot.ordinal <= step.ordinal) ACCENT else Ink.white(0x38)))
                }
            }
            GlassButton(onClick = onNext, weight = Weight.Primary, enabled = enabled, stretches = false, inset = 22.dp) { style ->
                if (busy) {
                    Spinner(14.dp, style.color)
                    Spacer(Modifier.width(8.dp))
                }
                BasicText(label, maxLines = 1, style = style)
            }
        }
        if (last) {
            BasicText(
                stringResource(R.string.Wizard_SkipForNow),
                Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onSkip)
                    .padding(10.dp),
                style = system(14f).copy(color = Ink.white(0xB3), textAlign = androidx.compose.ui.text.style.TextAlign.Center),
            )
        }
    }
}
