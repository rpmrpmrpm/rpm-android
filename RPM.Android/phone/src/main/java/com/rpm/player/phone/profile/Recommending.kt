package com.rpm.player.phone.profile

import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import com.rpm.player.core.R
import com.rpm.player.core.cloud.AlbumRef
import com.rpm.player.core.cloud.CloudTrack
import com.rpm.player.core.cloud.CommunityClient
import com.rpm.player.core.cloud.Recommend
import com.rpm.player.core.cloud.Song
import com.rpm.player.core.library.CloudAlbum
import com.rpm.player.core.library.Cover
import com.rpm.player.core.radio.RadioStation
import com.rpm.player.phone.design.Backdrop
import com.rpm.player.phone.design.GlassButton
import com.rpm.player.phone.design.GlassCard
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.MenuItem
import com.rpm.player.phone.design.PageTabs
import com.rpm.player.phone.design.PageTitle
import com.rpm.player.phone.design.TabsFace
import com.rpm.player.phone.design.Weight
import com.rpm.player.phone.design.display
import com.rpm.player.phone.design.displayBold
import com.rpm.player.phone.design.icon
import com.rpm.player.phone.design.system
import com.rpm.player.phone.library.SleeveSquare
import com.rpm.player.phone.ui.VinylGround
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val MARGIN = 20.dp

/**
 * Recommending a song, an album or a station: the item waiting in the compose step ([draft]), and whether the picker
 * is open ([picking]). There is one for the app, set at the root; the song menu, the long press on a record or a station,
 * the player's menu and the key on the reader's own Recommendations tab all open the compose step through it.
 */
@Stable
class Recommender {
    /** Whether the reader can recommend: signed in. Every Recommend item is left out otherwise. */
    var enabled by mutableStateOf(false)

    /** What the compose step is open for; null while it is closed. */
    var draft by mutableStateOf<Recommend?>(null)

    var picking by mutableStateOf(false)

    fun recommend(item: Recommend) {
        if (!enabled) return
        picking = false
        draft = item
    }

    /** The menu item that recommends [item], or null while the reader cannot. The item is made only when it is pressed. */
    fun menuItem(resources: Resources, item: () -> Recommend?): MenuItem? =
        if (!enabled) null else MenuItem(resources.getString(R.string.Rpm_Profile_Recommend), Glyph.bullhorn) { item()?.let(::recommend) }

    companion object {
        /** A song as a recommendation names it: its own artist, title and record, as the listening line does. */
        fun of(track: CloudTrack): Recommend? {
            val title = track.title?.trim().orEmpty()
            if (title.isEmpty()) return null
            return Recommend.of(Song(track.artist?.trim().orEmpty(), title, track.album?.trim().orEmpty()))
        }

        /** A record by its album artist, title and year. */
        fun of(album: CloudAlbum): Recommend? {
            if (album.album.isBlank()) return null
            val year = album.tracks.firstNotNullOfOrNull { it.tags?.year?.takeIf { y -> y > 0 } } ?: 0
            return Recommend.of(AlbumRef(album.artist.trim(), album.album.trim(), year))
        }
    }
}

/**
 * The compose step: the item as its card will show it, a note (optional), and Recommend. It sends a post with the item
 * on the reader's own page ([PersonPage.recommend]); a note that may offend is asked about first, as a post is. When it
 * went, the card says so, and where it is now.
 */
@Composable
fun RecommendSheet(item: Recommend, own: PersonPage, backdrop: Backdrop, images: ImageLoader, onClose: () -> Unit, onSent: () -> Unit) {
    val scope = rememberCoroutineScope()
    var note by remember(item) { mutableStateOf("") }
    var said by remember(item) { mutableStateOf<Int?>(null) }
    var asking by remember(item) { mutableStateOf(false) }
    var sent by remember(item) { mutableStateOf(false) }
    val busy = own.sending
    var opened by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { opened = true }
    val shown by animateFloatAsState(if (opened) 1f else 0f, tween(180), label = "recommend sheet")
    BackHandler { if (!busy) onClose() }

    fun send(ask: Boolean) {
        said = null
        asking = false
        scope.launch {
            when (own.recommend(item, note, ask)) {
                PostResult.Posted -> {
                    sent = true
                    onSent()
                }
                PostResult.MayOffend -> asking = true
                PostResult.Failed -> {
                    said = own.editTrouble ?: R.string.Rpm_Profile_RecommendFailed
                    // Said here, not again by the page under the sheet.
                    own.editTrouble = null
                }
                PostResult.Nothing -> Unit
            }
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .alpha(shown)
            .background(Color.Black.copy(alpha = 0xB3 / 255f))
            .clickable(remember { MutableInteractionSource() }, indication = null) { if (!busy) onClose() }
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        GlassCard(
            backdrop,
            Modifier
                .width(minOf(360.dp, maxWidth - 32.dp))
                .heightIn(max = maxHeight - 32.dp)
                .clickable(remember { MutableInteractionSource() }, indication = null) {},
            radius = 18.dp,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BasicText(stringResource(R.string.Rpm_Profile_Recommend), style = displayBold(19f).copy(color = Color.White))
                RecommendBlock(item, images, interactive = false)
                when {
                    sent -> {
                        BasicText(stringResource(R.string.Rpm_Profile_RecommendSent), style = display(14f).copy(color = Ink.white(0xCC)))
                        GlassButton(onClick = onClose, weight = Weight.Primary, height = 42.dp, radius = 10.dp, size = 14f) { style ->
                            BasicText(stringResource(R.string.Common_OK), style = style)
                        }
                    }
                    asking -> {
                        BasicText(stringResource(R.string.Feed_MayOffendTitle), style = system(15f, FontWeight.SemiBold).copy(color = Color.White))
                        BasicText(stringResource(R.string.Feed_MayOffendBody), style = display(13f).copy(color = Ink.white(0xAA)))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GlassButton(onClick = { asking = false }, modifier = Modifier.weight(1f), height = 42.dp, radius = 10.dp, size = 14f) { style ->
                                BasicText(stringResource(R.string.Feed_EditPost), style = style)
                            }
                            GlassButton(onClick = { send(ask = false) }, modifier = Modifier.weight(1f), weight = Weight.Primary, height = 42.dp, radius = 10.dp, size = 14f) { style ->
                                BasicText(stringResource(R.string.Feed_PostAnyway), style = style)
                            }
                        }
                    }
                    else -> {
                        val well = RoundedCornerShape(10.dp)
                        BasicTextField(
                            note,
                            onValueChange = { note = it.take(CommunityClient.LONGEST_WALL_POST) },
                            enabled = !busy,
                            textStyle = display(15f).copy(color = Color.White),
                            cursorBrush = SolidColor(Color.White),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 84.dp)
                                .clip(well)
                                .background(Color.Black.copy(alpha = 0x22 / 255f))
                                .border(1.dp, Ink.cardBorder, well)
                                .padding(12.dp),
                            decorationBox = { field ->
                                Box {
                                    if (note.isEmpty()) BasicText(stringResource(R.string.Rpm_Profile_RecommendNote), style = display(14f).copy(color = Ink.white(0x66)))
                                    field()
                                }
                            },
                        )
                        said?.let { BasicText(stringResource(it), style = display(12f).copy(color = Color(0xFFFFB4A0))) }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GlassButton(onClick = onClose, modifier = Modifier.weight(1f), enabled = !busy, height = 42.dp, radius = 10.dp, size = 14f) { style ->
                                BasicText(stringResource(R.string.Common_Cancel), style = style)
                            }
                            GlassButton(onClick = { send(ask = true) }, modifier = Modifier.weight(1f), weight = Weight.Primary, enabled = !busy, height = 42.dp, radius = 10.dp, size = 14f) { style ->
                                BasicText(stringResource(R.string.Rpm_Profile_RecommendSend), style = style)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Where the picker finds what can be recommended: the reader's own collection and saved stations, and what plays now.
 * The searches run off the main thread.
 */
class RecommendSources(
    /** What plays now, as a recommendation: the song, or the station. Null when nothing does. */
    val playing: Recommend?,
    val songs: suspend (asked: String) -> List<CloudTrack>,
    val albums: suspend (asked: String) -> List<CloudAlbum>,
    val stations: suspend (asked: String) -> List<RadioStation>,
    /** The record a song of the collection is on, for its cover. */
    val albumOfTrack: (CloudTrack) -> CloudAlbum?,
    val coverOf: (CloudAlbum) -> Cover?,
    val logoStamp: String,
)

/** The picker's three kinds. A playlist kind is not shown while playlist recommendations are closed. */
private enum class PickKind(val label: Int, val mark: String) {
    Songs(R.string.Rpm_Profile_FavoritesSongs, Glyph.song),
    Albums(R.string.Rpm_Profile_FavoritesAlbums, Glyph.record),
    Stations(R.string.Rpm_Profile_FavoritesStations, Glyph.radio),
}

/**
 * The picker behind Recommend something: Songs, Albums and Stations, a search over the reader's own collection and
 * saved stations, and what plays now as the first row. Picking a row opens the compose step.
 */
@Composable
fun RecommendPicker(sources: RecommendSources, backdrop: Backdrop, images: ImageLoader, onPick: (Recommend) -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    var kind by remember { mutableStateOf(PickKind.Songs) }
    var asked by remember { mutableStateOf("") }
    var songs by remember { mutableStateOf<List<CloudTrack>>(emptyList()) }
    var albums by remember { mutableStateOf<List<CloudAlbum>>(emptyList()) }
    var stations by remember { mutableStateOf<List<RadioStation>>(emptyList()) }
    val list = rememberLazyListState()
    // The typing settles before a search; a new keystroke or kind cancels the one under way.
    LaunchedEffect(asked, kind) {
        if (asked.isNotBlank()) delay(250)
        when (kind) {
            PickKind.Songs -> songs = sources.songs(asked.trim())
            PickKind.Albums -> albums = sources.albums(asked.trim())
            PickKind.Stations -> stations = sources.stations(asked.trim())
        }
        // New results start at the top. A lazy list keeps its first visible item in place, and on an empty list that is
        // the space under the rows.
        list.requestScrollToItem(0)
    }
    Box(Modifier.fillMaxSize()) {
        VinylGround()
        Column(sheetColumn().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start = MARGIN, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                // One word, as every page title is: the whole question did not fit the title's single line.
                PageTitle(stringResource(R.string.Rpm_Profile_Recommend), Modifier.weight(1f))
                CloseKey(onClose)
            }
            // Flat: the picker has no frosted ground of its own to draw on.
            PageTabs(PickKind.entries, kind, onPick = { kind = it }, backdrop = backdrop, label = { it.label }, face = TabsFace.Flat) { choice, colour ->
                BasicText(choice.mark, style = icon(13f).copy(color = colour))
            }
            SearchField(asked, Modifier.padding(horizontal = MARGIN)) { asked = it }
            LazyColumn(Modifier.weight(1f).padding(top = 8.dp), list) {
                sources.playing?.takeIf { asked.isBlank() }?.let { now ->
                    item(key = "playing") {
                        Column(Modifier.padding(horizontal = MARGIN).padding(top = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            BasicText(stringResource(R.string.Rpm_Profile_RecommendPlaying), style = com.rpm.player.phone.design.kicker())
                            Box(Modifier.clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) { onPick(now) }) {
                                RecommendBlock(now, images, interactive = false)
                            }
                        }
                    }
                }
                when (kind) {
                    PickKind.Songs -> items(songs, key = { "song:" + it.rpmId }) { track ->
                        val album = remember(track) { sources.albumOfTrack(track) }
                        PickRow(
                            art = { SleeveSquare(album?.let(sources.coverOf), 48.dp, images, radius = 6.dp, glyphSize = 16f) },
                            title = track.title.orEmpty(),
                            line = listOfNotNull(track.artist?.takeIf { it.isNotBlank() }, track.album?.takeIf { it.isNotBlank() }).joinToString(" · "),
                        ) { Recommender.of(track)?.let(onPick) }
                    }
                    PickKind.Albums -> items(albums, key = { "album:" + it.key }) { album ->
                        PickRow(
                            art = { SleeveSquare(sources.coverOf(album), 48.dp, images, radius = 6.dp, glyphSize = 16f) },
                            title = album.album,
                            line = album.artist,
                        ) { Recommender.of(album)?.let(onPick) }
                    }
                    PickKind.Stations -> items(stations, key = { "station:" + it.uuid }) { station ->
                        PickRow(
                            art = { StationArt(station, 48.dp, images, sources.logoStamp) },
                            title = station.display,
                            line = station.country.orEmpty(),
                        ) { onPick(Recommend.of(station)) }
                    }
                }
                item(key = "foot") { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun PickRow(art: @Composable () -> Unit, title: String, line: String, onPick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onPick)
            .padding(horizontal = MARGIN, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        art()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = system(15f, FontWeight.Medium).copy(color = Color.White))
            if (line.isNotBlank()) BasicText(line, maxLines = 1, overflow = TextOverflow.Ellipsis, style = display(12f).copy(color = Ink.white(0x99)))
        }
        BasicText(Glyph.bullhorn, style = icon(12f).copy(color = Ink.white(0x77)))
    }
}

@Composable
private fun SearchField(text: String, modifier: Modifier, onChange: (String) -> Unit) {
    val well = RoundedCornerShape(12.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(well)
            .background(Ink.white(0x14))
            .border(1.dp, Ink.white(0x22), well)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(Glyph.search, style = icon(13f).copy(color = Ink.white(0x88)))
        BasicTextField(
            text,
            onValueChange = { onChange(it.take(200)) },
            modifier = Modifier.weight(1f),
            singleLine = true,
            textStyle = display(15f).copy(color = Color.White),
            cursorBrush = SolidColor(Color.White),
            decorationBox = { field ->
                Box {
                    if (text.isEmpty()) BasicText(stringResource(R.string.Rpm_Profile_RecommendSearch), maxLines = 1, overflow = TextOverflow.Ellipsis, style = display(15f).copy(color = Ink.white(0x66)))
                    field()
                }
            },
        )
    }
}
