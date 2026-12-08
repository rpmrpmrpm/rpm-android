package com.rpm.player.phone.radio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.ImageLoader
import com.rpm.player.core.R
import com.rpm.player.core.library.BannerCard
import com.rpm.player.core.library.Collection
import com.rpm.player.core.radio.LinkSite
import com.rpm.player.core.radio.RadioRepository
import com.rpm.player.core.radio.RadioStation
import com.rpm.player.core.radio.StationGroup
import com.rpm.player.core.radio.StationLink
import com.rpm.player.phone.design.BackKey
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.ScrollsToTop
import com.rpm.player.phone.design.backdropSource
import com.rpm.player.phone.design.display
import com.rpm.player.phone.design.dissolvesAtTop
import com.rpm.player.phone.design.rememberBackdrop
import com.rpm.player.phone.design.rememberTopPull
import com.rpm.player.phone.design.scrolled
import com.rpm.player.phone.design.system
import com.rpm.player.phone.home.Banner
import com.rpm.player.phone.home.BannerDress
import com.rpm.player.phone.home.BannerWords
import com.rpm.player.phone.home.HomeActions
import com.rpm.player.phone.home.ROW_ART
import com.rpm.player.phone.library.BACK_ROW
import com.rpm.player.phone.library.CentredAboutText
import com.rpm.player.phone.ui.ArtGround
import com.rpm.player.phone.ui.RecordSpinner

/**
 * A station group's page ([StationGroup]), built like a record's page ([com.rpm.player.phone.library.AlbumPage]). From
 * the top:
 *
 * - **The banner**, drawn as home's banner cards are ([Banner]): the group's banner picture whole across the top, the
 *   group's logo as the sleeve, the group's name as the title, and under it the group's description in a kicker's small
 *   letters and how many stations it has. The logo is the group's own logo picture, or else the logo of the station the
 *   admin chose for it, or else the first station's ([StationGroup.logoStationOf]). A tap on the card tunes in that
 *   station.
 * - **The bio**, centred and folded as the text about a record is ([CentredAboutText]).
 * - **The stations**, as rows of the tuner's list ([StationRow]): a tap tunes in, the heart saves.
 * - **Elsewhere**: the group's links, one plate a line, as the desktop's track info shows its links.
 * - **The other suggested groups**, as banner cards in a row, as a record's page shows Similar albums.
 *
 * The page is dressed in the banner's picture, as the radio home is ([BannerDress]).
 *
 * @param others the suggested groups to offer at the foot of the page ([othersThan]).
 * @param tuned the uuid of the station playing, which the playing mark follows.
 * @param onOpenGroup opens another group's page.
 */
@Composable
fun StationGroupPage(
    radio: RadioRepository,
    group: StationGroup,
    others: List<StationGroup>,
    collection: Collection,
    images: ImageLoader,
    tuned: String?,
    bottomRoom: Dp,
    onTune: (RadioStation) -> Unit,
    onSave: (RadioStation) -> Unit,
    onOpenGroup: (StationGroup) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val rules by radio.rules.collectAsStateWithLifecycle()
    val saved by radio.saved.collectAsStateWithLifecycle()
    val answer by produceState<List<RadioStation>?>(null, group) { value = radio.stationsIn(group) }
    val stations = remember(answer, rules) { answer?.let(rules::shown).orEmpty() }
    // Looked up once per list of saved stations, not once per row, as the tuner does.
    val savedIds = remember(saved) { saved.stations.mapTo(HashSet()) { it.uuid.lowercase() } }

    val density = LocalDensity.current
    val statusBar = WindowInsets.statusBars.asPaddingValues(density).calculateTopPadding()
    val top = statusBar + BACK_ROW
    val page = rememberBackdrop()
    val list = rememberLazyListState()
    ScrollsToTop(list)
    val pull = rememberTopPull()
    var dress by remember { mutableStateOf<BannerDress?>(null) }
    val actions = remember(onTune) { HomeActions(onOpen = {}, onOpenList = {}, onPlay = { _, _, _ -> }, onTune = onTune) }
    val count = if (stations.size == 1) stringResource(R.string.Stats_StationsOne) else stringResource(R.string.Stats_Stations, stations.size.toString())
    // The name is the title. The description goes under it, in the kicker's letters; without one, the kicker over the
    // name says why the group is shown.
    val words = BannerWords(
        group.description ?: stringResource(R.string.Radio_HomeStaffPicks),
        count,
        title = group.name,
        kickerUnder = group.description != null,
        sleeve = group.logo,
    )
    val aboutLead = stringResource(R.string.Radio_GroupAbout)
    val othersHeading = stringResource(R.string.Radio_GroupOthers)

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().backdropSource(page)) {
            ArtGround(dress?.wearing, images, colours = dress?.colours.orEmpty())
            LazyColumn(state = list, modifier = Modifier.fillMaxSize().dissolvesAtTop(top) { list.scrolled() }, overscrollEffect = pull) {
                item(key = "banner") {
                    val lead = group.logoStationOf(stations)
                    if (lead == null) {
                        // The stations are still being read: the banner needs one of them to tune in, and for its sleeve.
                        Box(Modifier.fillMaxWidth().height(top + BANNER_ROOM), contentAlignment = Alignment.Center) {
                            if (answer == null) RecordSpinner(34.dp)
                        }
                    } else {
                        Banner(
                            listOf(BannerCard.OfStation(lead)),
                            collection,
                            images,
                            rules.logoStamp,
                            overhang = top,
                            statusBar = statusBar,
                            turns = false,
                            pull = pull,
                            roomsRun = true,
                            onDress = { dress = it },
                            onReady = {},
                            actions = actions,
                            stationWords = { words },
                            stationPicture = { group.banner },
                            wholePicture = true,
                        )
                    }
                }
                group.bio?.let { bio ->
                    item(key = "about") {
                        CentredAboutText(bio, group.id, Modifier.padding(horizontal = 20.dp).padding(top = 18.dp, bottom = 18.dp), lead = aboutLead, capitalKeys = true)
                    }
                }
                items(stations, key = { "station:" + it.uuid }) { station ->
                    StationRow(
                        station,
                        images,
                        rules.logoStamp,
                        playing = tuned != null && station.answersTo(tuned),
                        isSaved = station.uuid.lowercase() in savedIds,
                        mayChange = saved.mine,
                        onTune = onTune,
                        onSave = onSave,
                    )
                }
                if (group.links.isNotEmpty()) {
                    item(key = "elsewhere") { Elsewhere(group.links, Modifier.padding(top = 28.dp)) }
                }
                if (others.isNotEmpty()) {
                    item(key = "others") { GroupsRow(othersHeading, others, images, onOpenGroup, Modifier.padding(top = 28.dp)) }
                }
                item(key = "foot") { Spacer(Modifier.height(40.dp + bottomRoom)) }
            }
        }
        // The back key floats over the page in the row kept free under the status bar, as on a record's page.
        Box(Modifier.padding(top = statusBar).height(BACK_ROW).padding(start = 20.dp), contentAlignment = Alignment.Center) {
            BackKey(page, onBack)
        }
    }
}

/**
 * Elsewhere: the group's links, one plate a line, as the desktop's track info shows its links. Each plate has the link's
 * name and, dimmer beside it, where it goes, so two links to one site can be told apart. A link the admin did not name
 * is named by its site ([LinkSite]); the first such link to a site that is not known by name is the broadcaster's own
 * site, and any other is named by its host.
 */
@Composable
private fun Elsewhere(links: List<StationLink>, modifier: Modifier) {
    val opener = LocalUriHandler.current
    val official = stringResource(R.string.TrackInfo_OfficialSite)
    val own = links.indexOfFirst { it.name == null && it.site == LinkSite.Other }
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BasicText(stringResource(R.string.TrackInfo_Elsewhere), style = display(19f).copy(color = Color.White))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            links.forEachIndexed { at, link ->
                val name = link.name ?: link.site.brand ?: if (at == own) official else link.host
                LinkPlate(name, link.shown) { opener.openUri(link.url) }
            }
        }
    }
}

/**
 * One link: a plate the width of the page, a little lighter while it is pressed, as the desktop's link buttons are
 * (`InkPlate`, `InkPlateLit`, a 6 corner). Taller than the desktop's, so a finger finds it.
 */
@Composable
private fun LinkPlate(name: String, address: String, onOpen: () -> Unit) {
    val presses = remember { MutableInteractionSource() }
    val pressed by presses.collectIsPressedAsState()
    val shape = remember { RoundedCornerShape(6.dp) }
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 40.dp)
            .clip(shape)
            .background(Ink.white(if (pressed) 0x2E else 0x18))
            .clickable(presses, indication = null, role = Role.Button, onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(name, maxLines = 1, style = system(13f, FontWeight.Medium).copy(color = Color.White))
        BasicText(address, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = system(13f).copy(color = Ink.white(0x99)))
    }
}

/**
 * Suggested groups in a row under a heading, as a record's page shows Similar albums: each group's banner card as tall as
 * the row's covers ([ROW_ART]), with its name and its description under it. A tap on a card opens its group's page.
 */
@Composable
private fun GroupsRow(heading: String, groups: List<StationGroup>, images: ImageLoader, onOpen: (StationGroup) -> Unit, modifier: Modifier) {
    val tall = ROW_ART.dp
    val wide = tall * BANNER_SHAPE
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BasicText(heading, Modifier.padding(horizontal = 20.dp), style = display(19f).copy(color = Color.White))
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(groups, key = { at, group -> "$at:" + group.id }) { _, group ->
                Column(Modifier.width(wide), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    // The page's own backdrop records this row, so the card cannot frost it.
                    GroupBanner(group, null, images, Modifier.size(wide, tall)) { onOpen(group) }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        BasicText(group.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = system(12f, FontWeight.Medium).copy(color = Color.White))
                        group.description?.let {
                            BasicText(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = system(11f).copy(color = Ink.secondary))
                        }
                    }
                }
            }
        }
    }
}

/** The room kept for the banner while the stations are read: about the height home's banner card is drawn at. */
private val BANNER_ROOM = 352.dp
