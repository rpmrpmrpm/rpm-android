package com.rpm.player.phone.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import com.rpm.player.core.R
import com.rpm.player.core.library.ArtistWallItem
import com.rpm.player.core.library.Artwork
import com.rpm.player.core.library.CloudAlbum
import com.rpm.player.core.library.Collection
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.home.LocalHolds

/**
 * The records the person pinned, over the top of the records view, in the order they were pinned: one row each, as the
 * playlists view shows its pinned lists ([PlaylistsPage]), in the grid and in the list alike, with the thin line under
 * them that sets them apart from the wall. A pinned record is also still in its own place on the wall. A long press on
 * a record anywhere offers to pin it, or to let it go ([com.rpm.player.phone.home.Holds.album]).
 */
@Composable
internal fun PinnedAlbums(albums: List<CloudAlbum>, collection: Collection, images: ImageLoader, onOpen: (CloudAlbum) -> Unit) {
    val holds = LocalHolds.current
    Column(Modifier.fillMaxWidth()) {
        for (album in albums) {
            HeadLine(album.album, album.artist, end = Glyph.pin, onClick = { onOpen(album) }, menu = holds?.let { { it.album(album) } }) {
                PlaylistSleeve(collection.cover(album), Glyph.record, edge = SHELF_ART, mark = 16f, images)
            }
        }
        ShelfRule()
    }
}

/**
 * The artists the person pinned, over the top of the artists view, in the order they were pinned, drawn as
 * [PinnedAlbums] draws records. A row shows the artist's photograph, or the cover of one of their records where there
 * is none, as the artist's box does ([ArtistBox]). A long press on an artist's box offers to pin them, or to let them go
 * ([com.rpm.player.phone.home.Holds.artist]).
 */
@Composable
internal fun PinnedArtists(
    artists: List<ArtistWallItem>,
    collection: Collection,
    images: ImageLoader,
    artwork: Artwork,
    onOpen: (ArtistWallItem) -> Unit,
) {
    val holds = LocalHolds.current
    Column(Modifier.fillMaxWidth()) {
        for (artist in artists) {
            val records = artist.own.size
            val detail = if (records == 1) stringResource(R.string.Stats_AlbumsOne) else stringResource(R.string.Stats_Albums, records)
            HeadLine(artist.name, detail, end = Glyph.pin, onClick = { onOpen(artist) }, menu = holds?.let { { it.artist(artist.name) } }) {
                val photo = artistBackdrop(artist, collection, artwork)
                val sleeve = remember(artist, collection) { artist.own.firstNotNullOfOrNull { collection.album(it) }?.let { collection.cover(it) } }
                PlaylistSleeve(photo ?: sleeve, Glyph.microphone, edge = SHELF_ART, mark = 16f, images)
            }
        }
        ShelfRule()
    }
}

/** The thin line under a shelf of rows over a view, which sets them apart from what follows. */
@Composable
internal fun ShelfRule() {
    Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().height(1.dp).background(Ink.white(0x1A)))
}

/**
 * Brings a shelf into view when it comes in over a wall that was at its top ([shelf] turns true). A lazy list keeps the
 * row that was first in view where it is, so the new shelf would stand out of sight above it. [at] is the list's first
 * item in view and how far it is scrolled; [toTop] scrolls the list to its top.
 */
@Composable
internal fun ShelfInView(shelf: Boolean, at: () -> Pair<Int, Int>, toTop: suspend () -> Unit) {
    LaunchedEffect(shelf) {
        if (!shelf) return@LaunchedEffect
        // After the frame that put the shelf in the list.
        withFrameNanos { }
        if (at() == 1 to 0) toTop()
    }
}

/** The picture at the start of a shelf's row. */
private val SHELF_ART = 44.dp
