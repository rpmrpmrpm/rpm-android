package com.rpm.player.phone.library

import com.rpm.player.phone.design.PullItem
import com.rpm.player.phone.design.PullDownMenu
import com.rpm.player.core.cloud.Review
import androidx.compose.ui.geometry.Rect
import com.rpm.player.core.library.AlbumTitle
import androidx.compose.ui.text.font.FontWeight
import com.rpm.player.phone.ui.Halo
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import coil3.request.SuccessResult
import coil3.request.ImageRequest
import androidx.compose.ui.platform.LocalContext
import coil3.request.allowHardware
import coil3.size.Scale
import coil3.toBitmap
import com.rpm.player.core.library.AlbumCredits
import com.rpm.player.core.library.DiscArt
import com.rpm.player.phone.ui.RecordDisc
import com.rpm.player.phone.ui.LocalDiscStandIn
import com.rpm.player.phone.ui.ScannedDisc
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.rpm.player.phone.design.GlassKey
import com.rpm.player.phone.ui.rememberLead
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.layout.Layout
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.rpm.player.phone.design.isSquare
import com.rpm.player.phone.shell.rememberSideLayout
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import com.rpm.player.core.R
import com.rpm.player.core.cloud.CloudTrack
import com.rpm.player.core.library.AlbumLine
import com.rpm.player.core.library.AlbumLines
import com.rpm.player.core.library.CloudAlbum
import com.rpm.player.core.library.isExplicit
import com.rpm.player.phone.design.ExplicitMark
import com.rpm.player.phone.design.MarkedTitle
import com.rpm.player.core.library.SongLevel
import com.rpm.player.core.library.Cover
import com.rpm.player.phone.design.BackKey
import com.rpm.player.phone.design.HoldsPageColour
import com.rpm.player.phone.design.PageColour
import com.rpm.player.phone.design.rememberColourPage
import com.rpm.player.phone.design.rememberGlassColour
import com.rpm.player.phone.design.GlassButton
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.Weight
import com.rpm.player.phone.design.backdropSource
import com.rpm.player.phone.design.display
import com.rpm.player.phone.design.displayBold
import com.rpm.player.phone.design.dissolvesAtTop
import com.rpm.player.phone.design.OverChrome
import com.rpm.player.phone.design.icon
import com.rpm.player.phone.design.iconOutline
import com.rpm.player.phone.design.kicker
import com.rpm.player.phone.design.rememberBackdrop
import com.rpm.player.phone.design.scrolled
import com.rpm.player.phone.downloads.DownloadButton
import com.rpm.player.phone.downloads.DownloadKey
import com.rpm.player.phone.downloads.MARK_EDGE
import com.rpm.player.phone.downloads.MARK_GAP
import com.rpm.player.phone.downloads.MARK_ROOM
import com.rpm.player.phone.downloads.RowDownloadMark
import com.rpm.player.phone.downloads.RowMarkSlot
import com.rpm.player.phone.ui.ArtGround
import com.rpm.player.phone.home.AlbumRow
import com.rpm.player.phone.design.system
import com.rpm.player.core.library.ArtistWallItem
import com.rpm.player.core.library.AudioFormat
import com.rpm.player.core.library.Collection
import com.rpm.player.core.library.SimilarAlbums
import com.rpm.player.core.papers.AlbumSubject
import com.rpm.player.core.papers.Dossiers
import com.rpm.player.core.papers.EncyclopediaArticle
import androidx.compose.foundation.border
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import com.rpm.player.phone.design.ScrollsToTop
import com.rpm.player.phone.ui.CoverCorner

/** The row at the top of a page with no header, where its back key floats (`RPMLayout.backRow` on iPhone). */
internal val BACK_ROW = 44.dp

/** The share of the page's width that the cover takes. This keeps the title and the keys above the fold. */
internal const val COVER_FRACTION = 0.62f

/** On a square screen ([isSquare]), the share of the page's width that the record's or the list's column takes; the
 *  songs have the rest. The record page and the list page use the same share, so the two look alike. */
internal const val SQUARE_LEFT = 0.46f

/** On a square screen, the height the record's column needs besides the sleeve, from the top of the sleeve's row to
 *  under the keys: the space above the sleeve, a one-line title, the artist, the facts, the format, the keys and a
 *  margin under them. Measured on the Titan. A two-line title pushes the keys down by a line. */
private val SQUARE_UNDER_SLEEVE = 236.dp

/** On a square screen, the sleeve's or the list picture's smallest edge, however little height the page has. */
internal val SQUARE_SLEEVE_LEAST = 120.dp

/** On a phone on its side, the sleeve's smallest edge. */
private val BESIDE_LEAST = 88.dp

/** On a phone on its side, the share of the page's width that the left column takes: the sleeve, the keys beside it
 *  and the text under them. The songs or the stations have the rest. */
private const val RECORD_BESIDE_LEFT = 0.49f

/** On a phone on its side, how far the sleeve stands in from the column's margin: past the back key (40 dp) and a gap. */
private val BESIDE_SLEEVE_START = 56.dp

/** On a phone on its side, the room the keys take at the end of the record's column, the gap before them included. */
private val BESIDE_KEYS_ROOM = SIDE_KEY_WIDTH + 22.dp

/** On a phone on its side, the record column's margin at its end, next to the songs. */
private val BESIDE_END = 8.dp

/** The top of the back key in its row under the status bar: the key is 40 dp ([GlassKey]), centred in [BACK_ROW]. */
private val BACK_KEY_INSET = (BACK_ROW - 40.dp) / 2

/** On a phone on its side, the width of the left column of a page [wide] wide ([BesideColumn]). */
internal fun besideColumn(wide: Dp): Dp = wide * RECORD_BESIDE_LEFT

/** On a phone on its side, the sleeve's edge in a left column [left] wide: the width that the back key and the keys
 *  leave it. Never so small that the sleeve stops being the picture. */
internal fun besideSleeve(left: Dp): Dp =
    (left - 20.dp - BESIDE_SLEEVE_START - BESIDE_END - BESIDE_KEYS_ROOM).coerceAtLeast(BESIDE_LEAST)

/**
 * Where a header stands on a phone on its side ([BesideColumn]).
 *
 * @param sleeveTop where the sleeve starts: level with the top of the back key.
 * @param band the height from [sleeveTop] to the foot of the screen, which the keys stand in the middle of.
 * @param clear the height from [sleeveTop] to the top of the mini player, which the keys stay above.
 */
internal class SideBand(val sleeveTop: Dp, val band: Dp, val clear: Dp) {
    companion object {
        /** The band of a page [high] tall, whose back key's row ends at [top], with [bottomRoom] under the chrome. */
        fun of(top: Dp, high: Dp, bottomRoom: Dp): SideBand {
            val sleeveTop = top - BACK_ROW + BACK_KEY_INSET
            return SideBand(sleeveTop, high - sleeveTop, high - sleeveTop - bottomRoom)
        }
    }
}

/**
 * One record. It matches the iPhone's `AlbumPage` (RPMUI/AlbumPage.swift). The page uses its own background:
 * the cover, blurred until it is not recognisable. So each record's page has its own colours. The header holds
 * the cover, the title, the artist, how much record there is, and the keys. Under it are the songs. The song
 * that is playing is marked in the margin.
 *
 * Under the songs are the records on the same shelf to play next (Similar albums), and the reviews wall: what
 * everybody else made of the record, with the reader's own stars and review. The header carries the wall's average
 * once it has answered, the record's format, and what Wikipedia says about it. The artist line opens the artist's
 * page; on a record two acts made, it opens a menu with both. A record its owner marked classical lists its works
 * with their movements under them.
 *
 * A song's long press opens the song menu ([LocalSongMenu]), and a song swipes as on iPhone ([SongSwipe]).
 *
 * @param playing the id of the track playing, which the mark in the margin follows.
 * @param onPlay plays the record from the song at that index: a tap on a row.
 * @param artists the artist pages the artist line opens, in credit order. Empty leaves the line as plain text.
 * @param classical whether the shelf's owner marked the record classical. No default: a record is classical
 * because somebody said so.
 * @param wall the record's reviews, or null where there is no wall to show.
 * @param me the signed-in account, whose own review takes no votes.
 * @param onPlayAll the Play key: the whole record, from the top. A key and a row differ in what "Play now, keep
 * queue" adds when the queue was changed: the whole record for the key, the one song for a row.
 * @param marked whether the record is a favourite. The mark on the **record**, which is not a mark on its songs.
 * @param onMark puts the mark on the record or takes it off, or null where the page shows no heart.
 * @param download the download key, or null where there is none to offer: a borrowed shelf.
 * @param canPlay whether a song can be played now. Offline, a song with no copy on the phone is shown and not offered,
 * and with none at all the play and shuffle keys are dimmed.
 * @param readCredits reads the record's copyright line and label, drawn under the songs ([CreditsLines]). It answers
 * null where they cannot be read: a borrowed shelf, or a failed read.
 */
@Composable
fun AlbumPage(
    album: CloudAlbum,
    cover: Cover?,
    images: ImageLoader,
    playing: String?,
    bottomRoom: Dp,
    onPlay: (Int) -> Unit,
    onShuffle: () -> Unit,
    onBack: () -> Unit,
    collection: Collection,
    dossiers: Dossiers,
    artists: List<ArtistWallItem>,
    onArtist: (ArtistWallItem) -> Unit,
    onOpenAlbum: (CloudAlbum) -> Unit,
    classical: Boolean,
    wall: ReviewWall?,
    me: String?,
    readCredits: suspend (CloudAlbum) -> AlbumCredits?,
    onPlayAll: () -> Unit = { onPlay(0) },
    marked: Boolean = false,
    onMark: ((Boolean) -> Unit)? = null,
    download: DownloadKey? = null,
    canPlay: (CloudTrack) -> Boolean = { true },
    onPerson: (String) -> Unit = {},
) {
    // The glass takes the main colour of the sleeve while the record is on screen ([PageColour]). Back lets go of it
    // first, so the glass changes as the page slides away and not after it has gone.
    val colourPage = rememberColourPage()
    HoldsPageColour(rememberGlassColour(cover, images), colourPage)
    val goBack = {
        PageColour.release(colourPage)
        onBack()
    }
    BackHandler(onBack = goBack)
    val page = rememberBackdrop()
    val list = rememberLazyListState()
    ScrollsToTop(list)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val top = WindowInsets.statusBars.asPaddingValues(density).calculateTopPadding() + BACK_ROW
    val lines = remember(album, classical) { AlbumLines.of(album.tracks, classical) }
    // What Wikipedia says about the record. A record opened before has its text on the first frame.
    val subject = remember(album.key) { AlbumSubject(album.artist, album.album, album.tracks.size) }
    var article by remember(subject) { mutableStateOf(dossiers.cached(subject)?.article) }
    LaunchedEffect(subject) { dossiers.read(subject) {}?.let { article = it.article } }
    var writing by remember(album.key) { mutableStateOf(false) }
    // The review whose corner menu is open, and where its key is; then the review being reported.
    var reviewMenu by remember(album.key) { mutableStateOf<Pair<Review, Rect>?>(null) }
    var reportingReview by remember(album.key) { mutableStateOf<Review?>(null) }
    // The Similar albums row, worked out off the main thread: it walks every track on the shelf. It is worked out
    // again for another record or a shelf with records added or gone, and kept with the record it was made for.
    val shelf = collection.albums
    val context = LocalContext.current
    val similarEdge = with(density) { SIMILAR_ART.roundToPx() }
    val similar by produceState<Pair<String, List<CloudAlbum>>?>(null, album.key, shelf.size) {
        val row = withContext(Dispatchers.Default) { SimilarAlbums.row(album, shelf) }
        value = album.key to row
        // **Their sleeves are read now, not when the row is scrolled to.** The row is at the foot of the page, and a
        // lazy list builds its tiles only when they come on screen. A tile starts from the sleeve the image loader holds
        // in memory, and a sleeve that is only on disk or on the network would pop in under the reader's eyes. The
        // request is the one the tile makes (`rememberPicture` at the row's edge, cropped to fill), so the tile finds it.
        // The row holds nine records at most, so this is a few small reads.
        for (record in row) {
            val sleeve = collection.cover(record) ?: continue
            images.execute(ImageRequest.Builder(context).data(sleeve).size(similarEdge, similarEdge).scale(Scale.FILL).build())
        }
    }
    // The record's copyright line and label, and the record they were read for: a page handed another record does not
    // show the last one's lines while it reads the new ones.
    val credits by produceState<Pair<String, AlbumCredits>?>(null, album.key) {
        readCredits(album)?.let { value = album.key to it }
    }
    // The wall is read when the page opens, not when it is scrolled to: a wall that appears only when looked for
    // is not found.
    if (wall != null) LaunchedEffect(wall) { wall.read() }

    // Everything under the header, in reading order: the songs, the copyright lines, Similar albums, the reviews wall
    // and room for the tab bar. The same rows on a tall page and on a square one, so the two cannot drift apart.
    val rows: LazyListScope.() -> Unit = {
                items(lines, key = { it.key }, contentType = { it::class }) { line ->
                    when (line) {
                        is AlbumLine.Disc -> DiscHeading(line.number)
                        is AlbumLine.Work -> WorkHeading(line)
                        is AlbumLine.Song -> SongSwipe(line.track) { SongRow(line, playing = line.track.rpmId == playing, enabled = canPlay(line.track), download = download) { onPlay(line.index) } }
                    }
                }
                credits?.takeIf { it.first == album.key && !it.second.isEmpty }?.let { (_, read) ->
                    item(key = "credits") { CreditsLines(read.lines, Modifier.animateItem(fadeInSpec = tween(CREDITS_FADE_MS), fadeOutSpec = null, placementSpec = null)) }
                }
                similar?.takeIf { it.first == album.key && it.second.isNotEmpty() }?.let { (_, row) ->
                    item(key = "similar") {
                        Box(Modifier.padding(top = 28.dp)) {
                            AlbumRow(stringResource(R.string.Album_SimilarAlbums), row, collection, images, onOpenAlbum)
                        }
                    }
                }
                if (wall != null) {
                    reviewsWall(
                        wall,
                        me,
                        onRate = { stars -> scope.launch { wall.write(stars, wall.mine?.body.orEmpty()) } },
                        onWrite = { writing = true },
                        onSort = { order -> scope.launch { wall.sorted(order) } },
                        onVote = { review, value -> scope.launch { wall.vote(review, value) } },
                        onMore = { scope.launch { wall.more() } },
                        onAuthor = { onPerson(it.userId) },
                        onMenu = { review, at -> reviewMenu = review to at },
                    )
                }
                item(key = "foot") { Spacer(Modifier.height(40.dp + bottomRoom)) }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth
        val high = maxHeight
        val square = isSquare(wide, high)
        // The height left for the sleeve on a square page, once the title, the facts and the keys under it have their
        // room above the mini player and the tab bar.
        val overKeys = high - top - bottomRoom - SQUARE_UNDER_SLEEVE
        // A phone on its side is too short for the sleeve over its words, so the sleeve stands beside them. A square
        // screen such as the Titan's keeps the sleeve over them.
        val beside = square && rememberSideLayout()
        // The cover's colour leads the ground, with the cover faint over it, as on the artist page ([rememberLead]).
        val led = rememberLead(cover, images)
        val header: @Composable (Dp) -> Unit = { edge ->
            val rating = wall?.takeIf { it.ratingCount > 0 }?.let { it.average to it.ratingCount }
            if (beside) {
                BesideHeader(
                    album, cover, collection.disc(album), images, edge,
                    side = SideBand.of(top, high, bottomRoom),
                    onPlayAll = onPlayAll,
                    onShuffle = onShuffle,
                    artists = artists,
                    onArtist = onArtist,
                    rating = rating,
                    article = article,
                    download = download,
                    anyPlayable = album.tracks.any(canPlay),
                )
            } else {
                Header(
                    album, cover, collection.disc(album), images, edge, top, onPlayAll, onShuffle,
                    artists = artists,
                    onArtist = onArtist,
                    rating = rating,
                    article = article,
                    download = download,
                    anyPlayable = album.tracks.any(canPlay),
                    keysFirst = square,
                )
            }
        }
        Box(Modifier.fillMaxSize().backdropSource(page)) {
            ArtGround(led?.first, images, lead = led?.second)
            if (square) {
                // **A square screen shows the record beside its songs**, as the Android TV app does: the sleeve, the
                // facts, the keys and the text about the record in a column on the left, the songs and what follows
                // them on the right. Each side scrolls on its own, and both start level under the back key.
                val side = rememberScrollState()
                ScrollsToTop(side)
                val left = if (beside) besideColumn(wide) else wide * SQUARE_LEFT
                // The sleeve takes what is left of the page's height, so the keys are on screen before the column is
                // scrolled. Never wider than the column, and never so small that the sleeve stops being the picture.
                // On a phone on its side the keys are beside the sleeve, and it takes the width the back key and the
                // keys leave it.
                val edge = if (beside) {
                    besideSleeve(left)
                } else {
                    overKeys.coerceIn(SQUARE_SLEEVE_LEAST, left - 40.dp)
                }
                Row(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .width(left)
                            .fillMaxHeight()
                            .dissolvesAtTop(top) { side.value.toFloat() }
                            .verticalScroll(side),
                    ) {
                        header(edge)
                        Spacer(Modifier.height(bottomRoom))
                    }
                    LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxHeight().dissolvesAtTop(top) { list.scrolled() }) {
                        item(key = "top") { Spacer(Modifier.height(top)) }
                        rows()
                    }
                }
            } else {
                // The list scrolls up behind the status bar. Content that scrolls up there fades into the background.
                LazyColumn(state = list, modifier = Modifier.fillMaxSize().dissolvesAtTop(top) { list.scrolled() }) {
                    item(key = "header") { header((wide.value * COVER_FRACTION).coerceIn(160f, 360f).roundToInt().dp) }
                    rows()
                }
            }
        }
        // The back key floats over the page. It does not scroll with the page. It sits in the row kept free under the
        // status bar.
        Box(Modifier.padding(top = top - BACK_ROW).height(BACK_ROW).padding(start = 20.dp), contentAlignment = Alignment.Center) {
            BackKey(page, goBack)
        }
        // The mark on the record, across from the back key and in the same glass. It goes to the shared wall, so a
        // record loved on the phone is loved on the computer.
        onMark?.let { mark ->
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = top - BACK_ROW).height(BACK_ROW).padding(end = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                val label = stringResource(if (marked) R.string.Album_UnsetFavorite else R.string.Album_SetFavorite)
                GlassKey(page, { mark(!marked) }, Modifier.semantics { contentDescription = label }) {
                    BasicText(Glyph.heart, style = (if (marked) icon(15f) else iconOutline(15f)).copy(color = Ink.white(0xE6)))
                }
            }
        }
        reviewMenu?.let { (review, at) ->
            val item = PullItem(stringResource(R.string.Album_ReportReview)) { reportingReview = review }
            OverChrome { PullDownMenu(page, at, listOf(item), onDismiss = { reviewMenu = null }) }
        }
        reportingReview?.let { review ->
            if (wall != null) OverChrome {
                ReportSheet(
                    stringResource(R.string.Report_WhyPost),
                    page,
                    bottomRoom,
                    onSend = { reason, note -> wall.report(review, reason, note) },
                    onClose = { reportingReview = null },
                )
            }
        }
        // The review sheet covers the tab bar and the mini player, as the iPhone's does.
        if (writing && wall != null) OverChrome {
            WriteReviewSheet(
                album.album,
                wall.myStars,
                wall.mine?.body.orEmpty(),
                page,
                bottomRoom,
                onSave = { stars, words -> wall.write(stars, words) },
                onDelete = if (wall.mine == null) null else ({ wall.deleteMine() }),
                onClose = { writing = false },
            )
        }
    }
}

@Composable
private fun Header(
    album: CloudAlbum,
    cover: Cover?,
    disc: DiscArt?,
    images: ImageLoader,
    edge: Dp,
    top: Dp,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    artists: List<ArtistWallItem>,
    onArtist: (ArtistWallItem) -> Unit,
    rating: Pair<Double, Int>?,
    article: EncyclopediaArticle?,
    download: DownloadKey?,
    anyPlayable: Boolean,
    keysFirst: Boolean,
) {
    Column(
        // The space under the keys sets the track list apart from the header.
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 30.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(top))
        CaseAndDisc(album, cover, disc, images, edge)
        RecordWords(album, artists, onArtist, Modifier.padding(top = 10.dp))
        RecordFacts(album, rating)
        // The text and the keys in a column of their own, so the text brings the space above it with it when it arrives
        // late ([ArrivingAbout]): in the header's own spacing, that space would appear in one step.
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            // Above the keys on a tall page, so it is read before the record is played. The space above it and under it
            // are the same. **Under them on a square page**, as on the Android TV: the column there is short, and the
            // keys must be on screen before it is scrolled.
            val about: @Composable () -> Unit = {
                ArrivingAbout(article) {
                    CentredAboutText(it, Modifier.padding(top = if (keysFirst) 18.dp else 6.dp, bottom = 12.dp), lead = stringResource(R.string.TrackInfo_AboutAlbum), capitalKeys = true)
                }
            }
            if (!keysFirst) about()
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(KEYS_APART, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayKeys(onShuffle, onPlayAll, download, anyPlayable)
            }
            if (keysFirst) about()
        }
        UnorderedNote(album)
    }
}

/**
 * A header on a phone on its side, where the page is too short for the sleeve over its words and the keys. The record's
 * page, a list's page and a station group's page all use it. The sleeve starts at the top, beside the back key and level
 * with it, with the words centred under it ([sleeve], a column [edge] wide). The keys ([keys]) stand one above the other
 * at the end of the column, in the middle of the page's height ([SleeveBesideKeys]). What follows them ([under]), such as
 * the text about the record, comes under them all, as wide as the column.
 */
@Composable
internal fun BesideColumn(
    side: SideBand,
    edge: Dp,
    sleeve: @Composable ColumnScope.() -> Unit,
    keys: @Composable ColumnScope.() -> Unit,
    under: @Composable ColumnScope.() -> Unit,
) {
    Column(
        // The space under the text sets what follows apart from the header, as in [Header].
        Modifier.fillMaxWidth().padding(start = 20.dp, end = BESIDE_END, top = side.sleeveTop, bottom = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SleeveBesideKeys(side.band, side.clear, Modifier.padding(start = BESIDE_SLEEVE_START)) {
            Column(
                Modifier.width(edge),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = sleeve,
            )
            Column(verticalArrangement = Arrangement.spacedBy(KEYS_APART), horizontalAlignment = Alignment.CenterHorizontally, content = keys)
        }
        under()
    }
}

/** The record's header on a phone on its side ([BesideColumn]): the sleeve, its words and facts, the keys, and the text
 *  about the record. */
@Composable
private fun BesideHeader(
    album: CloudAlbum,
    cover: Cover?,
    disc: DiscArt?,
    images: ImageLoader,
    edge: Dp,
    side: SideBand,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    artists: List<ArtistWallItem>,
    onArtist: (ArtistWallItem) -> Unit,
    rating: Pair<Double, Int>?,
    article: EncyclopediaArticle?,
    download: DownloadKey?,
    anyPlayable: Boolean,
) {
    BesideColumn(
        side,
        edge,
        sleeve = {
            CaseAndDisc(album, cover, disc, images, edge)
            RecordWords(album, artists, onArtist)
            RecordFacts(album, rating)
        },
        keys = { PlayKeys(onShuffle, onPlayAll, download, anyPlayable) },
    ) {
        ArrivingAbout(article) {
            CentredAboutText(it, Modifier.padding(top = 12.dp, bottom = 12.dp), lead = stringResource(R.string.TrackInfo_AboutAlbum), capitalKeys = true)
        }
        UnorderedNote(album)
    }
}

/**
 * The sleeve with its words, the first thing in [content], and the keys, the second, at the end of the row. The keys
 * stand in the middle of [band], the height down to the foot of the screen, so they do not move when the mini player
 * comes or goes. They rise only to stay above [clear], the top of the mini player, and never go above the top of the
 * sleeve or under the foot of its words.
 */
@Composable
private fun SleeveBesideKeys(band: Dp, clear: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val sleeve = measurables[0].measure(loose)
        val keys = measurables[1].measure(loose)
        val high = maxOf(sleeve.height, keys.height)
        val keysAt = (band.roundToPx() / 2 - keys.height / 2)
            .coerceAtMost(clear.roundToPx() - keys.height)
            .coerceIn(0, high - keys.height)
        layout(constraints.maxWidth, high) {
            sleeve.place(0, 0)
            keys.place(constraints.maxWidth - keys.width, keysAt)
        }
    }
}

/**
 * Shuffle, Play and the download, as the artist page's keys: Play a round glass key in the middle, the two beside it
 * their marks alone. Without a download key its place is kept, so Play stays in the middle. The caller sets them in a
 * row or in a column. [play] is what Play is called for a screen reader.
 */
@Composable
internal fun PlayKeys(
    onShuffle: () -> Unit,
    onPlayAll: () -> Unit,
    download: DownloadKey?,
    anyPlayable: Boolean,
    play: String = stringResource(R.string.AlbumGrid_PlayAll),
) {
    SideKey(Glyph.shuffle, stringResource(R.string.AlbumMenu_Shuffle), onShuffle, enabled = anyPlayable)
    PlayKey(onPlayAll, play, anyPlayable)
    if (download != null) DownloadButton(download, bare = true) else Spacer(Modifier.size(SIDE_KEY_WIDTH, KEY_HEIGHT))
}

/** Play: a round glass key with the play mark, dimmed while there is nothing to play. [label] is read to a screen
 *  reader. */
@Composable
internal fun PlayKey(onClick: () -> Unit, label: String, enabled: Boolean) {
    GlassButton(
        onClick = onClick,
        modifier = Modifier.size(KEY_HEIGHT).alpha(if (enabled) 1f else 0.4f).semantics { contentDescription = label },
        weight = Weight.Primary,
        enabled = enabled,
        stretches = false,
        height = KEY_HEIGHT,
        radius = KEY_HEIGHT / 2,
        inset = 0.dp,
    ) { style ->
        // The triangle's weight is left of its middle, so it is moved right a little to look centred.
        BasicText(Glyph.play, Modifier.offset(x = 2.dp), style = icon(18f).copy(color = style.color))
    }
}

/** A note shown only while it is true: the list is then in the order the server sent, and is not the running order. */
@Composable
private fun UnorderedNote(album: CloudAlbum) {
    if (album.tracks.none { (it.tags?.trackNumber ?: 0) > 0 }) {
        BasicText(stringResource(R.string.Rpm_Album_Unordered), style = display(11f).copy(color = Ink.white(0x77)))
    }
}

/**
 * The record's name on two lines, shortened only past them, its edition ("Deluxe", "Bonus Edition") on a quieter line of
 * its own under it, as the desktop's record page shows them (AlbumTitle), and the artist, centred under the sleeve.
 */
@Composable
private fun RecordWords(album: CloudAlbum, artists: List<ArtistWallItem>, onArtist: (ArtistWallItem) -> Unit, modifier: Modifier = Modifier) {
    val align = TextAlign.Center
    Column(
        modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val title = remember(album.album) { AlbumTitle.split(album.album) }
        MarkedTitle(title.name, album.isExplicit, displayBold(24f).copy(color = Color.White, textAlign = align), maxLines = 2, edge = 18.dp)
        if (title.editions.isNotEmpty()) {
            BasicText(
                title.editions.joinToString(EDITION_GAP),
                style = display(13f).copy(color = Ink.white(0xB3), fontWeight = FontWeight.SemiBold, textAlign = align),
            )
        }
        ArtistLine(album.artist, artists, onArtist)
    }
}

/**
 * How much record there is, as a chip because it describes the record above it, and what it is made of under it,
 * quieter, because that describes the file and not the music. Then what the wall makes of the record, once rpm has
 * answered: a wall that never answers leaves no line at all.
 */
@Composable
private fun RecordFacts(album: CloudAlbum, rating: Pair<Double, Int>?) {
    val align = Alignment.CenterHorizontally
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = align) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = align) {
            val year = remember(album) { album.tracks.mapNotNull { it.tags?.year?.takeIf { y -> y > 0 } }.minOrNull() }
            val counted = count(album)
            BasicText(
                buildAnnotatedString {
                    if (year != null) {
                        withStyle(SpanStyle(color = Ink.white(0x8A))) { append(year.toString() + YEAR_GAP) }
                    }
                    append(counted)
                },
                Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(Ink.white(0x1F))
                    .padding(horizontal = 10.dp, vertical = 3.dp),
                style = display(12f).copy(color = Ink.white(0xE6)),
            )
            val mono = stringResource(R.string.Track_Mono)
            val format = remember(album, mono) { AudioFormat.of(album.tracks, mono) }
            if (format.isNotEmpty()) {
                BasicText(format, style = display(12f).copy(color = Ink.white(0x8A), fontStyle = FontStyle.Italic))
            }
        }
        if (rating != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StarRating(rating.first, 13f)
                BasicText(
                    if (rating.second == 1) stringResource(R.string.Rpm_Album_RatingsOne) else stringResource(R.string.Rpm_Album_Ratings, rating.second),
                    style = display(12f).copy(color = Ink.white(0xAA)),
                )
            }
        }
    }
}

/**
 * The record's artist. Pressing it opens their page; on a record two acts made, it opens a menu with both, in
 * credit order. With no page to open it is plain text.
 */
@Composable
private fun ArtistLine(name: String, artists: List<ArtistWallItem>, onArtist: (ArtistWallItem) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    Box {
        BasicText(
            name,
            if (artists.isEmpty()) {
                Modifier
            } else {
                Modifier.clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                    if (artists.size == 1) onArtist(artists[0]) else choosing = true
                }
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = display(16f).copy(color = Ink.white(0xD9)),
        )
        if (choosing) {
            Popup(
                alignment = Alignment.TopCenter,
                offset = IntOffset(0, with(density) { 26.dp.roundToPx() }),
                onDismissRequest = { choosing = false },
                properties = PopupProperties(focusable = true),
            ) {
                val shape = RoundedCornerShape(14.dp)
                Column(
                    Modifier
                        .width(240.dp)
                        .clip(shape)
                        .background(Ink.ground.copy(alpha = 0.96f))
                        .border(1.dp, Ink.cardBorder, shape)
                        .padding(vertical = 4.dp),
                ) {
                    for (who in artists) {
                        BasicText(
                            who.name,
                            Modifier
                                .fillMaxWidth()
                                .clickable(remember { MutableInteractionSource() }, indication = null) {
                                    choosing = false
                                    onArtist(who)
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = system(16f).copy(color = Color.White),
                        )
                    }
                }
            }
        }
    }
}

/** How far a movement is set in from its work, and where a work's heading starts: the row's inset, the mark, the gap. */
private val MOVEMENT_INDENT = 18.dp
private val NUMBER_EDGE = MARK_EDGE + MARK_ROOM + MARK_GAP

/** The line that opens a work: its name, who wrote it, and how long the whole piece runs. Nothing plays from it. */
@Composable
private fun WorkHeading(work: AlbumLine.Work) {
    Row(
        Modifier.fillMaxWidth().padding(start = NUMBER_EDGE, end = 20.dp, top = 16.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            BasicText(work.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = displayBold(16f).copy(color = Color.White))
            work.composer?.let {
                BasicText(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = display(13f).copy(color = Ink.white(0x77)))
            }
        }
        BasicText(length(work.seconds), style = display(13f).copy(color = Ink.white(0x66)))
    }
}

@Composable
private fun count(album: CloudAlbum): String {
    val songs = if (album.tracks.size == 1) stringResource(R.string.Rpm_Album_TracksOne) else stringResource(R.string.Rpm_Album_Tracks, album.tracks.size)
    val seconds = album.tracks.sumOf { it.tags?.durationSeconds ?: 0.0 }.toInt()
    if (seconds <= 0) return songs
    val hours = seconds / 3600
    val runtime = if (hours >= 1) stringResource(R.string.Stats_HoursMinutes, hours, (seconds % 3600) / 60) else stringResource(R.string.Stats_Minutes, seconds / 60)
    return "$songs · $runtime"
}

/**
 * The sleeve, as the case the record is kept in. A tap takes the disc out: it slides out from behind the sleeve while the
 * sleeve moves aside to make room, turns slowly for a while, and slides back in ([CASE_OUT_MS], [CASE_HOLD_MS]: eight
 * seconds in all). A tap while it is out puts it back at once.
 *
 * The disc is the record's own when the desktop photographed it ([ScannedDisc]). Otherwise it is the plain CD
 * ([ScannedDisc.standIn]), or, when the vinyl is chosen in the profile, a CD printed with the sleeve
 * ([ScannedDisc.printed]). It is read when the page opens, so it is ready for the first tap, and it is drawn only
 * while it is out, so a sleeve at rest costs nothing.
 *
 * The two move only on their layers: the header's layout does not change, so nothing under it moves.
 */
@Composable
private fun CaseAndDisc(album: CloudAlbum, cover: Cover?, disc: DiscArt?, images: ImageLoader, edge: Dp) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val diameter = edge * DISC_SHARE
    val pixels = with(density) { diameter.roundToPx() }
    val standIn = LocalDiscStandIn.current
    // The disc, and the record it was read for, used only while that is the record here: the iPhone's `pictures`. A
    // state produced under new keys keeps its last value until the new one is read, so without the key a page handed
    // another record would take out the last record's disc.
    val read by produceState<Pair<String, ScannedDisc?>?>(null, album.key, disc, cover, pixels, standIn) {
        val key = album.key
        value = key to (
            disc?.let { ScannedDisc.load(context, it, images, pixels) }
                ?: ScannedDisc.standIn(context, standIn)
                ?: cover?.let { sleeve ->
                    val request = ImageRequest.Builder(context).data(sleeve).size(pixels).allowHardware(false).build()
                    (images.execute(request) as? SuccessResult)?.image?.toBitmap()?.asImageBitmap()?.let(ScannedDisc::printed)
                }
            )
    }
    val scanned = read?.takeIf { it.first == album.key }?.second
    val out = remember(album.key) { Animatable(0f) }
    var showing by remember(album.key) { mutableStateOf<Job?>(null) }

    // As tall as the sleeve, whatever is out: the disc and its shadow are drawn past this box, not measured into it, so
    // nothing under the sleeve moves while the disc comes and goes.
    BoxWithConstraints(Modifier.fillMaxWidth().height(edge), contentAlignment = Alignment.Center) {
        // How far each goes when the disc is out: the sleeve aside and the disc past it, so the two sit in the middle
        // together, and neither passes the page's edge.
        val room = maxWidth / 2 - CASE_EDGE
        // The pair is centred, so what limits it is that the two side by side fit between the margins.
        val disc0 = minOf(edge * DISC_OUT, room * 2 - diameter / 2 - edge / 2).coerceAtLeast(0.dp)
        val aside = ((disc0 + diameter / 2 - edge / 2) / 2).coerceAtLeast(0.dp)
        val shift = with(density) { aside.toPx() }
        val slide = with(density) { disc0.toPx() }

        if (out.value > 0f) {
            scanned?.let {
                RecordDisc(
                    diameter,
                    Modifier
                        .graphicsLayer { translationX = (slide - shift) * out.value }
                        .wrapContentSize(unbounded = true),
                    halo = Halo.Close,
                    disc = it,
                    revolution = CASE_TURN,
                )
            }
        }
        Box(
            Modifier
                .graphicsLayer { translationX = -shift * out.value }
                .clickable(remember { MutableInteractionSource() }, indication = null, enabled = scanned != null, role = Role.Button) {
                    val running = showing
                    if (running?.isActive == true && out.targetValue > 0f) {
                        running.cancel()
                        return@clickable
                    }
                    showing = scope.launch {
                        try {
                            out.animateTo(1f, tween(CASE_OUT_MS, easing = FastOutSlowInEasing))
                            delay(CASE_HOLD_MS)
                        } finally {
                            withContext(NonCancellable) { out.animateTo(0f, tween(CASE_OUT_MS, easing = FastOutSlowInEasing)) }
                        }
                    }
                },
        ) {
            // The rounding every cover has, from its size (CoverCorner).
            SleeveSquare(cover, edge, images, radius = CoverCorner.radius(edge), glyphSize = 52f, bordered = false)
        }
    }
}

/** The disc against the sleeve: a CD in its case is a little smaller than the case. */
private const val DISC_SHARE = 0.94f

/** How far the disc comes out at most, as a share of the sleeve: half, so the disc's centre stops on the sleeve's edge
 *  and half of the disc stays behind the sleeve. */
private const val DISC_OUT = 0.5f

/** The space kept between the moved sleeve or disc and the page's edge. */
private val CASE_EDGE = 8.dp

/** How long the disc takes to slide out, and to slide back in. */
private const val CASE_OUT_MS = 900

/** How long the disc stays out, turning, between: with the two slides, eight seconds. */
private const val CASE_HOLD_MS = 6_200L

/** One slow turn of the disc while it is out, in seconds. */
private const val CASE_TURN = 6.0

/** Between the year and the count in the pill: a middle dot with space round it, the separator the
 *  count lines use. No dashes in text the user reads. */
private const val YEAR_GAP = " \u00b7 "

/** Between two editions on the edition line, as the desktop joins them. */
private const val EDITION_GAP = "  \u00b7  "

/** The edge of the Similar albums row's sleeves: home's rows' (`ROW_ART` in HomePage.kt, `HomeRowView.art` on iPhone).
 *  The sleeves are read early at this edge, so it must be the one the row draws. */
private val SIMILAR_ART = 132.dp

/** How long the copyright and label lines take to fade in when their read answers. */
private const val CREDITS_FADE_MS = 250

/**
 * The record's copyright line and label, under the songs, as the files' tags give them ([AlbumCredits.lines]). The
 * caller draws nothing where the tags have neither.
 */
@Composable
private fun CreditsLines(lines: List<String>, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 20.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (line in lines) {
            BasicText(line, maxLines = 2, overflow = TextOverflow.Ellipsis, style = display(12f).copy(color = Ink.white(0x99)))
        }
    }
}

/** The heading for one disc of a set. A single-disc record never shows one. */
@Composable
private fun DiscHeading(number: Int) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BasicText(stringResource(R.string.AlbumEdit_DiscN, number), style = kicker())
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.white(0x1F)))
    }
}

/**
 * One song: the playing bars in the margin, the track number in a fixed column, the title (with the E for explicit
 * lyrics after it) over the track's own artist, and the length. The artist line is on every row, so all rows have
 * the same height. On a classical record the small line is the composer under a piece and nothing under a
 * movement, whose work has said who wrote it; a piece is set in the weight of a work's heading, and a movement is
 * set in. The row is lit while a finger is on it.
 *
 * The margin in front holds the playing bars on the song that plays ([RowMarkSlot]). What the page's download key
 * cannot say about this one song is a small mark at the row's end, just before the length ([RowDownloadMark]).
 */
@Composable
private fun SongRow(line: AlbumLine.Song, playing: Boolean, enabled: Boolean, download: DownloadKey?, onClick: () -> Unit) {
    val track = line.track
    val presses = remember { MutableInteractionSource() }
    val pressed by presses.collectIsPressedAsState()
    Box(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .background(if (pressed) Ink.white(0x24) else Color.Transparent)
            .then(if (enabled) Modifier.songPress(track, presses, onClick) else Modifier),
        contentAlignment = Alignment.CenterEnd,
    ) {
        // The mark in front stands as far from the left edge as the length's end from the right.
        Row(
            Modifier.fillMaxWidth().padding(start = MARK_EDGE, end = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(MARK_GAP),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RowMarkSlot(playing, null, track.rpmId, tall = 28.dp)
            BasicText(
                track.tags?.trackNumber?.takeIf { it > 0 }?.toString().orEmpty(),
                Modifier.padding(start = if (line.level == SongLevel.Movement) MOVEMENT_INDENT else 0.dp).width(22.dp),
                style = display(14f).copy(color = Ink.white(0x66)),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        line.title,
                        Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = (if (line.level == SongLevel.Piece) displayBold(16f) else display(16f)).copy(color = Color.White),
                    )
                    if (track.isExplicit) ExplicitMark()
                }
                val second = if (line.level == SongLevel.Plain) track.artist?.takeIf { it.isNotEmpty() } else line.subtitle
                second?.let {
                    BasicText(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = display(13f).copy(color = Ink.white(0x77)))
                }
            }
            SongEnd(download, track)
        }
    }
}

/**
 * The end of a song's row on a record's or a playlist's page: the song's download mark ([RowDownloadMark]), then its
 * length. The mark takes no room while there is none, so the lengths stay on one line at the right.
 */
@Composable
internal fun SongEnd(download: DownloadKey?, track: CloudTrack) {
    Row(horizontalArrangement = Arrangement.spacedBy(END_MARK_GAP), verticalAlignment = Alignment.CenterVertically) {
        RowDownloadMark(download, track.rpmId)
        BasicText(length(track.tags?.durationSeconds ?: 0.0), style = display(13f).copy(color = Ink.white(0x66)))
    }
}

/** The space between a song's download mark and its length. */
private val END_MARK_GAP = 8.dp

/** A song's length as minutes and seconds. It is blank when the catalogue gives no length. */
internal fun length(seconds: Double): String {
    val whole = seconds.toInt()
    return if (whole <= 0) "" else "%d:%02d".format(whole / 60, whole % 60)
}
