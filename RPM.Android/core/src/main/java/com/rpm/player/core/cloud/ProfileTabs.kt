package com.rpm.player.core.cloud

import com.rpm.player.core.net.WireJson
import com.rpm.player.core.net.escapeSegment
import com.rpm.player.core.radio.RadioStation
import kotlinx.serialization.Serializable

// The wire types and calls behind the tabs of a person's page: recommendations, the replies a person wrote, and the
// favourites they show. They match the iPhone's `CommunityProfiles.swift` and the server's `ProfilePageContracts.cs`.
// Every type reads a missing field as its default ([WireJson]), so an answer from an older or newer server still reads.

/** An album as a recommendation names it. [albumKey] is set by the server ([AlbumArt.KeyFor] on the desktop). */
@Serializable
data class AlbumRef(
    val artist: String = "",
    val title: String = "",
    /** 0 when it is not known. */
    val year: Int = 0,
    /** The album's rpm id when the app knew it. */
    val albumId: String? = null,
    val albumKey: String? = null,
)

/** A playlist as a recommendation will name it. Reserved: the server refuses it, and this build never draws one. */
@Serializable
data class PlaylistRef(val ownerId: String = "", val playlistId: String = "", val name: String = "", val trackCount: Int = 0)

/**
 * A radio station as recommendations and favourites carry it: the station object the saved stations sync sends
 * ([com.rpm.player.core.radio.StationOut]), stream included, so it plays from the page that shows it. Every field has a
 * default, so a station with a field missing never fails the page it is on.
 */
@Serializable
data class StationRef(
    val uuid: String = "",
    val name: String = "",
    val streamUrl: String = "",
    val homepage: String? = null,
    val favicon: String? = null,
    val country: String? = null,
    val countryCode: String? = null,
    val language: String? = null,
    val tags: List<String> = emptyList(),
    val codec: String? = null,
    val bitrateKbps: Int = 0,
    val isHls: Boolean = false,
) {
    /** Whether it can be played: it names a station and its stream. */
    val playable: Boolean get() = uuid.isNotBlank() && streamUrl.isNotBlank()

    /** The station as the radio plays and saves it. */
    fun toStation(): RadioStation = RadioStation(
        uuid = uuid, name = name, streamUrl = streamUrl, homepage = homepage, favicon = favicon, country = country,
        countryCode = countryCode, language = language, tags = tags, codec = codec, bitrateKbps = bitrateKbps, isHls = isHls,
    )

    companion object {
        /** Held to the API's limits as the saved stations sync holds them. */
        fun of(s: RadioStation): StationRef {
            val text = 2048
            return StationRef(
                s.uuid, s.name.take(text), s.streamUrl.take(text), s.homepage?.take(text), s.favicon?.take(text),
                s.country?.take(text), s.countryCode?.take(text), s.language?.take(text),
                s.tags.take(50).map { it.take(200) }, s.codec?.take(text), s.bitrateKbps, s.isHls,
            )
        }
    }
}

/**
 * What a recommendation recommends: one of a song, an album or a station, by [kind]. A playlist kind is in the
 * contract and switched off. A kind this build does not know, or one without its object, is not [known], and the post
 * that carries it is not drawn.
 */
@Serializable
data class Recommend(
    val kind: String = "",
    val song: Song? = null,
    val album: AlbumRef? = null,
    val station: StationRef? = null,
    val playlist: PlaylistRef? = null,
) {
    val known: Boolean
        get() = when (kind) {
            SONG -> song != null && song.title.isNotBlank()
            ALBUM -> album != null && album.title.isNotBlank()
            STATION -> station != null && station.playable
            else -> false
        }

    companion object {
        const val SONG = "song"
        const val ALBUM = "album"
        const val STATION = "station"
        const val PLAYLIST = "playlist"

        fun of(song: Song) = Recommend(SONG, song = song)
        fun of(album: AlbumRef) = Recommend(ALBUM, album = album)
        fun of(station: RadioStation) = Recommend(STATION, station = StationRef.of(station))
    }
}

// ── replies by a person ──

/** Who wrote the reply that a reply answers. */
@Serializable
data class ParentAuthor(val userId: String = "", val authorName: String = "", val authorDeleted: Boolean = false)

/**
 * A reply a person wrote, with the post it is under ([post], on [ownerId]'s page), for drawing it and opening the
 * thread. [parent] is set when it answers another reply.
 */
@Serializable
data class AuthoredReply(
    val reply: Reply = Reply(),
    val ownerId: String = "",
    val post: Post = Post(),
    val parent: ParentAuthor? = null,
) {
    val key: String get() = "reply:" + reply.postId + ":" + reply.replyId
}

/** A page of the replies a person wrote, newest first. [next] is the `before` of the next page; null at the end. */
data class AuthoredReplyPage(val items: List<AuthoredReply>, val next: Long?)

@Serializable
private data class AuthoredReplyPageWire(val items: List<AuthoredReply> = emptyList(), val next: Long? = null)

/** The replies [userId] wrote, newest first. A reply with no post or no id is left out. */
suspend fun CommunityClient.repliesBy(userId: String, before: Long? = null, limit: Int = 20): AuthoredReplyPage {
    val path = "profiles/${escapeSegment(userId)}/replies?limit=$limit" + (before?.let { "&before=$it" } ?: "")
    val wire = get(path, AuthoredReplyPageWire.serializer())
    return AuthoredReplyPage(
        wire.items
            .filter { it.reply.replyId.isNotEmpty() && it.post.postId.isNotEmpty() && !it.reply.deleted }
            .map { it.copy(ownerId = it.ownerId.ifEmpty { it.post.ownerId }, post = it.post.knownOnly()) },
        wire.next,
    )
}

// ── favourites ──

@Serializable
data class FavoriteSong(
    val artist: String = "",
    val title: String = "",
    val album: String = "",
    val albumId: String? = null,
    val addedAt: Long = 0,
) {
    val song: Song get() = Song(artist, title, album, albumId)
}

@Serializable
data class FavoriteAlbum(
    val artist: String = "",
    val title: String = "",
    val year: Int = 0,
    val albumId: String? = null,
    val albumKey: String? = null,
    val addedAt: Long = 0,
)

@Serializable
data class FavoriteStation(val station: StationRef? = null, val addedAt: Long = 0)

/** One section of favourites: a page of it, and the `before` of the next page, null at the end. */
@Serializable
data class FavoriteList<T>(val items: List<T> = emptyList(), val next: Long? = null)

/**
 * A person's favourites, the first page of each kind. [shown] is false, with every section empty, while the person has
 * not turned their favourites on, or when the reader and the person block each other.
 */
@Serializable
data class ProfileFavorites(
    val shown: Boolean = false,
    val songs: FavoriteList<FavoriteSong> = FavoriteList(),
    val albums: FavoriteList<FavoriteAlbum> = FavoriteList(),
    val stations: FavoriteList<FavoriteStation> = FavoriteList(),
) {
    val isEmpty: Boolean get() = songs.items.isEmpty() && albums.items.isEmpty() && stations.items.isEmpty()

    /** The same, with every item this build cannot draw left out. */
    internal fun drawable(): ProfileFavorites = copy(
        songs = songs.copy(items = songs.items.filter { it.title.isNotBlank() }),
        albums = albums.copy(items = albums.items.filter { it.title.isNotBlank() }),
        stations = stations.copy(items = stations.items.filter { it.station?.playable == true }),
    )
}

/** A kind of favourite, as the "Show all" route names it. */
enum class FavoriteKind(val wire: String) { Songs("songs"), Albums("albums"), Stations("stations") }

/** The first page of each kind of [userId]'s favourites. */
suspend fun CommunityClient.favorites(userId: String): ProfileFavorites =
    get("profiles/${escapeSegment(userId)}/favorites", ProfileFavorites.serializer()).drawable()

/** One kind of [userId]'s favourites, newest first, from [before] (the `next` of the page before). */
suspend fun CommunityClient.favoriteSongs(userId: String, before: Long? = null, limit: Int = 30): FavoriteList<FavoriteSong> =
    get(favoritesPath(userId, FavoriteKind.Songs, before, limit), FavoriteList.serializer(FavoriteSong.serializer()))
        .let { it.copy(items = it.items.filter { song -> song.title.isNotBlank() }) }

suspend fun CommunityClient.favoriteAlbums(userId: String, before: Long? = null, limit: Int = 30): FavoriteList<FavoriteAlbum> =
    get(favoritesPath(userId, FavoriteKind.Albums, before, limit), FavoriteList.serializer(FavoriteAlbum.serializer()))
        .let { it.copy(items = it.items.filter { album -> album.title.isNotBlank() }) }

suspend fun CommunityClient.favoriteStations(userId: String, before: Long? = null, limit: Int = 30): FavoriteList<FavoriteStation> =
    get(favoritesPath(userId, FavoriteKind.Stations, before, limit), FavoriteList.serializer(FavoriteStation.serializer()))
        .let { it.copy(items = it.items.filter { station -> station.station?.playable == true }) }

private fun favoritesPath(userId: String, kind: FavoriteKind, before: Long?, limit: Int) =
    "profiles/${escapeSegment(userId)}/favorites/${kind.wire}?limit=$limit" + (before?.let { "&before=$it" } ?: "")

@Serializable
private data class FavoritesSharingBody(val sharesFavorites: Boolean)

/**
 * Turns showing the reader's favourites on their page on or off, for every device of the account. Off also takes every
 * published favourite off the server. Answers the reader's own profile, with the new [PersonProfile.favoritesSince].
 */
suspend fun CommunityClient.setSharesFavorites(on: Boolean): PersonProfile =
    send("PUT", "profile/favorites-sharing", WireJson.encodeToString(FavoritesSharingBody.serializer(), FavoritesSharingBody(on)), PersonProfile.serializer())!!

/**
 * One change to the favourites shown on the reader's page: a song or an album hearted ([on]) or not any more.
 * [changedAt] is this device's clock; the newest change wins. [addedAt] is when it was hearted, for the order.
 */
@Serializable
data class FavoriteChange(
    val kind: String,
    val on: Boolean,
    val changedAt: Long,
    val addedAt: Long,
    val artist: String,
    val title: String,
    val album: String? = null,
    val year: Int? = null,
    val albumId: String? = null,
) {
    /** The same item whatever its state: what a newer change to it replaces. */
    val key: String get() = kind + "\u001F" + artist.trim().lowercase() + "\u001F" + title.trim().lowercase() + "\u001F" + album.orEmpty().trim().lowercase()

    companion object {
        const val SONG = "song"
        const val ALBUM = "album"

        /** The most changes one send carries (the server refuses more, whole). */
        const val MOST = 200
    }
}

@Serializable
private data class FavoritesBody(val items: List<FavoriteChange>)

/** Sends changes to the favourites on the reader's page, at most [FavoriteChange.MOST]. The server ignores them while the reader's favourites are off. */
suspend fun CommunityClient.sendFavorites(items: List<FavoriteChange>) {
    require(items.size <= FavoriteChange.MOST)
    send<Unit>("PUT", "profile/favorites", WireJson.encodeToString(FavoritesBody.serializer(), FavoritesBody(items)), null)
}
