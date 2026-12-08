package com.rpm.player.phone.radio

import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.rpm.player.core.R
import com.rpm.player.core.radio.RadioStation
import com.rpm.player.core.radio.StationGroup
import com.rpm.player.core.radio.StationRules
import com.rpm.player.phone.design.AppColour
import com.rpm.player.phone.design.Backdrop
import com.rpm.player.phone.design.CHROME_BLUR
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.display
import com.rpm.player.phone.design.frost
import com.rpm.player.phone.design.glassTint
import com.rpm.player.phone.design.holdPress
import com.rpm.player.phone.home.ROW_ART
import com.rpm.player.phone.home.SECTIONS_APART
import com.rpm.player.phone.ui.CoverCorner
import kotlin.math.ceil

/**
 * Suggested by staff, on the radio home: one of the groups of stations the admin marked as a suggestion ([StationGroup]).
 * The radio home shows a different group on each launch of the app
 * ([com.rpm.player.core.radio.RadioHomePicks.staffGroup]); the group's page lists the others. The group is a glass card
 * with the group's banner picture, and a row of the group's stations that lies over the foot of the card. The stations
 * are drawn as on the other shelves of the radio home ([ShelfRow]).
 *
 * @param stations the group's stations as they are shown, not empty.
 * @param backdrop what the card frosts while its picture is not there yet: the page's ground.
 * @param onOpenGroup opens the group's page ([StationGroupPage]): a tap on its card.
 */
@Composable
internal fun StaffPicks(
    group: StationGroup,
    stations: List<RadioStation>,
    backdrop: Backdrop,
    images: ImageLoader,
    logoStamp: String,
    onTune: (RadioStation) -> Unit,
    onOpenGroup: (StationGroup) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BasicText(stringResource(R.string.Radio_HomeStaffPicks), Modifier.padding(horizontal = 20.dp), style = display(19f).copy(color = Color.White))
        SuggestedGroup(group, stations, backdrop, images, logoStamp, onTune, onOpenGroup)
    }
}

/** One suggested group: its banner card, and its stations over the foot of the card. */
@Composable
private fun SuggestedGroup(
    group: StationGroup,
    stations: List<RadioStation>,
    backdrop: Backdrop,
    images: ImageLoader,
    logoStamp: String,
    onTune: (RadioStation) -> Unit,
    onOpenGroup: (StationGroup) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // No wider than [GROUP_CARD_MOST]: on a phone on its side a card the screen's width would be taller than it.
        val width = minOf(maxWidth - 40.dp, GROUP_CARD_MOST)
        val height = width / BANNER_SHAPE
        GroupBanner(group, backdrop, images, Modifier.padding(horizontal = 20.dp).size(width, height)) { onOpenGroup(group) }
        // The row is drawn after the card, so it lies on top of it. Its logos get an opaque ground for that reason.
        ShelfRow(stations, images, logoStamp, onTune, Modifier.padding(top = height * (1f - ROW_OVER)), well = Ink.ground)
    }
}

/**
 * The group's banner card, made like the tab bar's glass ([com.rpm.player.phone.design.chromeGlass]): the glass colour and
 * a thin light edge, with the corner of a cover of the row's size ([CoverCorner]), so the card and the logos on it are
 * equally round. The banner picture fills the card from its centre, and a soft light along the inside of the edge makes
 * the glass rim ([glassRim]).
 *
 * The frost under the picture is drawn only until the picture has loaded: the picture then covers it completely, and a
 * frost costs a blur on every frame while the page scrolls.
 *
 * @param backdrop what the card frosts until its picture is there, or null for no frost: a card inside the content that
 * the page's own backdrop records cannot frost that backdrop.
 * @param onOpen a tap on the card.
 */
@Composable
internal fun GroupBanner(group: StationGroup, backdrop: Backdrop?, images: ImageLoader, modifier: Modifier, onOpen: () -> Unit) {
    val corner = CoverCorner.radius(ROW_ART.dp)
    val shape = remember(corner) { RoundedCornerShape(corner) }
    var shown by remember(group.banner) { mutableStateOf(false) }
    Box(
        modifier
            .holdPress(remember { MutableInteractionSource() }, onOpen, null)
            .then(if (shown || backdrop == null) Modifier else Modifier.frost(backdrop, shape, CHROME_BLUR))
            .glassTint(shape, AppColour.ON_GLASS)
            .border(1.dp, Ink.chromeEdge, shape)
            .clip(shape)
            .glassRim(corner),
    ) {
        if (group.banner != null) {
            AsyncImage(
                model = group.banner,
                contentDescription = group.name,
                imageLoader = images,
                contentScale = ContentScale.Crop,
                onSuccess = { shown = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * A soft light along the inside of the edge of a rounded card with [corner] corners, drawn over what the card shows. It is
 * at full strength near the edge and fades out smoothly [RIM] inside it. It is drawn in the overlay blend mode, so it
 * lightens the picture under it in the picture's own colours, as light along the edge of a pane of glass does. White on
 * a dark picture would turn it grey instead.
 */
private fun Modifier.glassRim(corner: Dp): Modifier = drawWithContent {
    drawContent()
    val radius = corner.toPx()
    // One line a pixel wide for each pixel of the rim, from the edge inwards, each one fainter than the last.
    val lines = ceil(RIM.toPx()).toInt().coerceAtLeast(1)
    for (line in 0 until lines) {
        // Full strength over the first tenth of the rim, then a smooth step down to nothing.
        val step = ((line / lines.toFloat() - 0.1f) / 0.9f).coerceIn(0f, 1f)
        val fade = 1f - step * step * (3f - 2f * step)
        val inset = line + 0.5f
        drawRoundRect(
            Color.White.copy(alpha = RIM_STRENGTH * fade),
            topLeft = Offset(inset, inset),
            size = Size(size.width - 2 * inset, size.height - 2 * inset),
            cornerRadius = CornerRadius((radius - inset).coerceAtLeast(0f)),
            style = Stroke(1f),
            blendMode = BlendMode.Overlay,
        )
    }
}

/** The banner card's width to its height: the shape of the pictures sites give for a link (1200 by 630). */
internal const val BANNER_SHAPE = 1.9f

/** The widest a group's banner card is drawn on the radio home. Upright the card is the screen's width less the margins. */
private val GROUP_CARD_MOST = 480.dp

/** The groups the admin marked as suggestions, in the admin's order. A group without a banner picture is left out: its
 * card would be empty. The admin says so beside the group. */
internal fun suggestedGroups(rules: StationRules): List<StationGroup> =
    rules.groups.filter { it.suggested && it.banner != null }

/** The group with [id], or null where the rules have none: a group the admin has since removed. */
internal fun groupOf(rules: StationRules, id: String): StationGroup? =
    rules.groups.firstOrNull { it.id == id }

/** The suggested groups to offer at the foot of [group]'s page: every suggested group but [group] itself. */
internal fun othersThan(rules: StationRules, group: StationGroup): List<StationGroup> =
    suggestedGroups(rules).filter { it.id != group.id }

/** How much of the banner card's height the row of stations covers, from the card's foot. */
private const val ROW_OVER = 0.26f

/** How far the glass rim's light reaches in from the card's edge. */
private val RIM = 8.dp

/** The rim's light at the edge itself, as the alpha of white in the overlay blend mode. On a dark picture the edge is
 * then two thirds brighter than the picture. */
private const val RIM_STRENGTH = 0.66f
