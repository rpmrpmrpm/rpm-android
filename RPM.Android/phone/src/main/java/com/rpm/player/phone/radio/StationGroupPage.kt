package com.rpm.player.phone.radio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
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
import coil3.compose.AsyncImage
import com.rpm.player.core.R
import com.rpm.player.core.library.BannerCard
import com.rpm.player.core.library.Collection
import com.rpm.player.core.radio.LinkSite
import com.rpm.player.core.radio.RadioRepository
import com.rpm.player.core.radio.RadioStation
import com.rpm.player.core.radio.StationGroup
import com.rpm.player.core.radio.StationLink
import com.rpm.player.phone.design.BackKey
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.displayBold
import com.rpm.player.phone.design.icon
import com.rpm.player.phone.design.isSquare
import com.rpm.player.phone.design.pt
import com.rpm.player.phone.design.rememberPicture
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
import com.rpm.player.phone.library.BesideColumn
import com.rpm.player.phone.library.CentredAboutText
import com.rpm.player.phone.library.SideBand
import com.rpm.player.phone.library.besideColumn
import com.rpm.player.phone.library.besideSleeve
import com.rpm.player.phone.shell.rememberSideLayout
import com.rpm.player.phone.ui.coverSquare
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
 * **On a phone on its side the page is laid out as a record's page is there** ([BesideColumn]): the group's logo as the
 * sleeve beside the back key, the name, the description and how many stations it has under it, and the bio under them.
 * It has no keys: a tap on a station tunes it in. The stations, the links and the other groups are on the right. There
 * is no banner card: the banner picture, or the logo where there is none, is the page's ground.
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

    // The stations, the links and the other groups: under the banner and the bio on a tall page, on the right of the
    // page on its side.
    val rows: LazyListScope.() -> Unit = {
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

    Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize().backdropSource(page)) {
            if (isSquare(maxWidth, maxHeight) && rememberSideLayout()) {
                ArtGround(group.banner ?: group.logo, images)
                val lead = group.logoStationOf(stations)
                val side = rememberScrollState()
                ScrollsToTop(side)
                val left = besideColumn(maxWidth)
                val edge = besideSleeve(left)
                val band = SideBand.of(top, maxHeight, bottomRoom)
                Row(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .width(left)
                            .fillMaxHeight()
                            .dissolvesAtTop(top) { side.value.toFloat() }
                            .verticalScroll(side),
                    ) {
                        BesideColumn(
                            band,
                            edge,
                            sleeve = {
                                GroupSleeve(group, lead, rules.logoStamp, images, edge)
                                GroupWords(group.name, words.kicker, count)
                            },
                            keys = {},
                        ) {
                            group.bio?.let { bio ->
                                CentredAboutText(bio, group.id, Modifier.padding(top = 12.dp, bottom = 12.dp), lead = aboutLead, capitalKeys = true)
                            }
                            if (answer == null) RecordSpinner(34.dp)
                        }
                        Spacer(Modifier.height(bottomRoom))
                    }
                    LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxHeight().dissolvesAtTop(top) { list.scrolled() }) {
                        item(key = "top") { Spacer(Modifier.height(top)) }
                        rows()
                    }
                }
                return@BoxWithConstraints
            }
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
                rows()
            }
        }
        // The back key floats over the page in the row kept free under the status bar, as on a record's page.
        Box(Modifier.padding(top = statusBar).height(BACK_ROW).padding(start = 20.dp), contentAlignment = Alignment.Center) {
            BackKey(page, onBack)
        }
    }
}

/**
 * The group's logo as a record's sleeve, [edge] on a side, on a phone on its side: the group's own logo picture, or else
 * the logo of [lead], the station the banner card would show, on its made ground ([StationFace]).
 */
@Composable
private fun GroupSleeve(group: StationGroup, lead: RadioStation?, logoStamp: String, images: ImageLoader, edge: Dp) {
    val shape = coverSquare(edge)
    Box(
        Modifier
            .size(edge)
            .shadow(10.dp, shape, ambientColor = Color.Black.copy(alpha = 0.5f), spotColor = Color.Black.copy(alpha = 0.5f))
            .clip(shape)
            .background(Color.Black.copy(alpha = 0x22 / 255f))
            .border(1.dp, Ink.cardBorder, shape),
        contentAlignment = Alignment.Center,
    ) {
        val mark = @Composable { BasicText(Glyph.radio, style = icon(52f).copy(color = Ink.white(0x3A))) }
        val logo = group.logo
        when {
            logo != null -> {
                mark()
                AsyncImage(
                    model = rememberPicture(logo, edge),
                    contentDescription = null,
                    imageLoader = images,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // The logo kept in from the edge by the share the banner's sleeve keeps it (14 dp of 124 dp).
            lead != null -> StationFace(lead, logoStamp, images, edge, inset = edge * (14f / 124f), Modifier.fillMaxSize()) { mark() }
            else -> mark()
        }
    }
}

/** The group's name, centred under its logo, with the line about the group ([kicker]) and how many stations it has. */
@Composable
private fun GroupWords(name: String, kicker: String, count: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = displayBold(24f).copy(color = Color.White, textAlign = TextAlign.Center))
        BasicText(kicker, maxLines = 3, overflow = TextOverflow.Ellipsis, style = display(12f).copy(color = Ink.white(0xCC), letterSpacing = pt(1.5f), textAlign = TextAlign.Center))
        BasicText(
            count,
            Modifier
                .clip(RoundedCornerShape(percent = 50))
                .background(Ink.white(0x1F))
                .padding(horizontal = 10.dp, vertical = 3.dp),
            style = display(12f).copy(color = Ink.white(0xE6)),
        )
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
