package com.rpm.player.tv.ui

import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.FlowPreview
import com.rpm.player.core.library.ArtistArtwork
import coil3.request.Disposable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import coil3.ImageLoader
import coil3.request.ImageRequest
import com.rpm.player.core.R
import com.rpm.player.core.library.ArtistCredit
import com.rpm.player.core.library.ArtistOrdering
import com.rpm.player.core.library.ArtistSort
import com.rpm.player.core.library.ArtistWall
import com.rpm.player.core.library.ArtistWallItem
import com.rpm.player.core.library.Artwork
import com.rpm.player.core.library.Collection
import com.rpm.player.core.library.Walls

/**
 * The artists list (the desktop Pegasus's PegasusChrome.Artists): every act the collection files a record
 * under. The acts and their order come from [com.rpm.player.core.library.ArtistWall], the TV's port of the wall
 * every head builds. The order key in the top right opens the four orders ([ArtistOrdering]), as the album wall's
 * opens its own. OK opens the artist's page. No back key: the remote's Back goes home, as on the wall.
 *
 * With [carousel] (the albums screen's view, [PlayerSettings.albumCarousel]) the acts turn on the album carousel's
 * arc ([ArtistsCarousel]); otherwise they stand in a grid ([ArtistsGrid]).
 */
@Composable
fun ArtistsScreen(
    walls: Walls,
    collection: Collection,
    images: ImageLoader,
    artwork: Artwork,
    state: BrowseState,
    carousel: Boolean,
    backdrop: Backdrop,
    mini: MiniPlayerState,
    onOpenArtist: (ArtistWallItem) -> Unit,
) {
    val byKey = remember(collection) { collection.albums.associateBy { it.key } }
    val order = state.artistOrder
    val shown = remember(walls, order) { ArtistSort.by(walls.artists, order, byKey) }
    if (carousel) {
        ArtistsCarousel(shown, order, collection, images, artwork, state, backdrop, mini, onOpenArtist)
    } else {
        ArtistsGrid(shown, order, collection, images, artwork, state, mini, onOpenArtist)
    }
}

/**
 * The acts in a grid, [ARTIST_COLUMNS] to a row, each a round photograph ([FaceCard]) with the name under it.
 *
 * The search key stands left of the sort key, as on the album wall, and opens into a field there; the sort key stays
 * beside it. Unlike the album wall's search, the words typed narrow the grid itself, as on the desktop
 * (ArtistsSearch_TextChanged): once the typing has settled for [SEARCH_SETTLE_MS], only the acts whose name holds
 * every word are shown ([actsMatching], all of them), from the top, and the alphabet follows them. With none, the
 * grid says nothing matches. Back in the field (the keyboard takes the first) gives the focus to the grid when
 * something is typed and found; with nothing typed it closes the field, and with nothing found the next Back does.
 * Down from the field goes to the grid too.
 *
 * In name order an alphabet stands down the right edge ([AlphabetLadder]). Right from the last
 * column enters it and it grows; Up and Down step through the letters and scroll the list so the row of the letter's
 * first act is at the top; Left, OK and Back go to that act.
 */
@Composable
private fun ArtistsGrid(
    all: List<ArtistWallItem>,
    order: ArtistOrdering,
    collection: Collection,
    images: ImageLoader,
    artwork: Artwork,
    state: BrowseState,
    mini: MiniPlayerState,
    onOpenArtist: (ArtistWallItem) -> Unit,
) {
    val search = state.artistSearch
    // The words the grid is narrowed by: what is typed, once it has stood for [SEARCH_SETTLE_MS], so the grid is not
    // laid out again for every letter.
    var settled by remember { mutableStateOf(search.query) }
    LaunchedEffect(search.query) {
        // A cleared field gives the whole grid back at once.
        if (search.query.isNotBlank() && search.query != settled) delay(SEARCH_SETTLE_MS)
        settled = search.query
    }
    val keys = remember(all) { lazy { all.map { ArtistWall.searchKey(it.name) } } }
    // The acts on show: every act, or those holding every word typed.
    val shown = remember(all, settled) {
        if (settled.isBlank()) all else actsMatching(all, { keys.value }, settled, most = Int.MAX_VALUE)
    }
    val grid = rememberLazyGridState()
    // The side in pixels a card draws its photograph at, told by the cards themselves, for the decode ahead.
    var faceEdge by remember { mutableIntStateOf(0) }
    FacesAhead(grid, shown, faceEdge, collection, images, artwork)
    val underKeys = rememberUnderKeys(grid, ARTIST_COLUMNS)
    val atTop = remember { derivedStateOf { grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0 } }
    // The screen in front hands the mini player its scroll answer, which it reads live; one kept under it does not
    // (LocalOnTop).
    val onTop = LocalOnTop.current
    SideEffect { if (onTop) mini.follow(atTop) }
    // A new requester for each order. One kept across orders would stay attached to the card that was first in the
    // last order until the grid has laid the new order out, so the request after a new order would land on that
    // card in its new place (for example Various Artists, mid-list). A fresh one is attached only to the card that
    // is first now, once it is composed, and a request before then is refused and retried.
    val first = remember(order) { FocusRequester() }
    val returnTo = remember { FocusRequester() }
    // Whether the card the list asks the focus for holds it now, told by the card's own focus: the top card after
    // a new order, or the card opened last. A request is not proof (see the effect at the end).
    var topHolds by remember(order) { mutableStateOf(false) }
    var openedHolds by remember(order) { mutableStateOf(false) }
    val orderKey = remember { FocusRequester() }
    val menu = rememberRowMenu()
    val opened = state.openedArtist

    // The alphabet, in name order only: in the other orders a letter's acts are not together. Each letter and the
    // place in the list of its first act, in the order the list meets them.
    val ladder = remember(shown, order) { if (order == ArtistOrdering.Name) LadderLetters.of(shown) else LadderLetters.NONE }
    val ladderKey = remember { FocusRequester() }
    // The first act of the letter in hand, which Left, OK and Back from the ladder go to.
    val letterHead = remember(order) { FocusRequester() }
    var letter by remember(ladder) { mutableIntStateOf(0) }
    var onLadder by remember { mutableStateOf(false) }
    // The card that had the focus last, so the ladder opens on its letter.
    var focusedIndex by remember(order) { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    fun toLetter(to: Int) {
        if (ladder.letters.isEmpty()) return
        letter = to.coerceIn(0, ladder.letters.lastIndex)
        scope.launch { grid.scrollToItem(ladder.starts[letter]) }
    }
    BackHandler(enabled = onLadder && LocalOnTop.current) { runCatching { letterHead.requestFocus() } }

    // The top card, from the field. Asked again a frame later: a request made as the keyboard closes is spent waking
    // the view's own focus, which the keyboard took (see [WallFind]). With the top card scrolled away, the grid goes
    // back to its top first.
    fun focusTop() {
        val now = runCatching { first.requestFocus() }.getOrDefault(false)
        scope.launch {
            if (!now) grid.scrollToItem(0)
            withFrameNanos { }
            if (!topHolds) runCatching { first.requestFocus() }
        }
    }
    // Leaving the field: to the grid when something is typed and found, which keeps the field open. With nothing
    // typed the field closes, the focus going to the grid first so that Compose does not look for a new place.
    // Typed and nothing found, the field keeps the focus as the keyboard closes, so the words can be read against
    // the empty grid; a Back after that ([closeOnNothing]) closes the field and gives the whole grid back.
    fun leaveField(closeOnNothing: Boolean) {
        val found = search.query.isNotBlank() && actsMatching(all, { keys.value }, search.query, most = 1).isNotEmpty()
        when {
            found -> {
                settled = search.query
                focusTop()
            }
            search.query.isBlank() || closeOnNothing -> {
                if (search.query.isBlank() && shown.isNotEmpty()) focusTop()
                settled = ""
                search.close()
                scope.launch {
                    withFrameNanos { }
                    focusTop()
                }
            }
        }
    }
    var inField by remember { mutableStateOf(false) }
    KeyboardClosing(search.open) { leaveField(closeOnNothing = false) }
    BackHandler(enabled = search.open && inField && LocalOnTop.current) { leaveField(closeOnNothing = true) }
    // New words show the grid from its top. Not on the way in: Back from a page keeps the grid where it was.
    var narrowedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(settled) {
        if (narrowedOnce) grid.scrollToItem(0)
        narrowedOnce = true
    }

    Box(Modifier.fillMaxSize()) {
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Message(stringResource(if (all.isEmpty()) R.string.Rpm_Library_Empty else R.string.Artists_NoMatch))
            }
        } else {
            LazyVerticalGrid(
                state = grid,
                columns = GridCells.Fixed(ARTIST_COLUMNS),
                contentPadding = PaddingValues(start = 34.px, end = 50.px + if (ladder.letters.isEmpty()) 0.px else LADDER_NARROW, top = WALL_TOP, bottom = 28.px),
                horizontalArrangement = Arrangement.spacedBy(CARD_GAP),
                verticalArrangement = Arrangement.spacedBy(CARD_GAP),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(shown, key = { _, artist -> artist.name }) { index, artist ->
                    FaceCard(
                        artist = artist,
                        collection = collection,
                        images = images,
                        artwork = artwork,
                        onEdge = { faceEdge = it },
                        onClick = {
                            state.openedArtist = artist.name
                            onOpenArtist(artist)
                        },
                        modifier = when {
                            artist.name == opened -> Modifier.focusRequester(returnTo).onFocusChanged { openedHolds = it.isFocused }
                            artist === shown.first() -> Modifier.focusRequester(first).onFocusChanged { topHolds = it.isFocused }
                            else -> Modifier
                        }
                            .then(if (ladder.letters.isNotEmpty() && index == ladder.starts.getOrNull(letter)) Modifier.focusRequester(letterHead) else Modifier)
                            .onFocusChanged { if (it.isFocused) focusedIndex = index }
                            // Up from any card of the first row reaches the order key in the top right corner,
                            // as on the album wall; the search by layout finds it only from the column under it.
                            // Right from the last column, and from the last card, enters the alphabet.
                            .focusProperties {
                                if (index < ARTIST_COLUMNS) up = orderKey
                                if (ladder.letters.isNotEmpty() && (index % ARTIST_COLUMNS == ARTIST_COLUMNS - 1 || index == shown.lastIndex)) right = ladderKey
                            }
                            .then(underKeys.mark(index)),
                    )
                }
            }
        }

        if (ladder.letters.isNotEmpty()) {
            AlphabetLadder(
                letters = ladder.letters,
                current = letter,
                active = onLadder,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = WALL_TOP, bottom = 28.px, end = 12.px)
                    .focusRequester(ladderKey)
                    .onFocusChanged {
                        // Entering, the ladder opens on the letter of the card the remote came from.
                        if (it.isFocused && !onLadder) letter = ladder.letterAt(focusedIndex)
                        onLadder = it.isFocused
                    }
                    .focusProperties {
                        left = letterHead
                        right = FocusRequester.Cancel
                        up = FocusRequester.Cancel
                        down = FocusRequester.Cancel
                    }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionUp -> { toLetter(letter - 1); true }
                            Key.DirectionDown -> { toLetter(letter + 1); true }
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { runCatching { letterHead.requestFocus() }; true }
                            else -> false
                        }
                    }
                    .focusable(),
            )
        }

        val sortName = stringResource(R.string.Viz_ArtistsSort)
        // The orders' names, read here because the menu is built in the key's click.
        val orderNames = ArtistOrdering.entries.associateWith { stringResource(orderLabel(it)) }
        val underTools = { if (underKeys.index >= 0) underKeys.requester else FocusRequester.Default }
        Row(
            Modifier.align(Alignment.TopEnd).padding(top = 14.px, end = 50.px),
            horizontalArrangement = Arrangement.spacedBy(8.px),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WallSearch(
                state = search,
                wide = SEARCH_WIDE,
                keysWide = 0.px,
                modifier = Modifier.onFocusChanged { inField = search.open && it.hasFocus },
                onOpen = {
                    search.focusField = true
                    search.showKeyboard = true
                    search.open = true
                },
                keysDown = underTools,
                onLeave = { leaveField(closeOnNothing = false) },
                onEmptyBlur = { search.close() },
                field = remember { FocusRequester() },
            )
            ToolBox {
                ToolKey(
                    onClick = {
                        menu.open(
                            title = "",
                            // The order in force wears the tick, as on the desktop (ArtistsSort_Click).
                            choices = ArtistOrdering.entries.map { o ->
                                MenuTick(orderNames.getValue(o), ticked = o == state.artistOrder) {
                                    // A new order forgets the artist last opened, so the list goes back to its
                                    // top rather than to that artist's new place.
                                    if (state.artistOrder != o) state.openedArtist = null
                                    state.artistOrder = o
                                }
                            },
                            returnTo = orderKey,
                        )
                    },
                    modifier = Modifier.focusRequester(orderKey).focusProperties { down = underTools() }.semantics { contentDescription = sortName },
                ) { Glyph(Fa.SORT, TOOL_GLYPH, Ink.Key) }
            }
        }
    }

    RowMenu(menu)

    // Back from an artist's page: that artist's card, scrolled to. Otherwise the first card. Asked again when
    // the order changes; the order menu forgets the opened artist first, so that is the top.
    LaunchedEffect(order) {
        val at = shown.indexOfFirst { it.name == opened }
        val target = if (at >= 0) returnTo else first
        grid.scrollToItem(if (at >= 0) at else 0)
        // Asked on each of the next frames until the card takes it: after a new order the card now at the top is
        // not composed until the scroll has been laid out, and a request before then is refused ([first] is new
        // for the order, so it cannot be held by the card that was first before).
        //
        // Asked until the card itself says it holds the focus, not until a request returns true. The screens give
        // the focus back to the item they last had when it enters them from outside (RpmApp's focusRestorer, so
        // that closing the side menu returns to where the remote was). The sort menu's closing leaves the focus
        // outside, so the first request here enters the screens and is handed to the card focused before the
        // order key, wherever it now stands (for example Various Artists, mid-list). A request made once the focus
        // is inside the screens moves it within them and lands.
        repeat(FOCUS_TRIES) {
            withFrameNanos { }
            if (if (at >= 0) openedHolds else topHolds) return@LaunchedEffect
            runCatching { target.requestFocus() }
        }
    }
}

/**
 * The acts on the album carousel's arc ([CoverCarousel]), in the order chosen: each act's photograph in a circle,
 * their initial in its middle until it is in (or where there is none), and their name on the card under the arc.
 * OK opens the act's page, and Back from it comes back to the carousel with the same act in front. In name order Up
 * opens the letters, A to Z ([LadderLetters]); in the other orders a letter's acts are not together, so there are
 * none and Up goes to the tools. The sort key and the search key stand in the top right, as on the album wall.
 *
 * The search ([WallFind]) does not narrow the carousel, where one match would fill the ring with copies of one act.
 * It lists the acts whose name holds every word typed in the card under the field ([actsMatching]), each their
 * photograph over the number of their records, as the search screen's rows do.
 */
@Composable
private fun ArtistsCarousel(
    shown: List<ArtistWallItem>,
    order: ArtistOrdering,
    collection: Collection,
    images: ImageLoader,
    artwork: Artwork,
    state: BrowseState,
    backdrop: Backdrop,
    mini: MiniPlayerState,
    onOpenArtist: (ArtistWallItem) -> Unit,
) {
    val ring = remember { FocusRequester() }
    val orderKey = remember { FocusRequester() }
    val menu = rememberRowMenu()
    val search = state.artistSearch
    // There is no scroll to follow: the mini player stands as it does at the top of a list, as on the album
    // carousel. The screen in front hands it over; one kept under it does not (LocalOnTop).
    val atTop = remember { mutableStateOf(true) }
    val onTop = LocalOnTop.current
    SideEffect { if (onTop) mini.follow(atTop) }

    // The act in front, kept while the screen is, so Back from an act's page comes back to it. A new order starts at
    // its first act; the same order read again (a new load of the collection) keeps the act in front by name.
    val last = remember { arrayOfNulls<Pair<List<ArtistWallItem>, CarouselState>>(1) }
    val lastOrder = remember { arrayOfNulls<ArtistOrdering>(1) }
    val front = remember(shown) {
        val before = last[0]
        CarouselState().also {
            it.front = if (before == null || lastOrder[0] != order) 0 else keptAct(before.first, before.second.front, shown)
            last[0] = shown to it
            lastOrder[0] = order
        }
    }
    val letters = remember(shown, order) {
        if (order != ArtistOrdering.Name) emptyList()
        else LadderLetters.of(shown).let { ladder -> ladder.letters.mapIndexed { i, c -> WallLetter(c.toString(), ladder.starts[i]) } }
    }
    // Every act's name as the search compares it, worked out on the first search rather than for every opening.
    val keys = remember(shown) { lazy { shown.map { ArtistWall.searchKey(it.name) } } }
    val query = search.query
    val results = remember(shown, query) { actsMatching(shown, { keys.value }, query) }

    fun open(act: ArtistWallItem) {
        state.openedArtist = act.name
        onOpenArtist(act)
    }

    // The ring takes the focus before the search closes, and once more a frame later, as on the album wall.
    val scope = rememberCoroutineScope()
    fun focusRing() {
        runCatching { ring.requestFocus() }
        scope.launch {
            withFrameNanos { }
            runCatching { ring.requestFocus() }
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Message(stringResource(R.string.Rpm_Library_Empty)) }
        } else {
            CoverCarousel(
                items = shown,
                state = front,
                focus = ring,
                up = orderKey,
                wheel = if (letters.isEmpty()) null else CarouselWheel(letters, { it.initial.toString() }, backdrop, mini),
                images = images,
                // Only a photograph already known is decoded ahead; the others are asked for as the act comes round.
                aheadOf = { act -> if (ArtistCredit.isVariousArtists(act.name)) null else artwork.peek(act.name).photo() },
                cover = { act -> RingFace(act, collection, images, artwork) },
                card = { act, modifier -> CarouselCard(act.name, null, modifier) },
                onOpen = ::open,
                onMenu = null,
                round = true,
            )
        }

        val sortName = stringResource(R.string.Viz_ArtistsSort)
        // The orders' names, read here because the menu is built in the key's click.
        val orderNames = ArtistOrdering.entries.associateWith { stringResource(orderLabel(it)) }
        val underTools = { if (shown.isEmpty()) FocusRequester.Default else ring }
        WallFind(
            state = search,
            results = results,
            keyOf = { it.name },
            backdrop = backdrop,
            mini = mini,
            keys = 1,
            keysDown = underTools,
            focusWall = { focusRing() },
            onOpen = ::open,
            row = { act ->
                FindRow(
                    picture = { ArtistPicture(act, collection, images, artwork, FIND_PICTURE, letter = 30.ts, glyph = 28.ts) },
                    title = act.name,
                    explicit = false,
                    line = albumCount(act.own.size),
                )
            },
            noMatch = R.string.Artists_NoMatch,
        ) { open ->
            ToolBox {
                ToolKey(
                    onClick = {
                        menu.open(
                            title = "",
                            // The order in force wears the tick, as on the desktop (ArtistsSort_Click).
                            choices = ArtistOrdering.entries.map { o ->
                                MenuTick(orderNames.getValue(o), ticked = o == state.artistOrder) {
                                    if (state.artistOrder != o) state.openedArtist = null
                                    state.artistOrder = o
                                }
                            },
                            returnTo = orderKey,
                        )
                    },
                    modifier = Modifier
                        .focusRequester(orderKey)
                        .focusProperties { canFocus = !open; down = underTools() }
                        .semantics { contentDescription = sortName },
                ) { Glyph(Fa.SORT, TOOL_GLYPH, Ink.Key) }
            }
        }
    }

    RowMenu(menu)

    // Nothing is focused when a screen opens, and the first arrow press would be spent finding something. The
    // carousel is composed when it is first measured, which can be after this starts. With the search open, the
    // search gives the focus out itself ([WallFind]).
    LaunchedEffect(Unit) {
        if (search.open) return@LaunchedEffect
        for (attempt in 1..FOCUS_TRIES) {
            if (runCatching { ring.requestFocus() }.getOrDefault(false)) break
            withFrameNanos { }
        }
    }
}

/** One act's picture on the carousel: their initial (the people glyph for the compilations shelf) in [STAND_IN],
 * centred on the carousel's ground, and their photograph over it once it is in, cut to the circle by the
 * carousel. */
@Composable
private fun BoxScope.RingFace(act: ArtistWallItem, collection: Collection, images: ImageLoader, artwork: Artwork) {
    BoxWithConstraints(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
        val stand = with(LocalDensity.current) { (maxWidth * 0.36f).toSp() }
        if (ArtistCredit.isVariousArtists(act.name)) {
            Glyph(Fa.USERS, stand, STAND_IN)
        } else {
            Text(act.initial.toString(), style = ui(stand, FontWeight.SemiBold), color = STAND_IN)
        }
    }
    artistPhoto(act, collection, artwork)?.let { CoverImage(it, images, ContentScale.Crop, Modifier.matchParentSize(), onShown = {}) }
}

/**
 * The acts of [shown] whose name holds every word of [query], in the order of [shown], at most [most]. Names
 * and words are compared as the artists search compares them ([ArtistWall.searchKey]: case, accents and everything
 * but letters and digits folded away). [keys] gives every act's name so folded, in the order of [shown].
 */
internal fun actsMatching(shown: List<ArtistWallItem>, keys: () -> List<String>, query: String, most: Int = FIND_MOST): List<ArtistWallItem> {
    val words = query.split(' ', '\t').map(ArtistWall::searchKey).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    val folded = keys()
    val found = ArrayList<ArtistWallItem>()
    for (i in shown.indices) {
        if (words.all { it in folded[i] }) {
            found += shown[i]
            if (found.size == most) break
        }
    }
    return found
}

/** Where a carousel of acts stands after they are read again: on the act that was in front at [front] in [before]
 * (counted without end), found in [now] by name, or on the first act when they are gone. */
private fun keptAct(before: List<ArtistWallItem>, front: Int, now: List<ArtistWallItem>): Int {
    if (before.isEmpty()) return 0
    val name = before[((front % before.size) + before.size) % before.size].name
    return now.indexOfFirst { it.name == name }.coerceAtLeast(0)
}

/** How many acts the carousel's search lists at most. */
private const val FIND_MOST = 50

/** How long the typing in the grid's search field stands before the grid is narrowed: the desktop's. */
private const val SEARCH_SETTLE_MS = 220L

/** The letters of the list in name order and where each begins. [starts] holds, for each of [letters], the place in
 * the list of the first act filed under it. */
private class LadderLetters(val letters: List<Char>, val starts: List<Int>) {
    /** The letter the act at [index] files under, as a place in [letters]: the last letter that begins at or before it. */
    fun letterAt(index: Int): Int = starts.indexOfLast { it <= index }.coerceAtLeast(0)

    companion object {
        val NONE = LadderLetters(emptyList(), emptyList())

        /** Each letter once, A to Z and then '#' (every name that starts with a digit, a symbol or a letter outside
         * A to Z), each pointing at the first act the list files under it ([ArtistWallItem.initial]). The list is
         * already in that order ([ArtistSort]); the letters are put in it here as well, so the ladder reads in
         * alphabetical order whatever order it is handed. */
        fun of(shown: List<ArtistWallItem>): LadderLetters {
            val first = LinkedHashMap<Char, Int>()
            shown.forEachIndexed { i, artist -> first.putIfAbsent(artist.initial, i) }
            val letters = first.keys.sortedWith(compareBy<Char> { it == '#' }.thenBy { it })
            return LadderLetters(letters, letters.map { first.getValue(it) })
        }
    }
}

/**
 * The alphabet down the right edge: a dark pill holding
 * [letters], [LADDER_NARROW] wide with letters at [LADDER_TEXT]; while [active] it grows to [LADDER_WIDE], its letters
 * to [LADDER_TEXT_LIT], and the letter in hand ([current]) is lit on a white disc. It scrolls itself so the letter in
 * hand stays in view, which it needs once grown. The keys are the caller's; this only draws.
 */
@Composable
private fun AlphabetLadder(letters: List<Char>, current: Int, active: Boolean, modifier: Modifier) {
    val wide by animateDpAsState(if (active) LADDER_WIDE else LADDER_NARROW, tween(GROW_MS), label = "ladder")
    val grow by animateFloatAsState(if (active) 1f else 0f, tween(GROW_MS), label = "ladder letters")
    val list = rememberLazyListState()
    val density = LocalDensity.current
    LaunchedEffect(current, active) {
        // The letter in hand, about the middle of the ladder: scrolled to with a third of the ladder above it.
        val above = with(density) { (list.layoutInfo.viewportSize.height / 3f).toInt() }
        list.animateScrollToItem(current.coerceIn(0, (letters.size - 1).coerceAtLeast(0)), -above)
    }
    val shape = RoundedCornerShape(wide / 2)
    Box(modifier.width(wide).background(if (active) LADDER_FILL_LIT else LADDER_FILL, shape)) {
        LazyColumn(
            state = list,
            userScrollEnabled = false,
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(vertical = 8.s),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(letters.size) { i ->
                val c = letters[i]
                val lit = active && i == current
                val size = LADDER_TEXT.value + (LADDER_TEXT_LIT.value - LADDER_TEXT.value) * grow
                Box(
                    Modifier
                        .padding(vertical = (2f + 4f * grow).dp)
                        .size((size * 1.7f).dp)
                        .background(if (lit) Color.White else Color.Transparent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        c.toString(),
                        style = ui(size.sp, if (lit || active) FontWeight.SemiBold else FontWeight.Normal),
                        color = when {
                            lit -> LADDER_LIT_INK
                            active -> Ink.Words
                            else -> Ink.Dim
                        },
                    )
                }
            }
        }
    }
}

/** The ladder at rest and in hand: its width and its letters' size. */
private val LADDER_NARROW = 30.s
private val LADDER_WIDE = 56.s
private val LADDER_TEXT = 14.ts
private val LADDER_TEXT_LIT = 22.ts

/** The ladder's pill: a dark smoke at rest, darker in hand so its letters read over the cards it grows across. */
private val LADDER_FILL = Color(0x33000000)
private val LADDER_FILL_LIT = Color(0x99000000)

/** The letter in hand, dark on its white disc. */
private val LADDER_LIT_INK = Color(0xFF111111)

/** How many artists stand in a row: the album wall's [WALL_COLUMNS]. */
const val ARTIST_COLUMNS = WALL_COLUMNS

/** How many frames the list asks for its card's focus before it leaves it. */
private const val FOCUS_TRIES = 20

private fun orderLabel(order: ArtistOrdering): Int = when (order) {
    ArtistOrdering.Name -> R.string.ArtistSort_Name
    ArtistOrdering.Albums -> R.string.ArtistSort_Albums
    ArtistOrdering.Tracks -> R.string.ArtistSort_Tracks
    ArtistOrdering.Added -> R.string.ArtistSort_Added
}

/**
 * One act as a card: their photograph in a circle on [Ink.Well], their first letter there until it arrives
 * (the people glyph for the compilations shelf, which has no photograph), then the name ([CARD_TITLE_TEXT]
 * SemiBold) centred under it, with no count. The photograph is [artistPhoto].
 */
@Composable
fun FaceCard(
    artist: ArtistWallItem,
    collection: Collection,
    images: ImageLoader,
    artwork: Artwork,
    onClick: () -> Unit,
    modifier: Modifier,
    onEdge: (Int) -> Unit = {},
) {
    val photo = artistPhoto(artist, collection, artwork)
    val context = LocalContext.current
    val density = LocalDensity.current
    CardButton(onClick = onClick, modifier = modifier.semantics { contentDescription = artist.name }) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape).background(Ink.Well), contentAlignment = Alignment.Center) {
                val stand = with(density) { (maxWidth * 0.36f).toSp() }
                if (ArtistCredit.isVariousArtists(artist.name)) {
                    Glyph(Fa.USERS, stand, STAND_IN)
                } else {
                    Text(artist.initial.toString(), style = ui(stand, FontWeight.SemiBold), color = STAND_IN)
                }
                val edge = with(density) { maxWidth.roundToPx() }
                SideEffect { onEdge(edge) }
                if (photo != null) {
                    // The request the wall decodes ahead with ([FacesAhead]), so a photograph decoded there is found
                    // in memory and drawn whole from the card's first frame.
                    CoverImage(remember(photo, edge) { aheadRequest(context, photo, edge, edge) }, images, ContentScale.Crop, Modifier.fillMaxSize(), onShown = {})
                }
            }
            Text(artist.name, style = ui(CARD_TITLE_TEXT, FontWeight.SemiBold), color = Ink.Card, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 7.px).heightIn(min = 22.s))
        }
    }
}

/**
 * The artist wall's decode ahead, as the album carousel's ([AlbumCarousel]): once the wall has come to rest for
 * [AHEAD_SETTLE_MS], the photographs of the [FACES_AHEAD_ROWS] rows past the last one on screen, and of the row
 * before the first, are asked for and decoded into memory at the size a card draws them ([edge]), nearest first.
 * A card scrolled to then draws its photograph whole from its first frame, rather than its letter and then a fade.
 *
 * Moving on cancels the decodes not yet done, as [DecodeAhead] does, so a long scroll never queues covers ahead of
 * the ones on screen. The asks for a photograph's address ([Artwork.of]) are not cancelled: a card on screen may be
 * waiting on the same ask, and it would be told there is no photograph. At most [FACES_ASKING] are out at once.
 */
@OptIn(FlowPreview::class)
@Composable
private fun FacesAhead(grid: LazyGridState, shown: List<ArtistWallItem>, edge: Int, collection: Collection, images: ImageLoader, artwork: Artwork) {
    val context = LocalContext.current
    val list by rememberUpdatedState(shown)
    LaunchedEffect(images, edge) {
        if (edge <= 0) return@LaunchedEffect
        val asking = Semaphore(FACES_ASKING)
        var decoding: Job? = null
        try {
            snapshotFlow {
                val seen = grid.layoutInfo.visibleItemsInfo
                if (seen.isEmpty()) -1 to -1 else seen.first().index to seen.last().index
            }
                .debounce(AHEAD_SETTLE_MS)
                .distinctUntilChanged()
                .collect { (top, last) ->
                    decoding?.cancel()
                    if (last < 0) return@collect
                    val acts = list
                    val wanted = ((last + 1)..(last + FACES_AHEAD_ROWS * ARTIST_COLUMNS)) + ((top - 1) downTo (top - ARTIST_COLUMNS))
                    decoding = launch {
                        val pending = ArrayList<Disposable>()
                        try {
                            wanted.mapNotNull { acts.getOrNull(it) }
                                .filterNot { ArtistCredit.isVariousArtists(it.name) }
                                .map { act ->
                                    async {
                                        val photo = artwork.peek(act.name).photo() ?: asking.withPermit {
                                            val album = act.own.firstNotNullOfOrNull { key -> collection.album(key)?.album?.takeIf { it.isNotBlank() } }.orEmpty()
                                            withContext(NonCancellable) { artwork.of(act.name, album) }.photo()
                                        }
                                        photo?.let { pending += images.enqueue(aheadRequest(context, it, edge, edge)) }
                                    }
                                }
                                .awaitAll()
                            awaitCancellation()
                        } finally {
                            pending.forEach { it.dispose() }
                        }
                    }
                }
        } finally {
            decoding?.cancel()
        }
    }
}

/** An act's photograph from what [Artwork] answered: the first square picture, else the first wide one. */
private fun ArtistArtwork?.photo(): String? = this?.thumbs?.firstOrNull() ?: this?.backgrounds?.firstOrNull()

/** How many rows past the last one on screen the wall decodes ahead, and how many photograph asks may be out. */
private const val FACES_AHEAD_ROWS = 3
private const val FACES_ASKING = 4

/** The stand-in letter and glyph: `#8CFFFFFF`, as the desktop's. */
private val STAND_IN = Color(0x8CFFFFFF)

/**
 * An act's photograph: the first square picture the rpm API has of them, else their first wide one, asked
 * through [Artwork] (one ask per artist for the life of the app, a failed ask asked again next time). Null
 * until it answers, for the compilations shelf, and where there is none. The album named with the ask is
 * one of their own records, which tells two acts of one name apart.
 *
 * An answer [Artwork] already holds is the first value ([Artwork.peek]), so a card composed again shows the
 * photograph from its first frame rather than the first letter for a frame.
 */
@Composable
fun artistPhoto(artist: ArtistWallItem, collection: Collection, artwork: Artwork): String? {
    val known = remember(artist.name) { artwork.peek(artist.name)?.let { it.thumbs.firstOrNull() ?: it.backgrounds.firstOrNull() } }
    val photo by produceState(known, artist.name) {
        if (ArtistCredit.isVariousArtists(artist.name)) return@produceState
        val album = artist.own.firstNotNullOfOrNull { key -> collection.album(key)?.album?.takeIf { it.isNotBlank() } }.orEmpty()
        val art = artwork.of(artist.name, album)
        value = art?.thumbs?.firstOrNull() ?: art?.backgrounds?.firstOrNull()
    }
    return photo
}
