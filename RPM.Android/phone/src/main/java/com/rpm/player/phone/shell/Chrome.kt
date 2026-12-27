package com.rpm.player.phone.shell

import com.rpm.player.phone.coach.CoachTargets
import com.rpm.player.phone.coach.coachTarget
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rpm.player.core.R
import com.rpm.player.phone.design.Backdrop
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.chromeGlass
import com.rpm.player.phone.design.icon
import com.rpm.player.phone.design.system

/**
 * The main screens of the app, as on the iPhone (`RPMTab` in RPMUI/RPMTabBar.swift): Home, the library, the
 * feed of everyone's posts, the radio and the settings. Playlists are a way of reading the library, not a tab.
 */
enum class Tab(val glyph: String, @StringRes val label: Int) {
    Home(Glyph.home, R.string.Rpm_Tab_Home),
    Library(Glyph.library, R.string.Settings_Library),
    Feed(Glyph.feed, R.string.Rpm_Tab_Feed),
    Radio(Glyph.radio, R.string.Rpm_Tab_Radio),
    Settings(Glyph.settings, R.string.Settings_Title),
}

/**
 * The bottom of the app: what is playing, and where to go. This matches the iPhone's `RPMChrome`. It is two
 * floating glass shapes over the page. The mini player sits above the tab capsule. There is no solid panel
 * behind them, so the page shows through the glass. The mini player is shown while something is playing
 * ([miniPlayer] draws it).
 *
 * The shapes are 16 dp in from the sides. The capsule is 16 dp above the bottom of the screen, inside the
 * gesture bar, as the iPhone places it above the home indicator. With three-key navigation, a capsule there
 * would cover the keys. So it stands 8 dp above the keys instead.
 */
@Composable
fun Chrome(backdrop: Backdrop, showing: Tab, onShow: (Tab) -> Unit, miniPlayer: (@Composable () -> Unit)?, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val keys = WindowInsets.tappableElement.getBottom(density)
    val below: Dp = if (keys > 0) with(density) { keys.toDp() } + 8.dp else EDGE

    Column(
        modifier.padding(horizontal = EDGE).padding(bottom = below),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        miniPlayer?.invoke()
        TabBar(backdrop, showing, onShow)
    }
}

/** How far the shapes stand in from the sides, and the capsule up from the bottom. */
private val EDGE = 16.dp

/**
 * Whether the pages are laid out on their side: the screen is clearly wider than it is tall. A square screen, such as
 * the Titan's, keeps the upright layout either way up.
 */
@Composable
fun rememberSideLayout(): Boolean {
    val configuration = LocalConfiguration.current
    return configuration.screenWidthDp > configuration.screenHeightDp * SIDE_LAYOUT_RATIO
}

/** How much wider than tall the screen has to be for the side layout. */
private const val SIDE_LAYOUT_RATIO = 1.2f

/**
 * Where the pages go in the side layout: after the rail of tabs, and clear of a camera cut-out or the system's keys at
 * either side. The status bar stays at the top, and the pages leave room for it as they do upright.
 */
@Composable
fun sideRoom(): PaddingValues {
    val direction = LocalLayoutDirection.current
    val safe = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal).asPaddingValues()
    return PaddingValues(start = railStart(safe.calculateStartPadding(direction)) + RAIL_WIDTH, end = safe.calculateEndPadding(direction))
}

/**
 * Where the rail of tabs starts, given the room [safe] kept free at the start of the screen: close beside a camera
 * cut-out, which is a margin of its own, and [EDGE] in from a plain edge of the screen.
 */
private fun railStart(safe: Dp): Dp = if (safe > 0.dp) safe + RAIL_PAST_CUTOUT else EDGE

/** The space between a camera cut-out and the rail of tabs. */
private val RAIL_PAST_CUTOUT = 2.dp

/**
 * A page that covers the whole screen (a profile, the downloads), kept clear of a camera cut-out and of the system's keys
 * at the screen's sides, which a phone has only on its side. The strips beside the page are black, as the cut-out and the
 * keys are, and they take the touches there, so none reaches the app under the page. Upright it changes nothing.
 */
@Composable
fun ClearOfSides(content: @Composable () -> Unit) {
    val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val left = sides.getLeft(this, layoutDirection).toFloat()
                val right = sides.getRight(this, layoutDirection).toFloat()
                if (left > 0f) drawRect(Color.Black, size = Size(left, size.height))
                if (right > 0f) drawRect(Color.Black, topLeft = Offset(size.width - right, 0f), size = Size(right, size.height))
            }
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
            .windowInsetsPadding(sides),
    ) { content() }
}

/**
 * The chrome for a phone on its side ([rememberSideLayout]): the tabs stand one above the other in a glass rail at the
 * start of the screen, and the mini player floats along the foot of the pages, no wider than [MINI_MOST]. The pages are
 * laid out between the rail and the end of the screen ([sideRoom]). Like [Chrome] it is drawn over the pages, and only
 * its two shapes take touches.
 *
 * @param onBottomRoom the room the chrome takes from the foot of the pages, as [Chrome]'s height is for upright pages.
 */
@Composable
fun SideChrome(backdrop: Backdrop, showing: Tab, onShow: (Tab) -> Unit, miniPlayer: (@Composable () -> Unit)?, onBottomRoom: (Dp) -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val keys = WindowInsets.tappableElement.getBottom(density)
    val below: Dp = if (keys > 0) with(density) { keys.toDp() } + 8.dp else EDGE
    val safeStart = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal).asPaddingValues().calculateStartPadding(direction)
    val statusBar = with(density) { WindowInsets.statusBars.getTop(density).toDp() }
    val room = sideRoom()

    Box(modifier.fillMaxSize()) {
        // From the top of the pages' back key and titles down to the foot of the mini player, or where its foot would be.
        TabRail(backdrop, showing, onShow, Modifier.padding(start = railStart(safeStart), top = statusBar + RAIL_TOP, bottom = below).fillMaxHeight())
        if (miniPlayer != null) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = room.calculateStartPadding(direction) + EDGE, end = room.calculateEndPadding(direction) + EDGE, bottom = below)
                    .widthIn(max = MINI_MOST)
                    .onSizeChanged { onBottomRoom(with(density) { it.height.toDp() } + below + 8.dp) },
            ) {
                miniPlayer()
            }
        } else {
            LaunchedEffect(below) { onBottomRoom(below) }
        }
    }
}

/**
 * Where what floats over the pages above the chrome stands ([com.rpm.player.phone.upload.AboveChrome]): 8 dp above the
 * mini player, as wide as it, on a phone upright and on its side.
 *
 * @param chrome the room the chrome takes from the foot of the pages, as [Chrome] and [SideChrome] report it. The side's
 *   has the gap in it already.
 */
@Composable
internal fun Modifier.aboveChrome(sideways: Boolean, chrome: Dp): Modifier {
    if (!sideways) return padding(horizontal = EDGE).padding(bottom = chrome + 8.dp).fillMaxWidth()
    val direction = LocalLayoutDirection.current
    val room = sideRoom()
    return padding(start = room.calculateStartPadding(direction) + EDGE, end = room.calculateEndPadding(direction) + EDGE, bottom = chrome)
        .widthIn(max = MINI_MOST)
        .fillMaxWidth()
}

/** The widest the mini player is drawn on a phone on its side: a strip across the whole page would be hard to read. */
private val MINI_MOST = 560.dp

/** The width of the rail of tabs, the glass included. A tab in it is as wide as a tab in the upright capsule. */
private val RAIL_WIDTH = 80.dp

/**
 * How far under the status bar the rail starts: level with the top of a page's back key, which is 40 dp and centred in
 * the row of `BACK_ROW` (44 dp) kept free under the status bar.
 */
private val RAIL_TOP = 2.dp

/**
 * The tabs one above the other in a glass rail, for a phone on its side. The rail is as tall as its caller makes it, and
 * the tabs share its height: each tab is in the middle of its share, at the size it has in the upright capsule. As in
 * [TabBar], the selected tab sits on a white pill, as tall as the tab's share, that slides to the new tab with a spring.
 */
@Composable
private fun TabRail(backdrop: Backdrop, showing: Tab, onShow: (Tab) -> Unit, modifier: Modifier) {
    val rounding = RoundedCornerShape(TAB_HEIGHT / 2 + 4.dp)
    // The rail's corners less its padding, so the pill's corners follow the rail's at its two ends.
    val pill = RoundedCornerShape(TAB_HEIGHT / 2)
    val at by animateFloatAsState(showing.ordinal.toFloat(), spring(dampingRatio = 0.8f, stiffness = PILL_STIFFNESS), label = "rail pill")

    BoxWithConstraints(modifier.width(RAIL_WIDTH).chromeGlass(backdrop, rounding).padding(4.dp)) {
        val each = maxHeight / Tab.entries.size
        Box(Modifier.offset(y = each * at).fillMaxWidth().height(each).clip(pill).background(Ink.white(0x24)))
        Column {
            for (tab in Tab.entries) {
                TabFace(tab, lit = tab == showing, Modifier.fillMaxWidth().height(each)) { onShow(tab) }
            }
        }
    }
}

/**
 * Four tabs in a glass capsule, as the iPhone's `RPMTabBar`. The selected tab sits on a white pill. The pill
 * slides to the new tab with a spring like the iPhone's (response 0.35 s, damping 0.8).
 */
@Composable
private fun TabBar(backdrop: Backdrop, showing: Tab, onShow: (Tab) -> Unit) {
    val capsule = RoundedCornerShape(percent = 50)
    val at by animateFloatAsState(showing.ordinal.toFloat(), spring(dampingRatio = 0.8f, stiffness = PILL_STIFFNESS), label = "pill")

    BoxWithConstraints(Modifier.fillMaxWidth().chromeGlass(backdrop, capsule).padding(4.dp)) {
        val each = maxWidth / Tab.entries.size
        Box(Modifier.offset(x = each * at).width(each).height(TAB_HEIGHT).clip(capsule).background(Ink.white(0x24)))
        Row(Modifier.fillMaxWidth()) {
            for (tab in Tab.entries) {
                TabFace(tab, lit = tab == showing, Modifier.weight(1f)) { onShow(tab) }
            }
        }
    }
}

/** One tab: its icon above its name. The name uses the system font, as the iPhone's tab labels do. */
@Composable
private fun TabFace(tab: Tab, lit: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .height(TAB_HEIGHT)
            .coachTarget(tab.coachTarget)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BasicText(tab.glyph, style = icon(17f).copy(color = if (lit) Color.White else Ink.white(0x99)))
        BasicText(
            stringResource(tab.label),
            maxLines = 1,
            style = system(10f, if (lit) FontWeight.SemiBold else FontWeight.Normal).copy(color = if (lit) Color.White else Ink.white(0x80)),
        )
    }
}

/** The name the first-run hints point at this tab by ([CoachTargets]). */
private val Tab.coachTarget: String
    get() = when (this) {
        Tab.Home -> CoachTargets.TAB_HOME
        Tab.Library -> CoachTargets.TAB_LIBRARY
        Tab.Feed -> CoachTargets.TAB_FEED
        Tab.Radio -> CoachTargets.TAB_RADIO
        Tab.Settings -> CoachTargets.TAB_SETTINGS
    }

/** A tab's height, which the pill matches. */
private val TAB_HEIGHT = 52.dp

/** SwiftUI's `spring(response: 0.35)` as a stiffness: (2π / 0.35)². */
private const val PILL_STIFFNESS = 322f
