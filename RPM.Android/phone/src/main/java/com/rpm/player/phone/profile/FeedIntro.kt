package com.rpm.player.phone.profile

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rpm.player.core.R
import com.rpm.player.phone.R as PhoneR
import com.rpm.player.phone.design.GlassButton
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.Weight
import com.rpm.player.phone.design.display
import com.rpm.player.phone.design.displayBold
import com.rpm.player.phone.design.icon
import com.rpm.player.phone.design.system
import com.rpm.player.phone.ui.VinylGround
import kotlinx.coroutines.launch

/** The pages of the Feed tab's introduction, in the order they show. */
private enum class IntroPage(@StringRes val title: Int, @StringRes val body: Int, @DrawableRes val shot: Int?) {
    WELCOME(R.string.FeedIntro_WelcomeTitle, R.string.FeedIntro_WelcomeBody, null),
    FEED(R.string.FeedIntro_FeedTitle, R.string.FeedIntro_FeedBody, PhoneR.drawable.feed_intro_feed),
    REVIEWS(R.string.FeedIntro_ReviewsTitle, R.string.FeedIntro_ReviewsBody, PhoneR.drawable.feed_intro_reviews),
    PROFILE(R.string.FeedIntro_ProfileTitle, R.string.FeedIntro_ProfileBody, PhoneR.drawable.feed_intro_profile),
    SETUP(R.string.FeedIntro_SetupTitle, R.string.FeedIntro_SetupBody, null),
}

/** The lit dots and the setup page's ring: the welcome's cyan, so the two first-run walks look alike. */
private val ACCENT = Color(0xFF04C8FF)

/**
 * What the Feed tab shows the first time it opens: five pages to swipe or tap through, on the app's own background.
 *
 * 1. **The groove**: what the social side of rpm is, and the key that starts the tour.
 * 2. to 4. **The feed, reviews and the profile page**: one each, with a picture of that screen in a phone's frame.
 * 5. **Join in**: the key that opens the profile setup ([onSetUp]), and Maybe later ([onDone]).
 *
 * Skip, at the top of every page but the last, goes to the last page, so the way to set up a profile is never skipped
 * past without being seen. Either key on the last page ends the introduction for good.
 *
 * @param bottomRoom the room the tab bar and the mini player take at the foot.
 * @param canSetUp whether the reader has a page to set up: false while signed out, and the last page's key then ends
 *   the introduction only.
 */
@Composable
fun FeedIntro(bottomRoom: Dp, canSetUp: Boolean, onSetUp: () -> Unit, onDone: () -> Unit) {
    val pages = IntroPage.entries
    val pager = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    fun go(to: Int) = scope.launch { pager.animateScrollToPage(to) }
    BackHandler(enabled = pager.currentPage > 0) { go(pager.currentPage - 1) }

    Box(Modifier.fillMaxSize()) {
        VinylGround()
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = bottomRoom)) {
            // Skip, at the top right, on every page but the last.
            Box(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterEnd) {
                if (pager.currentPage < pages.lastIndex) {
                    BasicText(
                        stringResource(R.string.FeedIntro_Skip),
                        Modifier
                            .clickable(tapSource(), indication = null, role = Role.Button) { go(pages.lastIndex) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        style = system(15f).copy(color = Ink.white(0xCC)),
                    )
                }
            }
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { at ->
                IntroPageView(pages[at])
            }
            Foot(
                at = pager.currentPage,
                of = pages.size,
                canSetUp = canSetUp,
                onNext = { go(pager.currentPage + 1) },
                onSetUp = onSetUp,
                onDone = onDone,
            )
        }
    }
}

@Composable
private fun tapSource(): MutableInteractionSource = remember { MutableInteractionSource() }

/** One page: its picture filling what the words leave, then the title and the words under it. */
@Composable
private fun IntroPageView(page: IntroPage) {
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp, bottom = 20.dp), contentAlignment = Alignment.Center) {
            when {
                page == IntroPage.WELCOME -> Fan()
                page == IntroPage.SETUP -> SetupPicture()
                page.shot != null -> Shot(page.shot, Modifier.fillMaxHeight().aspectRatio(SHOT_SHAPE, matchHeightConstraintsFirst = true))
            }
        }
        BasicText(stringResource(page.title), style = displayBold(28f).copy(color = Color.White, lineHeight = 34.sp))
        Spacer(Modifier.height(10.dp))
        BasicText(stringResource(page.body), style = display(15f).copy(color = Ink.white(0xC4), lineHeight = 21.sp))
        Spacer(Modifier.height(8.dp))
    }
}

/** How wide a framed picture is for its height: the top of a phone's screen, a little taller than square. */
private const val SHOT_SHAPE = 0.62f

/**
 * A picture of one of the app's screens in a phone's rounded frame. It is cut to the frame from the top, and fades out
 * towards the foot, so the words under it are not crowded by a hard edge.
 */
@Composable
private fun Shot(@DrawableRes shot: Int, modifier: Modifier) {
    val frame = RoundedCornerShape(26.dp)
    Box(
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(0.62f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
            }
            .clip(frame)
            .background(Color.Black)
            .border(1.dp, Ink.white(0x40), frame),
    ) {
        Image(
            painterResource(shot),
            contentDescription = null,
            modifier = Modifier.fillMaxSize().padding(1.dp).clip(frame),
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
        )
    }
}

/** The greeting's picture: the three screens the tour shows, fanned out like records pulled from a shelf. */
@Composable
private fun Fan() {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val high = maxHeight * 0.86f
        val wide = minOf(high * SHOT_SHAPE, maxWidth * 0.46f)
        val tall = wide / SHOT_SHAPE
        val spread = with(androidx.compose.ui.platform.LocalDensity.current) { (maxWidth * 0.25f).toPx() }
        for ((shot, turn) in listOf(PhoneR.drawable.feed_intro_reviews to -9f, PhoneR.drawable.feed_intro_profile to 9f, PhoneR.drawable.feed_intro_feed to 0f)) {
            Shot(
                shot,
                Modifier
                    .width(wide)
                    .height(tall)
                    .graphicsLayer {
                        rotationZ = turn
                        translationX = spread * (turn / 9f)
                        translationY = if (turn == 0f) 0f else tall.toPx() * 0.06f
                    },
            )
        }
    }
}

/** The last page's picture: a round photo still to be chosen, with a pencil on its edge. */
@Composable
private fun SetupPicture() {
    Box(Modifier.size(168.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(148.dp).clip(CircleShape).background(Ink.white(0x1C)).border(3.dp, ACCENT, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(Glyph.profile, style = icon(58f).copy(color = Ink.white(0xDD)))
        }
        Box(
            Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 8.dp).size(44.dp).clip(CircleShape).background(ACCENT),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(Glyph.pencil, style = icon(17f).copy(color = Color.Black))
        }
    }
}

/**
 * The foot: the dots, lit up to the page showing, and the key that goes on. The last page has the setup key across the
 * width, and Maybe later under it.
 */
@Composable
private fun Foot(at: Int, of: Int, canSetUp: Boolean, onNext: () -> Unit, onSetUp: () -> Unit, onDone: () -> Unit) {
    val dots = @Composable { modifier: Modifier ->
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            for (dot in 0 until of) Box(Modifier.size(9.dp).clip(CircleShape).background(if (dot <= at) ACCENT else Ink.white(0x38)))
        }
    }
    if (at == of - 1) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 14.dp, bottom = 6.dp)) {
            dots(Modifier)
            Spacer(Modifier.height(14.dp))
            GlassButton(onClick = if (canSetUp) onSetUp else onDone, weight = Weight.Primary, inset = 22.dp) { style ->
                BasicText(Glyph.pencil, style = icon(12f).copy(color = style.color))
                Spacer(Modifier.width(8.dp))
                BasicText(stringResource(R.string.FeedIntro_SetupGo), maxLines = 1, style = style)
            }
            BasicText(
                stringResource(R.string.FeedIntro_Later),
                Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .clickable(tapSource(), indication = null, role = Role.Button, onClick = onDone)
                    .padding(10.dp),
                style = system(14f).copy(color = Ink.white(0xB3), textAlign = TextAlign.Center),
            )
        }
    } else {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            dots(Modifier.weight(1f))
            GlassButton(onClick = onNext, weight = Weight.Primary, stretches = false, inset = 22.dp) { style ->
                BasicText(stringResource(if (at == 0) R.string.FeedIntro_Discover else R.string.Wizard_Next), maxLines = 1, style = style)
                Spacer(Modifier.width(8.dp))
                BasicText(Glyph.into, style = icon(11f).copy(color = style.color))
            }
        }
    }
}
