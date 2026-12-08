package com.rpm.player.phone.radio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.ImageLoader
import com.rpm.player.core.R
import com.rpm.player.core.library.BannerCard
import com.rpm.player.core.library.Collection
import com.rpm.player.core.radio.Essential
import com.rpm.player.core.radio.RadioGenres
import com.rpm.player.core.radio.RadioHomePicks
import com.rpm.player.core.radio.RadioRepository
import com.rpm.player.core.radio.RadioStation
import com.rpm.player.core.radio.StationGroup
import com.rpm.player.core.radio.StationPick
import com.rpm.player.core.radio.StationWhy
import com.rpm.player.core.radio.countryName
import com.rpm.player.phone.design.Backdrop
import com.rpm.player.phone.downloads.StationCoverMark
import com.rpm.player.phone.design.GlassKey
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.PageTitle
import com.rpm.player.phone.design.ScrollsToTop
import com.rpm.player.phone.design.backdropSource
import com.rpm.player.phone.design.display
import com.rpm.player.phone.design.dissolvesAtTop
import com.rpm.player.phone.design.frostsAtTop
import com.rpm.player.phone.design.holdPress
import com.rpm.player.phone.design.icon
import com.rpm.player.phone.design.rememberBackdrop
import com.rpm.player.phone.design.rememberTopPull
import com.rpm.player.phone.design.system
import com.rpm.player.phone.design.tapsToTop
import com.rpm.player.phone.home.Banner
import com.rpm.player.phone.home.BannerDress
import com.rpm.player.phone.home.BannerWords
import com.rpm.player.phone.home.HomeActions
import com.rpm.player.phone.home.PANELS_APART
import com.rpm.player.phone.home.PEEK
import com.rpm.player.phone.home.QUICK_ART
import com.rpm.player.phone.home.QUICK_LINE
import com.rpm.player.phone.home.QUICK_STATION_INSET
import com.rpm.player.phone.home.QUICK_TALL
import com.rpm.player.phone.home.ROW_ART
import com.rpm.player.phone.home.SECTIONS_APART
import com.rpm.player.phone.library.FOOT
import com.rpm.player.phone.ui.RecordSpinner
import com.rpm.player.phone.ui.ArtGround
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.util.Locale
import com.rpm.player.phone.ui.coverSquare

/** How many local stations the row under Quick selection shows. */
private const val LOCAL_ROW = 20

/** How many of the world's most played stations the last row shows. */
private const val POPULAR_ROW = 20

/** How many times the suggestions' genres are asked for while an answer is empty, and how long apart. */
private const val ANSWER_TRIES = 3
private const val ANSWER_RETRY_MS = 10_000L

/**
 * The radio tab's first page, built like home ([com.rpm.player.phone.home.HomePage]). From the top:
 *
 * - **The banner** ([RadioHomePicks.banner]): two of the stations heard most ("On repeat"), two of the stations the
 *   staff suggest, a different two each day ([RadioHomePicks.staff]), and for the rest stations suggested from the
 *   person's taste, one of each in turn. While there is no taste to go by, the local stations stand in for the
 *   suggestions. From each of these, the stations with a card picture of their own are taken first, from anywhere in
 *   the list, and those that also have a description from the admin before the others; they also come first on the
 *   banner. Each card shows its card picture, or else stands on its station's room, as home's radio card does. It says
 *   why the station is there, and under the name the station's description, or else its genre and country.
 * - **Quick selection**, drawn as home's is ([RadioHomePicks.quick]): the stations the person pinned, then the three
 *   saved stations they hear most, then the rest of the suggestions from their taste: the genres they listen to, from
 *   their own country, with a station from another country after every two ([RadioHomePicks.suggested]). A long press
 *   on any station pins it here ([StationHolds]).
 * - **A row of the saved stations**: every one of them, the one saved or heard most recently first
 *   ([RadioHomePicks.savedRow]), drawn as the local stations are. Left out while there are none.
 * - **Suggested by staff**: one of the groups of stations the admin marked as a suggestion, a different one on each
 *   launch of the app ([RadioHomePicks.staffGroup]), as a glass card with the group's banner picture and a row of its
 *   stations over the foot of the card ([StaffPicks]). Left out while there are none.
 * - **A row of local stations**: the most played stations of the listener's country. Left out when the directory has
 *   none for that country: the stations read then are the world's, and the last row already shows those.
 * - **A row of the world's most played stations**, without the local ones.
 *
 * The round key on the title's line opens the tuner: the dial, the search and the full list of stations ([RadioPage]).
 *
 * The page is dressed in the front card's look, as home is: the ground under the whole page takes the card's picture,
 * or the colours of the room it stands on ([BannerDress]).
 *
 * @param pinned the stations pinned to Quick selection, in the order they were pinned.
 * @param onScreen whether this page is the one showing: the banner turns only then.
 * @param launch this launch of the app, counted from 1 ([com.rpm.player.phone.PhoneSettings.countLaunch]): it decides
 * which suggested group is shown.
 * @param onOpenGroup opens a suggested group's page ([StationGroupPage]).
 */
@Composable
fun RadioHome(
    radio: RadioRepository,
    collection: Collection,
    images: ImageLoader,
    pinned: List<RadioStation>,
    bottomRoom: Dp,
    onScreen: Boolean,
    launch: Int,
    onTune: (RadioStation) -> Unit,
    onOpenTuner: () -> Unit,
    onOpenGroup: (StationGroup) -> Unit,
) {
    val essential by radio.essential.collectAsStateWithLifecycle()
    val rules by radio.rules.collectAsStateWithLifecycle()
    val saved by radio.saved.collectAsStateWithLifecycle()
    val heardRows by radio.listens.top.collectAsStateWithLifecycle()
    val savedAt by radio.favorites.savedAt.collectAsStateWithLifecycle()
    val popularAll by radio.popular.collectAsStateWithLifecycle()
    // Each time the radio is shown: what is stale is read again, as the tuner does.
    LaunchedEffect(Unit) { radio.refresh() }

    val country = (essential as? Essential.Read)?.countryCode
    val local = remember(essential, rules) {
        (essential as? Essential.Read)?.takeIf { it.countryCode != null }?.let { rules.shown(it.stations) }.orEmpty().take(LOCAL_ROW)
    }
    val heard = remember(heardRows, rules) { rules.shown(heardRows.map { it.station }) }
    val pinnedShown = remember(pinned, rules) { rules.shown(pinned) }
    val savedShown = remember(saved, rules) { rules.shown(saved.stations) }
    // The times saved are this person's own: another account's stations, on a shared collection, go by the listens alone.
    val savedRow = remember(savedShown, savedAt, heardRows, saved.mine) {
        RadioHomePicks.savedRow(savedShown, if (saved.mine) savedAt else emptyMap(), heardRows)
    }
    // The person's own stations, the pinned and saved ones first: they decide a tie between two genres.
    val theirs = remember(pinnedShown, savedShown, heard) { pinnedShown + savedShown + heard.take(RadioHomePicks.TASTE_FROM) }
    val genres = remember(theirs) { RadioHomePicks.taste(theirs) }
    // The directory's answers for those genres: in the listener's country, and in the whole world. Asked once the
    // country is known, or known to be unknown, so the first suggestions are not all from abroad. An empty answer is
    // asked again a few times: a failed read is not kept, so it is read again, and an empty one is kept and costs nothing.
    val countryRead = essential !is Essential.NotRead
    val answers by produceState(emptyList<List<RadioStation>>() to emptyList<List<RadioStation>>(), genres, country, countryRead) {
        if (!countryRead) return@produceState
        repeat(ANSWER_TRIES) { tried ->
            if (tried > 0) delay(ANSWER_RETRY_MS)
            value = coroutineScope {
                val home = genres.map { genre -> async { if (country == null) emptyList() else radio.stationsOf(genre, country) } }
                val world = genres.map { genre -> async { radio.stationsOf(genre) } }
                home.awaitAll() to world.awaitAll()
            }
            if ((value.first + value.second).none { it.isEmpty() }) return@produceState
        }
    }
    val popular = remember(popularAll, rules, local) { RadioHomePicks.without(rules.shown(popularAll), local).take(POPULAR_ROW) }
    // With no genres yet, the local stations and the world's stand in for the answers.
    // All of them: the banner looks through them all for stations with a card picture, and the quick selection takes
    // as many of the rest as it has room for.
    val forYou = remember(answers, rules, theirs, genres, country, local, popular) {
        if (genres.isEmpty()) {
            RadioHomePicks.suggested(listOf(local), listOf(popular), country, theirs, most = Int.MAX_VALUE)
        } else {
            RadioHomePicks.suggested(answers.first.map(rules::shown), answers.second.map(rules::shown), country, theirs, most = Int.MAX_VALUE)
        }
    }
    // The groups the admin marked as suggestions, each with its stations as the directory lists them.
    val suggestions = remember(rules) { suggestedGroups(rules) }
    val suggestionAnswers by produceState(emptyList<Pair<StationGroup, List<RadioStation>>>(), suggestions) {
        value = coroutineScope { suggestions.map { group -> async { group to radio.stationsIn(group) } }.awaitAll() }
    }
    val staffPicks = remember(suggestionAnswers, rules) {
        suggestionAnswers.map { (group, stations) -> group to rules.shown(stations) }.filter { it.second.isNotEmpty() }
    }
    // The section shows one group, and the groups take turns from one launch to the next. The banner still takes its
    // staff stations from every group.
    val staffPick = remember(staffPicks, launch) { RadioHomePicks.staffGroup(staffPicks, launch) }
    val today = remember { LocalDate.now().toEpochDay() }
    val staffStations = remember(staffPicks, today) { RadioHomePicks.staff(staffPicks.map { it.second }, today) }
    // The stations with a card picture of their own first, those that also have a description from the admin before
    // the others: their cards are the best looking ones. Until there is a taste to go by and its answers are in, the
    // local stations fill the banner's last places.
    val banner = remember(heard, staffStations, forYou, local, genres, rules) {
        val byTaste = genres.isNotEmpty() && forYou.isNotEmpty()
        RadioHomePicks.banner(
            heard,
            staffStations,
            if (byTaste) forYou else local,
            if (byTaste) StationWhy.ForYou else StationWhy.Local,
        ) { station ->
            when {
                rules.cards.addressOf(station) == null -> 0
                station.edit?.description == null -> 1
                else -> 2
            }
        }
    }
    // The quick selection does not repeat the banner's suggestions.
    val savedQuick = remember(savedShown, heardRows) { RadioHomePicks.mostHeard(savedShown, heardRows) }
    val quick = remember(pinnedShown, savedQuick, forYou, banner) {
        RadioHomePicks.quick(pinnedShown, savedQuick, RadioHomePicks.without(forYou, banner.map { it.station }))
    }
    val why = remember(banner) { banner.associate { it.station.uuid to it.why } }

    val density = LocalDensity.current
    val statusBar = WindowInsets.statusBars.asPaddingValues(density).calculateTopPadding()
    var heading by remember { mutableStateOf(0.dp) }
    var dress by remember { mutableStateOf<BannerDress?>(null) }
    val scroll = rememberScrollState()
    ScrollsToTop(scroll)
    // The ground, which the tuner key frosts, and the rows as they scroll, which the band under the title frosts.
    val ground = rememberBackdrop()
    val rows = rememberBackdrop()
    val pull = rememberTopPull()
    val atTop by remember { derivedStateOf { scroll.value < 1 } }
    val overhang = if (banner.isNotEmpty() && heading > 0.dp) heading + statusBar else 0.dp
    val actions = remember(onTune) { HomeActions(onOpen = {}, onOpenList = {}, onPlay = { _, _, _ -> }, onTune = onTune) }
    val kickers = mapOf(
        StationWhy.Heard to stringResource(R.string.Radio_HomeOnRepeat),
        StationWhy.Local to stringResource(R.string.Radio_HomeNearYou),
        StationWhy.Staff to stringResource(R.string.Radio_HomeStaffPicks),
        StationWhy.ForYou to stringResource(R.string.Radio_HomeForYou),
    )

    Box(Modifier.fillMaxSize()) {
        // The front card's picture or colours, as home's ground takes them. The app's own ground until a card has dressed
        // the page.
        Box(Modifier.fillMaxSize().backdropSource(ground)) { ArtGround(dress?.wearing, images, colours = dress?.colours.orEmpty()) }
        Column(
            Modifier
                .fillMaxSize()
                .dissolvesAtTop(statusBar + heading, frosted = true) { scroll.value.toFloat() }
                .backdropSource(rows)
                .verticalScroll(scroll, overscrollEffect = pull)
                .padding(bottom = FOOT + bottomRoom),
            verticalArrangement = Arrangement.spacedBy(SECTIONS_APART),
        ) {
            if (banner.isNotEmpty()) {
                Banner(
                    banner.map { BannerCard.OfStation(it.station) },
                    collection,
                    images,
                    rules.logoStamp,
                    overhang,
                    statusBar,
                    turns = onScreen && atTop,
                    pull,
                    roomsRun = onScreen,
                    onDress = { dress = it },
                    onReady = {},
                    actions = actions,
                    stationWords = { station -> stationCardWords(station, kickers[why[station.uuid]] ?: kickers.getValue(StationWhy.Heard)) },
                    stationPicture = { rules.cards.addressOf(it) },
                )
            } else {
                Spacer(Modifier.height(heading + statusBar))
            }
            QuickStations(quick, images, rules.logoStamp, onTune)
            if (savedRow.isNotEmpty()) {
                StationShelf(stringResource(R.string.Radio_HomeSavedStations), savedRow, images, rules.logoStamp, onTune)
            }
            staffPick?.let { (group, stations) -> StaffPicks(group, stations, ground, images, rules.logoStamp, onTune, onOpenGroup) }
            if (local.isNotEmpty()) StationShelf(stringResource(R.string.Radio_HomeLocal), local, images, rules.logoStamp, onTune)
            if (popular.isNotEmpty()) StationShelf(stringResource(R.string.Radio_HomePopular), popular, images, rules.logoStamp, onTune)
            when {
                local.isEmpty() && popular.isEmpty() && essential is Essential.Unavailable -> Trouble()
                local.isEmpty() && popular.isEmpty() -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { RecordSpinner(34.dp) }
            }
        }
        // What scrolls up under the title, frosted as it goes, as on home.
        Box(Modifier.fillMaxWidth().height(statusBar + heading + 30.dp).frostsAtTop(rows, statusBar + heading) { scroll.value.toFloat() })
        // The title's band takes every touch, so nothing under it is tuned through it, and a tap takes the page to its top.
        Box(Modifier.fillMaxWidth().height(statusBar + heading).tapsToTop())
        PageTitle(
            stringResource(R.string.Rpm_Tab_Radio),
            Modifier
                .statusBarsPadding()
                .padding(start = 20.dp, end = 16.dp, bottom = 10.dp)
                .onSizeChanged { heading = with(density) { it.height.toDp() } + 10.dp },
        )
        // Where home has its collections key: on the title's line, 16 from the edge, over the title's band.
        TunerKey(ground, onOpenTuner, Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 4.dp, end = 16.dp))
    }
}

/** The round glass key that opens the tuner. */
@Composable
private fun TunerKey(backdrop: Backdrop, onOpenTuner: () -> Unit, modifier: Modifier) {
    val haptics = LocalHapticFeedback.current
    val label = stringResource(R.string.Radio_HomeTuner)
    GlassKey(
        backdrop,
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onOpenTuner()
        },
        modifier = modifier.semantics { contentDescription = label },
    ) {
        BasicText(Glyph.tuner, style = icon(15f).copy(color = Ink.white(0xB8)))
    }
}

/**
 * Quick selection, drawn as home's is (`PicksRow`): lines in panels of four, from the top down, swiped one panel at a
 * time with the edge of the next panel showing. While it has nothing, a line says how to pin a station.
 */
@Composable
private fun QuickStations(picks: List<StationPick>, images: ImageLoader, logoStamp: String, onTune: (RadioStation) -> Unit) {
    val panels = picks.chunked(QUICK_TALL)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.height(34.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(stringResource(R.string.Home_QuickPicks), style = display(19f).copy(color = Color.White))
        }
        if (panels.isEmpty()) {
            BasicText(stringResource(R.string.Radio_HomeQuickEmpty), Modifier.padding(horizontal = 20.dp), style = system(13f).copy(color = Ink.secondary))
            return@Column
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = minOf(maxWidth - 40.dp - if (panels.size > 1) PEEK else 0.dp, com.rpm.player.phone.home.PANEL_MOST)
            val trailing = maxOf(20.dp, maxWidth - 20.dp - width)
            HorizontalPager(
                rememberPagerState { panels.size },
                pageSize = PageSize.Fixed(width),
                contentPadding = PaddingValues(start = 20.dp, end = trailing),
                pageSpacing = PANELS_APART,
                modifier = Modifier.height(QUICK_LINE * (panels.maxOfOrNull { it.size } ?: 0)),
                verticalAlignment = Alignment.Top,
            ) { page ->
                Column { for (pick in panels[page]) QuickStation(pick, images, logoStamp, onTune) }
            }
        }
    }
}

/** One line of Quick selection: the station's logo with the playing mark on it, its name, and why it is there with its country. */
@Composable
private fun QuickStation(pick: StationPick, images: ImageLoader, logoStamp: String, onTune: (RadioStation) -> Unit) {
    val station = pick.station
    val holds = LocalStationHolds.current
    val kind = stringResource(
        when (pick.why) {
            StationWhy.Pinned -> R.string.Radio_HomePinned
            StationWhy.Saved -> R.string.Radio_HomeSaved
            else -> R.string.Radio_HomeForYou
        },
    )
    val place = station.countryCode?.let { countryName(it, Locale.getDefault()) } ?: station.country
    val line = if (place.isNullOrBlank()) kind else stringResource(R.string.Home_QuickKindJoin, kind, place)
    Row(
        Modifier
            .fillMaxWidth()
            .height(QUICK_LINE)
            .holdPress(remember { MutableInteractionSource() }, { onTune(station) }, holds?.let { { it.of(station) } }),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            // The rounding every cover has, from its size (CoverCorner).
            Box(Modifier.size(QUICK_ART).clip(coverSquare(QUICK_ART)).background(Color.Black.copy(alpha = 0x22 / 255f))) {
                StationFace(station, logoStamp, images, QUICK_ART, inset = QUICK_STATION_INSET, Modifier.fillMaxSize()) {
                    BasicText(Glyph.radio, style = icon(15f).copy(color = Ink.white(0x3A)))
                }
            }
            // The bars in a dark circle on the logo while the station plays, as on home's Quick selection.
            StationCoverMark(station, QUICK_ART, Modifier.matchParentSize())
        }
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            // The AD mark right after the name, as on the radio page's rows.
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    station.display,
                    Modifier.weight(1f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = system(14f, FontWeight.Medium).copy(color = Color.White),
                )
                if (station.carriesAds) AdsBadge()
            }
            BasicText(line, maxLines = 1, overflow = TextOverflow.Ellipsis, style = system(12f).copy(color = Ink.secondary))
        }
    }
}

/** A row of stations under a heading, scrolled sideways, at the size of home's rows of records. */
@Composable
private fun StationShelf(heading: String, stations: List<RadioStation>, images: ImageLoader, logoStamp: String, onTune: (RadioStation) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BasicText(heading, Modifier.padding(horizontal = 20.dp), style = display(19f).copy(color = Color.White))
        ShelfRow(stations, images, logoStamp, onTune)
    }
}

/**
 * The stations of a shelf, scrolled sideways: each one's logo at the size of home's records ([ROW_ART]), with its name and
 * its genre and country under it. A tap tunes in, a long press opens the station's menu ([StationHolds]).
 *
 * @param well what fills a logo's square under the logo. Transparent on the page's ground; opaque where the row lies over
 * a picture, so the picture does not show through a logo with gaps.
 */
@Composable
internal fun ShelfRow(
    stations: List<RadioStation>,
    images: ImageLoader,
    logoStamp: String,
    onTune: (RadioStation) -> Unit,
    modifier: Modifier = Modifier,
    well: Color = Color.Transparent,
) {
    val art = ROW_ART.dp
    val holds = LocalStationHolds.current
    LazyRow(modifier, contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(stations, key = { it.uuid }) { station ->
            Column(
                Modifier.width(art).holdPress(remember { MutableInteractionSource() }, { onTune(station) }, holds?.let { { it.of(station) } }),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                val square = coverSquare(art)
                Box(Modifier.size(art).clip(square).background(well).background(Color.Black.copy(alpha = 0x22 / 255f)).border(1.dp, Ink.cardBorder, square)) {
                    StationFace(station, logoStamp, images, art, inset = 16.dp, Modifier.fillMaxSize()) {
                        BasicText(Glyph.radio, style = icon(30f).copy(color = Ink.white(0x3A)))
                    }
                    AdsCorner(station.carriesAds)
                }
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    BasicText(station.display, maxLines = 1, overflow = TextOverflow.Ellipsis, style = system(12f, FontWeight.Medium).copy(color = Color.White))
                    shortLine(station)?.let {
                        BasicText(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = system(11f).copy(color = Ink.secondary))
                    }
                }
            }
        }
    }
}

/** Shown when the directory did not answer and there is nothing to list. */
@Composable
private fun Trouble() {
    BasicText(
        stringResource(R.string.Radio_DirectoryDown),
        Modifier.padding(horizontal = 20.dp),
        style = system(13f).copy(color = Ink.secondary),
    )
}

/**
 * A station's card as the banners draw it, on home and on the radio home: the admin's description under the name, on up
 * to two lines, where there is one, else the genre and the country.
 */
internal fun stationCardWords(station: RadioStation, kicker: String): BannerWords {
    val described = station.edit?.description
    return BannerWords(kicker, described ?: shortLine(station), lines = if (described == null) 1 else 2)
}

/** Example: "Jazz · Netherlands". The station's first genre and its country, either of them, or null with neither. */
private fun shortLine(station: RadioStation): String? {
    val genre = station.shownTags.firstNotNullOfOrNull { RadioGenres.names(it).firstOrNull() }
    val place = station.countryCode?.let { countryName(it, Locale.getDefault()) } ?: station.country?.takeIf { it.isNotBlank() }
    return listOfNotNull(genre, place).joinToString(" · ").ifEmpty { null }
}
