package com.rpm.player.phone.profile

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.rpm.player.core.R
import com.rpm.player.core.cloud.AuthoredReply
import com.rpm.player.core.cloud.CloudTrack
import com.rpm.player.core.cloud.FavoriteAlbum
import com.rpm.player.core.cloud.FavoriteKind
import com.rpm.player.core.cloud.FavoriteSong
import com.rpm.player.core.cloud.FavoriteStation
import com.rpm.player.core.cloud.Post
import com.rpm.player.core.cloud.Recommend
import com.rpm.player.core.cloud.Song
import com.rpm.player.core.cloud.StationRef
import com.rpm.player.core.library.CloudAlbum
import com.rpm.player.core.library.Cover
import com.rpm.player.core.radio.RadioStation
import com.rpm.player.core.radio.countryName
import com.rpm.player.phone.design.Backdrop
import com.rpm.player.phone.design.GlassButton
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.PageTabs
import com.rpm.player.phone.design.PageTabsMotion
import com.rpm.player.phone.design.PageTitle
import com.rpm.player.phone.design.TabsFace
import com.rpm.player.phone.design.Weight
import com.rpm.player.phone.design.display
import com.rpm.player.phone.design.holdPress
import com.rpm.player.phone.design.icon
import com.rpm.player.phone.design.kicker
import com.rpm.player.phone.design.rememberPicture
import com.rpm.player.phone.design.system
import com.rpm.player.phone.library.SleeveSquare
import com.rpm.player.phone.player.Spinner
import com.rpm.player.phone.radio.LocalStationHolds
import com.rpm.player.phone.radio.StationFace
import java.util.Locale

private val MARGIN = 20.dp

/** The art beside a song, an album or a station in a list on a person's page. */
private val ROW_ART = 52.dp

/** An album tile in the Favourites tab's row of albums. */
private val TILE = 120.dp

/**
 * What a song, an album or a station on a person's page does when it is tapped, and how its cover is found: a
 * recommendation card, a favourite, a reply's quote. Set at the root ([LocalProfileMusic]), so the Feed tab and every
 * person's page share it without carrying it through each call.
 *
 * A song plays when the reader has it; otherwise its record opens when the reader has that; otherwise it does nothing
 * and has no press. A record opens the reader's own copy. A station plays: it carries its stream.
 */
@Stable
class ProfileMusic(
    /** The reader's own copy of a song: by artist, title and record, else by artist and title. */
    val songOf: (Song) -> CloudTrack?,
    /** The reader's own copy of a record, by its artist and title. */
    val albumOf: (artist: String, title: String) -> CloudAlbum?,
    val playSong: (CloudTrack) -> Unit,
    val openAlbum: (CloudAlbum) -> Unit,
    val playStation: (RadioStation) -> Unit,
    val coverOf: (CloudAlbum) -> Cover?,
    /** The cover of a record the reader does not have, as the review cards find it. */
    val albumCover: (suspend (artist: String, title: String) -> String?)?,
    /** The stamp the station logos are asked with ([com.rpm.player.core.radio.StationRules.logoStamp]). */
    val logoStamp: String,
) {
    /** What a tap on a song does, or null when the reader has neither the song nor its record. */
    fun songTap(song: Song): Act? {
        songOf(song)?.let { track -> return Act(plays = true) { playSong(track) } }
        albumOf(song.artist, song.album)?.let { album -> return Act(plays = false) { openAlbum(album) } }
        return null
    }

    /** A tap, and whether it plays (a play mark is drawn then) or opens a record. */
    class Act(val plays: Boolean, val tap: () -> Unit)

    fun albumTap(artist: String, title: String): (() -> Unit)? = albumOf(artist, title)?.let { album -> { openAlbum(album) } }
}

/** The app's [ProfileMusic], or null where songs on a page do nothing. Set at the root. */
val LocalProfileMusic = staticCompositionLocalOf<ProfileMusic?> { null }

// ── the row of tabs ──

/**
 * The row of tabs under the page's header. Flat ([TabsFace.Flat]): it sits inside the page's backdrop source, where
 * frosted glass would draw itself and crash the render thread.
 */
@Composable
internal fun ProfileTabRow(page: PersonPage, motion: PageTabsMotion, backdrop: Backdrop, modifier: Modifier = Modifier) {
    // The row brings the page's 20 dp sides and 16 dp under it.
    Box(modifier) {
        PageTabs(
            ProfileTab.entries,
            page.tab,
            onPick = { page.tab = it },
            backdrop = backdrop,
            label = { it.label },
            motion = motion,
            face = TabsFace.Flat,
        ) { tab, colour ->
            BasicText(tab.mark, style = icon(13f).copy(color = colour))
        }
    }
}

// ── a list on a tab ──

/**
 * One tab's list as rows of the page: its trouble, a wheel while it is first read, its empty line, or its items, and the
 * next page read as the foot comes into view.
 */
internal fun <T> LazyListScope.tabList(
    name: String,
    list: TabList<T>,
    @StringRes empty: Int,
    key: (T) -> String,
    contentType: (T) -> Any? = { name },
    row: @Composable (T) -> Unit,
) {
    val trouble = list.trouble
    when {
        trouble != null && list.items.isEmpty() -> item(key = "$name:trouble") { Quiet(stringResource(trouble), Modifier.padding(horizontal = MARGIN).padding(top = 16.dp)) }
        !list.answered && list.items.isEmpty() -> item(key = "$name:waiting") { Waiting() }
        // A page can come back empty while there is more: a server that ignored `show=` and sent only posts.
        list.items.isEmpty() && list.next == null -> item(key = "$name:empty") { Quiet(stringResource(empty), Modifier.padding(horizontal = MARGIN).padding(top = 16.dp)) }
        else -> items(list.items, key = { "$name:" + key(it) }, contentType = contentType) { row(it) }
    }
    if (list.answered && list.next != null) {
        item(key = "$name:more") {
            LaunchedEffect(list.next) { list.more() }
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
internal fun Waiting(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) { Spinner(20.dp, Color.White) }
}

// ── the recommendation card ──

/**
 * What a recommendation recommends, as its card shows it in place of a post's song line: the kicker ("Recommends a
 * song"), then the art and the names. A tap plays the song or the station, or opens the record ([ProfileMusic]); with
 * [interactive] false (the compose step) it is only drawn.
 */
@Composable
internal fun RecommendBlock(recommend: Recommend, images: ImageLoader, modifier: Modifier = Modifier, interactive: Boolean = true) {
    val music = LocalProfileMusic.current
    val said = when (recommend.kind) {
        Recommend.SONG -> R.string.Rpm_Profile_RecommendsSong
        Recommend.ALBUM -> R.string.Rpm_Profile_RecommendsAlbum
        else -> R.string.Rpm_Profile_RecommendsStation
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(Glyph.bullhorn, style = icon(10f).copy(color = Ink.white(0xAA)))
            BasicText(stringResource(said), style = kicker())
        }
        val well = RoundedCornerShape(10.dp)
        val face = Modifier.fillMaxWidth().clip(well).background(Ink.white(0x0D)).border(1.dp, Ink.white(0x1A), well)
        recommend.song?.takeIf { recommend.kind == Recommend.SONG }?.let { song ->
            val act = if (interactive) remember(song, music) { music?.songTap(song) } else null
            ItemRow(
                face.pressable(act?.tap),
                art = { AlbumArt(song.artist, song.album, ROW_ART, images) },
                title = song.title,
                lines = listOf(song.artist, song.album),
                playable = act?.plays == true,
            )
        }
        recommend.album?.takeIf { recommend.kind == Recommend.ALBUM }?.let { album ->
            val tap = if (interactive) remember(album, music) { music?.albumTap(album.artist, album.title) } else null
            ItemRow(
                face.pressable(tap),
                art = { AlbumArt(album.artist, album.title, ROW_ART, images) },
                title = album.title,
                lines = listOf(if (album.year > 0) "${album.artist}, ${album.year}" else album.artist),
            )
        }
        recommend.station?.takeIf { recommend.kind == Recommend.STATION }?.let { ref ->
            val station = remember(ref) { ref.toStation() }
            val holds = LocalStationHolds.current
            val rowFace = if (interactive && music != null) {
                face.holdPress(remember { MutableInteractionSource() }, { music.playStation(station) }, holds?.let { { it.of(station) } })
            } else face
            ItemRow(
                rowFace,
                art = { StationArt(station, ROW_ART, images, music?.logoStamp.orEmpty()) },
                title = station.display,
                lines = listOf(stationPlace(ref)),
                playable = interactive && music != null,
            )
        }
    }
}

/** A tap when there is something to do, and no press at all otherwise. */
private fun Modifier.pressable(tap: (() -> Unit)?): Modifier =
    if (tap == null) this else clickable(MutableInteractionSource(), indication = null, role = Role.Button, onClick = tap)

/** The art, then the title and the lines under it; a play mark at the end when a tap plays it. */
@Composable
private fun ItemRow(modifier: Modifier, art: @Composable () -> Unit, title: String, lines: List<String>, playable: Boolean = false) {
    Row(modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        art()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = system(14f, FontWeight.SemiBold).copy(color = Color.White))
            lines.filter { it.isNotBlank() }.forEach { line ->
                BasicText(line, maxLines = 1, overflow = TextOverflow.Ellipsis, style = display(12f).copy(color = Ink.white(0x99)))
            }
        }
        if (playable) BasicText(Glyph.play, Modifier.padding(end = 6.dp), style = icon(12f).copy(color = Ink.white(0xAA)))
    }
}

/** A record's cover: the reader's own copy's, else the catalogue's, else the record glyph. */
@Composable
internal fun AlbumArt(artist: String, title: String, edge: Dp, images: ImageLoader) {
    val music = LocalProfileMusic.current
    val own = remember(artist, title, music) { music?.albumOf?.invoke(artist, title) }
    if (own != null && music != null) {
        SleeveSquare(music.coverOf(own), edge, images, radius = 6.dp, glyphSize = edge.value * 0.3f)
        return
    }
    val found by produceState<String?>(null, artist, title) {
        value = if (title.isBlank()) null else music?.albumCover?.invoke(artist, title)
    }
    val shape = RoundedCornerShape(6.dp)
    Box(Modifier.size(edge).clip(shape).background(Color.Black.copy(alpha = 0x22 / 255f)).border(1.dp, Ink.cardBorder, shape), contentAlignment = Alignment.Center) {
        BasicText(Glyph.record, style = icon(edge.value * 0.3f).copy(color = Ink.white(0x3A)))
        found?.let { AsyncImage(model = rememberPicture(it, edge), contentDescription = null, imageLoader = images, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}

@Composable
internal fun StationArt(station: RadioStation, edge: Dp, images: ImageLoader, logoStamp: String) {
    val shape = RoundedCornerShape(6.dp)
    Box(Modifier.size(edge).clip(shape).background(Color.Black.copy(alpha = 0x22 / 255f)).border(1.dp, Ink.cardBorder, shape)) {
        StationFace(station, logoStamp, images, edge, inset = 6.dp, Modifier.fillMaxSize()) {
            BasicText(Glyph.radio, style = icon(edge.value * 0.35f).copy(color = Ink.white(0x3A)))
        }
    }
}

/** A station's country in the reader's language. */
private fun stationPlace(ref: StationRef): String =
    ref.countryCode?.let { countryName(it, Locale.getDefault()) } ?: ref.country.orEmpty()

/** One line for what a post is about, for a reply's quote: the recommended item, else the song, else nothing. */
@Composable
internal fun aboutLine(post: Post): String? {
    val recommend = post.recommend
    return when {
        recommend?.kind == Recommend.SONG && recommend.song != null -> stringResource(R.string.Rpm_Profile_RecommendsSong) + ": " + songLine(recommend.song!!)
        recommend?.kind == Recommend.ALBUM && recommend.album != null -> stringResource(R.string.Rpm_Profile_RecommendsAlbum) + ": " + recommend.album!!.title
        recommend?.kind == Recommend.STATION && recommend.station != null -> stringResource(R.string.Rpm_Profile_RecommendsStation) + ": " + recommend.station!!.name
        else -> post.song?.let { songLine(it) }
    }
}

// ── the Replies tab ──

/**
 * A reply the person wrote, on their Replies tab: who it answered ("Replied to ana"), a short quote of the post it is
 * under, then the reply with its votes. A tap opens the post's thread.
 */
@Composable
internal fun AuthoredReplyRow(item: AuthoredReply, mine: Boolean, images: ImageLoader, modifier: Modifier, onOpen: () -> Unit, onVote: (Int) -> Unit) {
    val reply = item.reply
    val answered = item.parent?.let { if (it.authorDeleted) stringResource(R.string.Community_DeletedUser) else it.authorName }
        ?: if (item.post.authorDeleted) stringResource(R.string.Community_DeletedUser) else item.post.authorName
    val name = if (reply.authorDeleted) stringResource(R.string.Community_DeletedUser) else reply.authorName
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Ink.white(0x12))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onOpen)
            .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(Glyph.reply, style = icon(10f).copy(color = Ink.white(0x88)))
            BasicText(stringResource(R.string.Rpm_Profile_RepliedTo, answered), maxLines = 1, overflow = TextOverflow.Ellipsis, style = kicker())
        }
        // The post, quoted: a bar at the left, two lines at most.
        val about = aboutLine(item.post)
        val quote = item.post.body.trim().ifEmpty { about.orEmpty() }
        if (quote.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.width(2.dp).height(32.dp).background(Ink.white(0x26)))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BasicText(quote, maxLines = 2, overflow = TextOverflow.Ellipsis, style = display(12f).copy(color = Ink.white(0x88)))
                    if (about != null && item.post.body.isNotBlank()) {
                        BasicText(about, maxLines = 1, overflow = TextOverflow.Ellipsis, style = display(11f).copy(color = Ink.white(0x77)))
                    }
                }
            }
        }
        Byline(name, reply.createdAt, gold = reply.authorSupporter, developer = reply.authorDeveloper)
        PostText(reply.body, style = display(14f).copy(color = Ink.white(0xE6)))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            VoteKeys(reply.ups, reply.downs, reply.myVote, enabled = !mine, onVote = onVote)
            Spacer(Modifier.weight(1f))
            ReplyKey(item.post.replyCount, onOpen)
        }
    }
}

// ── the Favourites tab ──

/**
 * The Favourites tab as rows of the page: songs, albums and stations in sections, each hidden when empty, with Show all
 * under a section that has more. On the reader's own page the switch that shows them, with what it means.
 */
internal fun LazyListScope.favoritesTab(
    page: PersonPage,
    images: ImageLoader,
    onShare: (Boolean) -> Unit,
    onShowAll: (FavoriteKind) -> Unit,
) {
    val shown = page.favorites
    val trouble = page.favoritesTrouble
    val pad = Modifier.padding(horizontal = MARGIN).padding(top = 16.dp)
    when {
        trouble != null && shown == null -> {
            item(key = "fav:trouble") { Quiet(stringResource(trouble), pad) }
            return
        }
        shown == null -> {
            item(key = "fav:waiting") { Waiting() }
            return
        }
        !shown.shown -> {
            item(key = "fav:hidden") {
                if (page.isOwn) ShareFavoritesCard(on = false, busy = page.switchingFavorites, pad, onShare)
                else Quiet(stringResource(R.string.Rpm_Profile_FavoritesHidden, page.profile?.displayName.orEmpty()), pad)
            }
            return
        }
        shown.isEmpty -> item(key = "fav:empty") {
            Quiet(stringResource(if (page.isOwn) R.string.Rpm_Profile_FavoritesEmptyOwn else R.string.Rpm_Profile_FavoritesEmpty), pad)
        }
    }
    if (shown.songs.items.isNotEmpty()) {
        item(key = "fav:songs") { SectionHead(stringResource(R.string.Rpm_Profile_FavoritesSongs), shown.songs.next != null) { onShowAll(FavoriteKind.Songs) } }
        items(shown.songs.items, key = { "fav:song:" + it.artist + "\u001F" + it.title + "\u001F" + it.album }, contentType = { "favSong" }) { song ->
            FavoriteSongRow(song, images, Modifier.padding(horizontal = MARGIN).padding(top = 8.dp))
        }
    }
    if (shown.albums.items.isNotEmpty()) {
        item(key = "fav:albums") {
            Column {
                SectionHead(stringResource(R.string.Rpm_Profile_FavoritesAlbums), shown.albums.next != null) { onShowAll(FavoriteKind.Albums) }
                // A row scrolled sideways: only the tiles in view ask for a cover.
                LazyRow(Modifier.padding(top = 8.dp), contentPadding = PaddingValues(horizontal = MARGIN), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(shown.albums.items, key = { it.artist + "\u001F" + it.title }) { album -> FavoriteAlbumTile(album, images) }
                }
            }
        }
    }
    if (shown.stations.items.isNotEmpty()) {
        item(key = "fav:stations") { SectionHead(stringResource(R.string.Rpm_Profile_FavoritesStations), shown.stations.next != null) { onShowAll(FavoriteKind.Stations) } }
        items(shown.stations.items, key = { "fav:station:" + it.station?.uuid }, contentType = { "favStation" }) { station ->
            FavoriteStationRow(station, images, Modifier.padding(horizontal = MARGIN).padding(top = 8.dp))
        }
    }
    // The switch stays at the foot of the reader's own tab, so it can be turned off.
    if (page.isOwn) item(key = "fav:switch") { ShareFavoritesCard(on = true, busy = page.switchingFavorites, Modifier.padding(horizontal = MARGIN).padding(top = 24.dp), onShare) }
}

@Composable
private fun SectionHead(title: String, more: Boolean, onMore: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = MARGIN).padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(title, Modifier.weight(1f), style = display(17f).copy(color = Color.White))
        if (more) {
            BasicText(
                stringResource(R.string.Rpm_Profile_ShowAll),
                Modifier.clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onMore).padding(vertical = 6.dp),
                style = system(13f, FontWeight.SemiBold).copy(color = Ink.white(0xCC)),
            )
        }
    }
}

@Composable
internal fun FavoriteSongRow(song: FavoriteSong, images: ImageLoader, modifier: Modifier) {
    val music = LocalProfileMusic.current
    val act = remember(song, music) { music?.songTap(song.song) }
    ItemRow(
        modifier.fillMaxWidth().pressable(act?.tap),
        art = { AlbumArt(song.artist, song.album, ROW_ART, images) },
        title = song.title,
        lines = listOf(song.artist),
        playable = act?.plays == true,
    )
}

@Composable
internal fun FavoriteAlbumTile(album: FavoriteAlbum, images: ImageLoader, modifier: Modifier = Modifier) {
    val music = LocalProfileMusic.current
    val tap = remember(album, music) { music?.albumTap(album.artist, album.title) }
    Column(modifier.width(TILE).pressable(tap), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AlbumArt(album.artist, album.title, TILE, images)
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            BasicText(album.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = system(12f, FontWeight.Medium).copy(color = Color.White))
            BasicText(if (album.year > 0) "${album.artist}, ${album.year}" else album.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = system(11f).copy(color = Ink.secondary))
        }
    }
}

@Composable
internal fun FavoriteStationRow(favorite: FavoriteStation, images: ImageLoader, modifier: Modifier) {
    val ref = favorite.station ?: return
    val music = LocalProfileMusic.current
    val station = remember(ref) { ref.toStation() }
    val holds = LocalStationHolds.current
    val face = if (music != null) {
        modifier.fillMaxWidth().holdPress(remember { MutableInteractionSource() }, { music.playStation(station) }, holds?.let { { it.of(station) } })
    } else modifier.fillMaxWidth()
    ItemRow(face, art = { StationArt(station, ROW_ART, images, music?.logoStamp.orEmpty()) }, title = station.display, lines = listOf(stationPlace(ref)), playable = music != null)
}

/** The switch that shows the reader's favourites on their page, with one line of what it means. */
@Composable
private fun ShareFavoritesCard(on: Boolean, busy: Boolean, modifier: Modifier, onShare: (Boolean) -> Unit) {
    val card = RoundedCornerShape(14.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(card)
            .background(Ink.white(0x14))
            .border(1.dp, Ink.white(0x22), card)
            .clickable(remember { MutableInteractionSource() }, indication = null, enabled = !busy, role = Role.Switch) { onShare(!on) }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText(stringResource(R.string.Rpm_Profile_FavoritesShare), style = system(15f, FontWeight.SemiBold).copy(color = Color.White))
            BasicText(stringResource(R.string.Rpm_Profile_FavoritesShareHint), style = display(12f).copy(color = Ink.white(0x99)))
        }
        if (busy) Spinner(18.dp, Color.White) else com.rpm.player.phone.settings.Switch(on)
    }
}

/**
 * Every favourite of one kind, risen over the page from Show all: newest first, read a page at a time as the foot comes
 * into view.
 */
@Composable
internal fun FavoritesAllPage(page: PersonPage, kind: FavoriteKind, images: ImageLoader, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val title = stringResource(
        when (kind) {
            FavoriteKind.Songs -> R.string.Rpm_Profile_FavoritesSongs
            FavoriteKind.Albums -> R.string.Rpm_Profile_FavoritesAlbums
            FavoriteKind.Stations -> R.string.Rpm_Profile_FavoritesStations
        },
    )
    Box(Modifier.fillMaxSize()) {
        PageGroundView(page.profile?.pageGround.orEmpty())
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = MARGIN, end = 8.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                PageTitle(title, Modifier.weight(1f))
                CloseKey(onClose)
            }
            val row = Modifier.padding(horizontal = MARGIN).padding(top = 8.dp)
            when (kind) {
                FavoriteKind.Songs -> {
                    val list = remember(page) { page.allFavoriteSongs() }
                    LaunchedEffect(list) { list.first() }
                    LazyColumn(Modifier.weight(1f)) {
                        tabList("songs", list, R.string.Rpm_Profile_FavoritesEmpty, key = { it.artist + "\u001F" + it.title + "\u001F" + it.album }) { FavoriteSongRow(it, images, row) }
                        item(key = "foot") { Spacer(Modifier.height(24.dp)) }
                    }
                }
                FavoriteKind.Albums -> {
                    val list = remember(page) { page.allFavoriteAlbums() }
                    LaunchedEffect(list) { list.first() }
                    LazyColumn(Modifier.weight(1f)) {
                        tabList("albums", list, R.string.Rpm_Profile_FavoritesEmpty, key = { it.artist + "\u001F" + it.title }) { album ->
                            val music = LocalProfileMusic.current
                            val tap = remember(album, music) { music?.albumTap(album.artist, album.title) }
                            ItemRow(
                                row.fillMaxWidth().pressable(tap),
                                art = { AlbumArt(album.artist, album.title, ROW_ART, images) },
                                title = album.title,
                                lines = listOf(if (album.year > 0) "${album.artist}, ${album.year}" else album.artist),
                            )
                        }
                        item(key = "foot") { Spacer(Modifier.height(24.dp)) }
                    }
                }
                FavoriteKind.Stations -> {
                    val list = remember(page) { page.allFavoriteStations() }
                    LaunchedEffect(list) { list.first() }
                    LazyColumn(Modifier.weight(1f)) {
                        tabList("stations", list, R.string.Rpm_Profile_FavoritesEmpty, key = { it.station?.uuid.orEmpty() }) { FavoriteStationRow(it, images, row) }
                        item(key = "foot") { Spacer(Modifier.height(24.dp)) }
                    }
                }
            }
        }
    }
}

/** The key at the top of the reader's own Recommendations tab: it opens the picker. */
@Composable
internal fun RecommendSomethingKey(modifier: Modifier, onClick: () -> Unit) {
    GlassButton(onClick = onClick, modifier = modifier, weight = Weight.Primary, height = 42.dp, radius = 12.dp, size = 14f) { style ->
        BasicText(Glyph.bullhorn, style = icon(13f).copy(color = style.color))
        Spacer(Modifier.width(8.dp))
        BasicText(stringResource(R.string.Rpm_Profile_RecommendSomething), style = style)
    }
}
