package com.rpm.player.phone.upload

import android.graphics.Bitmap
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rpm.player.core.R
import com.rpm.player.core.upload.QueuedTrack
import com.rpm.player.phone.PhoneApplication
import com.rpm.player.phone.design.Backdrop
import com.rpm.player.phone.design.CARD_BLUR
import com.rpm.player.phone.design.GlassButton
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.displayBold
import com.rpm.player.phone.design.frost
import com.rpm.player.phone.design.icon
import com.rpm.player.phone.settings.Switch
import com.rpm.player.phone.ui.CoverCorner
import kotlinx.coroutines.launch

// ── covers ──

/** The covers of the phone's songs, each read once and kept for the most recent ones. A picked file has none here: its
 * picture is inside the file, and reading it for a row would read the file. */
private object UploadCovers {
    private const val MOST = 200
    private val kept = LruCache<String, Bitmap>(MOST)

    fun kept(song: Long, pixels: Int): Bitmap? = kept.get("$song:$pixels")

    suspend fun read(library: MusicLibrary, song: Long, pixels: Int, album: Long?): Bitmap? =
        kept(song, pixels) ?: library.cover(song, pixels, album)?.also { kept.put("$song:$pixels", it) }
}

/** The cover of a song in the phone's library, null while it is read and for a song without one. */
@Composable
internal fun rememberPhoneCover(song: Long?, edge: Dp, album: Long? = null): Bitmap? {
    val library = (LocalContext.current.applicationContext as PhoneApplication).uploads.music.library
    val pixels = with(LocalDensity.current) { edge.roundToPx() }
    var cover by remember(song, pixels) { mutableStateOf(song?.let { UploadCovers.kept(it, pixels) }) }
    LaunchedEffect(song, pixels) { if (cover == null && song != null) cover = UploadCovers.read(library, song, pixels, album) }
    return cover
}

/** Reads the cover of a queued track for the strip, which keeps the one before it until this one is read. */
internal suspend fun phoneCover(library: MusicLibrary, trackId: String, pixels: Int): Bitmap? =
    QueuedTrack.libraryId(trackId)?.let { UploadCovers.read(library, it, pixels, null) }

/** A square cover from the phone's library, or [glyph] on the empty sleeve. */
@Composable
internal fun PhoneSleeve(cover: Bitmap?, edge: Dp, glyph: String = Glyph.record, radius: Dp = CoverCorner.radius(edge), ink: Color = Ink.white(0x3A), ground: Color = Color.Black.copy(alpha = 0x22 / 255f)) {
    val shape = RoundedCornerShape(radius)
    Box(Modifier.size(edge).clip(shape).background(ground).border(1.dp, Ink.cardBorder, shape), contentAlignment = Alignment.Center) {
        if (cover == null) {
            BasicText(glyph, style = icon(16f).copy(color = ink))
        } else {
            Image(remember(cover) { cover.asImageBitmap() }, null, Modifier.fillMaxSize(), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop)
        }
    }
}

// ── the sheet ──

/** The dark blue of the upload's sheets and its card, over the frost. */
internal val SHEET_BLUE = Color(0xFF121822)

/** How long a sheet takes to rise and to go down. */
private const val RISE_MS = 320
private const val FALL_MS = 260

/**
 * A sheet that rises over the app: the upload sheet, Add music and the picker. The iPhone's `uploadSheetFace`: the frost
 * under the sheets' dark blue. A tap beside it, Back, or a pull on its [header] puts it down.
 *
 * @param solid drawn without the frost, for a sheet over the welcome: the frost shows the app's pages, which are not what
 *   is behind the sheet there.
 * @param part how much of the height the sheet takes, from 0 to 1. A sheet on a phone on its side takes all of it.
 * @param onBack what Back does. By default it puts the sheet down.
 * @param over drawn over the whole screen above the sheet: a question.
 */
@Composable
internal fun RisingSheet(
    open: Boolean,
    backdrop: Backdrop,
    onClose: () -> Unit,
    solid: Boolean = false,
    part: Float = 1f,
    onBack: () -> Unit = onClose,
    header: @Composable () -> Unit,
    over: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    AnimatedVisibility(open, enter = fadeIn(tween(RISE_MS)), exit = fadeOut(tween(FALL_MS))) {
        val scope = rememberCoroutineScope()
        val pulled = remember { Animatable(0f) }
        val close by rememberUpdatedState(onClose)
        val density = LocalDensity.current
        val far = with(density) { PULL_AWAY.toPx() }
        val fast = with(density) { FLING_AWAY.toPx() }
        val side = com.rpm.player.phone.shell.rememberSideLayout()
        val height by animateFloatAsState(if (side) 1f else part, tween(250), label = "sheet height")
        val direction = LocalLayoutDirection.current
        val sides = WindowInsets.safeDrawing.asPaddingValues()
        val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        BackHandler(onBack = onBack)
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose)
                .statusBarsPadding()
                .padding(top = 10.dp)
                .padding(start = sides.calculateStartPadding(direction), end = sides.calculateEndPadding(direction)),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier
                    .animateEnterExit(slideInVertically(tween(RISE_MS)) { it }, slideOutVertically(tween(FALL_MS)) { it })
                    .graphicsLayer { translationY = pulled.value }
                    .widthIn(max = SHEET_MOST)
                    .fillMaxWidth()
                    .fillMaxHeight(height)
                    .then(if (solid) Modifier.clip(shape).background(SHEET_BLUE) else Modifier.frost(backdrop, shape, CARD_BLUR).clip(shape).background(SHEET_BLUE.copy(alpha = 0.78f)))
                    // A tap on the sheet itself is not a tap beside it.
                    .clickable(remember { MutableInteractionSource() }, indication = null) {},
            ) {
                Column(
                    Modifier.draggable(
                        rememberDraggableState { by -> scope.launch { pulled.snapTo((pulled.value + by).coerceAtLeast(0f)) } },
                        Orientation.Vertical,
                        onDragStopped = { speed -> if (pulled.value > far || speed > fast) close() else pulled.animateTo(0f, tween(200)) },
                    ),
                ) {
                    Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(36.dp, 5.dp).clip(CircleShape).background(Ink.white(0x4D)))
                    }
                    header()
                }
                Box(Modifier.weight(1f).fillMaxWidth()) { content() }
            }
        }
        over()
    }
}

private val PULL_AWAY = 120.dp
private val FLING_AWAY = 900.dp

/** The widest a sheet is drawn, for a tablet or a phone on its side. */
private val SHEET_MOST = 640.dp

/** A sheet's title in the middle of its row, with a key at the start or none, and what stands at the end. */
@Composable
internal fun SheetHeader(title: String, start: (@Composable () -> Unit)? = null, end: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (start != null) start() else Spacer(Modifier.size(40.dp))
        BasicText(title, Modifier.weight(1f), maxLines = 1, style = displayBold(17f).copy(color = Color.White, textAlign = TextAlign.Center))
        end()
    }
}

/** A round key in a sheet's header. */
@Composable
internal fun SheetKey(glyph: String, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Ink.white(0x14))
            .border(1.dp, Ink.chromeEdge, CircleShape)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { BasicText(glyph, style = icon(14f).copy(color = Color.White)) }
}

@Composable
internal fun CloseKey(onClick: () -> Unit) = SheetKey(Glyph.close, stringResource(R.string.About_Close), onClick)

// ── parts ──

/** A small heading in capitals, such as "RPM CLOUD" over the storage bar. */
@Composable
internal fun Kicker(text: String, modifier: Modifier = Modifier) {
    BasicText(text.uppercase(), modifier, style = displayBold(11f).copy(color = Ink.white(0x87)))
}

/** A bar: [fraction] of it in [color], on a faint track. */
@Composable
internal fun UploadBar(fraction: Double, color: Color, glows: Boolean, modifier: Modifier = Modifier, height: Dp = 4.dp) {
    Box(
        modifier.fillMaxWidth().height(height).drawBehind {
            val round = CornerRadius(size.height / 2)
            drawRoundRect(Ink.white(0x24), cornerRadius = round)
            val lit = size.width * fraction.coerceIn(0.0, 1.0).toFloat()
            if (lit <= 0f) return@drawBehind
            if (glows) {
                val spill = 3.dp.toPx()
                drawRoundRect(color.copy(alpha = 0.2f), Offset(0f, -spill), Size(lit, size.height + 2 * spill), CornerRadius(size.height / 2 + spill))
            }
            drawRoundRect(color, size = Size(lit, size.height), cornerRadius = round)
        },
    )
}

/** The line between two rows. */
@Composable
internal fun Rule(alpha: Int = 0x14, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(Ink.white(alpha)))

/** A key with a glyph before its label. */
@Composable
internal fun GlyphButton(
    glyph: String?,
    label: String,
    modifier: Modifier = Modifier,
    weight: com.rpm.player.phone.design.Weight = com.rpm.player.phone.design.Weight.Ghost,
    enabled: Boolean = true,
    stretches: Boolean = false,
    inset: Dp = 18.dp,
    onClick: () -> Unit,
) {
    GlassButton(onClick, modifier, weight, enabled, stretches, inset = inset) { style ->
        if (glyph != null) {
            BasicText(glyph, style = icon(12f).copy(color = style.color))
            Spacer(Modifier.width(8.dp))
        }
        BasicText(label, maxLines = 1, style = style)
    }
}

/** A row that is a switch, with [label] before it. */
@Composable
internal fun SwitchRow(on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, label: @Composable () -> Unit) {
    val haptics = com.rpm.player.phone.design.rememberHaptics()
    Row(
        modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Switch) {
            haptics.pick()
            onChange(!on)
        },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { label() }
        Switch(on)
    }
}

/** The round tick of a row: cyan with a check when picked, a ring when not. */
@Composable
internal fun PickTick(on: Boolean) {
    Box(
        Modifier.size(26.dp).clip(CircleShape).then(if (on) Modifier.background(Ink.cyan) else Modifier.border(2.dp, Ink.white(0x4D), CircleShape)),
        contentAlignment = Alignment.Center,
    ) { if (on) BasicText(Glyph.check, style = icon(12f).copy(color = Color(0xFF0E1520))) }
}
