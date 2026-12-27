package com.rpm.player.phone.library

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import com.rpm.player.core.R
import com.rpm.player.phone.design.holdPress
import com.rpm.player.core.library.isExplicit
import com.rpm.player.phone.design.MarkedTitle
import com.rpm.player.phone.design.rememberPicture
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.rpm.player.phone.design.PreloadAhead
import androidx.compose.ui.platform.LocalDensity
import coil3.request.ImageRequest
import com.rpm.player.core.library.CloudAlbum
import com.rpm.player.core.library.Cover
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.dissolvesAtTop
import com.rpm.player.phone.design.scrolled
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.ui.CoverCorner
import com.rpm.player.phone.design.icon
import com.rpm.player.phone.design.system
import com.rpm.player.phone.downloads.LocalPlayable
import com.rpm.player.phone.downloads.greyedOut
import kotlin.math.max
import kotlin.math.min
import com.rpm.player.phone.design.ScrollsToTop

/** The gap between two covers. */
internal const val WALL_GUTTER = 24.0

/** The inset at either edge of the wall: the app's margin, so the first column lines up with the title. */
internal const val EDGE = 20.0

/**
 * The most columns the wall can show. One column is a cover as wide as the phone. Four is as small as a name can still
 * be read at arm's length.
 */
internal const val WALL_COLUMNS = 4

/**
 * A wall's cover size and most columns for the way the phone is held. Upright, [targetStride] and [most] as given. On
 * its side the screen is short, so a cover is kept to about half the screen's height ([SIDE_SHARE]) and more columns
 * go across, up to [SIDE_COLUMNS]. Otherwise one row of covers would fill the screen.
 */
@androidx.compose.runtime.Composable
internal fun sideWall(targetStride: Double, most: Int): Pair<Double, Int> {
    if (!com.rpm.player.phone.shell.rememberSideLayout()) return targetStride to most
    val tall = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.toDouble()
    return min(targetStride, tall * SIDE_SHARE) to max(most, SIDE_COLUMNS)
}

/** How much of the screen's height a cover may take on a phone on its side. */
private const val SIDE_SHARE = 0.4

/** The most columns a wall shows on a phone on its side. */
private const val SIDE_COLUMNS = 8

/** How many rows of covers past the edge of the view are loaded ahead. See [PreloadAhead]. */
private const val PRELOAD_ROWS = 4

/** The gap between the last row of a page and the chrome below it (`RPMLayout.foot` on iPhone). */
val FOOT = 16.dp

/**
 * The wall of records. It matches the iPhone's `AlbumWall` (RPMUI/AlbumWall.swift). It gets a width and works
 * out its own columns with one rule (`WallLayout.wall`). So all rows have the same height. The covers fade out
 * at the top edge as they scroll off it.
 *
 * @param bottomRoom how much of the bottom of the page the chrome covers. The last row can then scroll clear of it.
 * @param topRoom how much of the top the page's header covers: the first row starts under it, and the covers fade
 * out over it as they scroll up behind it ([com.rpm.player.phone.design.UnderHeader]).
 * @param header rows over the covers, across the whole width: the pinned records ([PinnedAlbums]). Null for none.
 */
@Composable
fun AlbumWall(
    albums: List<CloudAlbum>,
    coverOf: (CloudAlbum) -> Cover?,
    images: ImageLoader,
    targetStride: Double,
    bottomRoom: Dp,
    onOpen: (CloudAlbum) -> Unit,
    modifier: Modifier = Modifier,
    topRoom: Dp = 0.dp,
    header: (@Composable () -> Unit)? = null,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val (stride, most) = sideWall(targetStride, WALL_COLUMNS)
        val (columns, art) = WallLayout.wall(maxWidth.value.toDouble(), stride, EDGE, WALL_GUTTER, most)
        val caption = AlbumCaption.of(art)
        val grid = rememberLazyGridState()
        ScrollsToTop(grid)
        ShelfInView(header != null, { grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset }) { grid.scrollToItem(0) }
        // The covers of the next rows are loaded before they scroll in, at the size the tiles ask for.
        val context = LocalContext.current
        val edgePx = with(LocalDensity.current) { caption.art.dp.roundToPx() }.coerceAtLeast(1)
        val preload = remember(albums, edgePx) {
            { index: Int -> coverOf(albums[index])?.let { ImageRequest.Builder(context).data(it).size(edgePx, edgePx).build() } }
        }
        PreloadAhead(grid, albums.size, columns * PRELOAD_ROWS, images, preload)
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = grid,
            modifier = Modifier.fillMaxSize().dissolvesAtTop(if (topRoom > 0.dp) topRoom else 30.dp) { grid.scrolled() },
            contentPadding = PaddingValues(start = EDGE.dp, end = EDGE.dp, top = topRoom + 4.dp, bottom = FOOT + bottomRoom),
            horizontalArrangement = Arrangement.spacedBy(WALL_GUTTER.dp),
        ) {
            if (header != null) wallHeader(header)
            items(albums, key = { it.key }, contentType = { "album" }) { album ->
                Box(contentAlignment = Alignment.TopCenter) {
                    AlbumTile(album, coverOf(album), caption, images) { onOpen(album) }
                }
            }
        }
    }
}

/**
 * One record on the wall: the cover, its name, and its artist (as on the iPhone's `AlbumTile`). Every size
 * comes from [caption], so every card in a row has the same height. The whole card responds to a tap, not
 * only the cover.
 */
@Composable
fun AlbumTile(album: CloudAlbum, cover: Cover?, caption: AlbumCaption, images: ImageLoader, onOpen: () -> Unit) {
    val art = caption.art.dp
    // Offline, a record with nothing on the phone is greyed: still there to look at, not there to play.
    val playable = LocalPlayable.current.canPlay(album.key)
    val holds = com.rpm.player.phone.home.LocalHolds.current
    // An album still being uploaded from this phone says how many of its picked tracks are in, in place of the artist.
    val arriving = com.rpm.player.phone.upload.LocalUploadAlbums.current.progress(album)
    Column(
        Modifier
            .width(art)
            .height(caption.card.dp)
            .greyedOut(!playable)
            // A long press offers the record's menu: play next, and Quick selection.
            .holdPress(remember { MutableInteractionSource() }, onOpen, holds?.let { { it.album(album) } }),
    ) {
        // The rounding every cover has, from its size (CoverCorner).
        Box {
            SleeveSquare(cover, art, images, radius = CoverCorner.radius(art), glyphSize = min(max(caption.art * 0.2, 16.0), 52.0).toFloat())
            // The same as a line along the bottom of the cover, clipped by its rounding.
            if (arriving != null) {
                val (done, total) = arriving
                Box(
                    Modifier.size(art).clip(RoundedCornerShape(CoverCorner.radius(art))).drawBehind {
                        val wide = size.width * done / total.coerceAtLeast(1)
                        val line = 2.dp.toPx()
                        val spill = 3.dp.toPx()
                        if (wide > 0f) {
                            drawRect(Ink.cyan.copy(alpha = 0.25f), Offset(0f, size.height - line - spill), Size(wide, line + spill))
                            drawRect(Ink.cyan, Offset(0f, size.height - line), Size(wide, line))
                        }
                    },
                )
            }
        }
        Spacer(Modifier.height(AlbumCaption.ART_GAP.dp))
        Box(Modifier.height(caption.albumLine.dp), contentAlignment = Alignment.CenterStart) {
            MarkedTitle(album.album, album.isExplicit, system(caption.album, FontWeight.Medium).copy(color = Color.White), edge = caption.badge.dp)
        }
        Spacer(Modifier.height(AlbumCaption.LINE_GAP.dp))
        Box(Modifier.height(caption.artistLine.dp), contentAlignment = Alignment.CenterStart) {
            val line = when {
                arriving == null -> album.artist
                arriving.second == 1 -> stringResource(R.string.Upload_AlbumProgressOne, arriving.first.toString())
                else -> stringResource(R.string.Upload_AlbumProgress, arriving.first.toString(), arriving.second.toString())
            }
            BasicText(line, maxLines = 1, overflow = TextOverflow.Ellipsis, style = system(caption.artist).copy(color = if (arriving == null) Ink.secondary else Ink.cyan))
        }
    }
}

/**
 * A square cover. It has a dark background with a faint record icon, and the cover image is drawn over that
 * once it has loaded. The image fills the square and is **cropped from the bottom**, as the iPhone's `Sleeve`
 * does. The top of a cover holds the record's name or a face. So the top is kept, and the part that does not
 * fit is cut off at the bottom.
 */
@Composable
fun SleeveSquare(cover: Cover?, edge: Dp, images: ImageLoader, radius: Dp, glyphSize: Float, bordered: Boolean = true) {
    val shape = RoundedCornerShape(radius)
    Box(
        Modifier
            .size(edge)
            .clip(shape)
            .background(Color.Black.copy(alpha = 0x22 / 255f))
            .then(if (bordered) Modifier.border(1.dp, Ink.cardBorder, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(Glyph.record, style = icon(glyphSize).copy(color = Ink.white(0x3A)))
        if (cover != null) {
            AsyncImage(
                model = rememberPicture(cover, edge),
                contentDescription = null,
                imageLoader = images,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
