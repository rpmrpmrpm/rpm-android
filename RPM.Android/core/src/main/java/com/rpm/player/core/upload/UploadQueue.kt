package com.rpm.player.core.upload

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Where a queued track's audio comes from. */
@Serializable
sealed interface TrackOrigin {
    /** A song in the phone's music library, by its MediaStore id. */
    @Serializable
    @SerialName("library")
    data class Library(val id: Long) : TrackOrigin

    /** A file the person picked, as the document address the app keeps access to. A file in a picked folder has an
     * address of its own under the folder's. */
    @Serializable
    @SerialName("file")
    data class File(val uri: String) : TrackOrigin
}

/**
 * A track the run has finished with: uploaded, or found already in the account.
 *
 * @property known true when the account already held it and nothing was uploaded.
 * @property copy the stored copy, so a later track with the same audio finds it.
 * @property plays the play counter the file's tags carry ([PlayCounter]), 0 for none.
 * @property playsSent whether [plays] has been sent.
 */
@Serializable
data class DoneTrack(
    val rpmId: String,
    val sha256: String,
    val known: Boolean,
    val copy: StoredCopy,
    val song: SongKey? = null,
    val plays: Int = 0,
    val playsSent: Boolean = false,
)

@Serializable
sealed interface TrackState {
    @Serializable
    @SerialName("waiting")
    data object Waiting : TrackState

    @Serializable
    @SerialName("done")
    data class Done(val track: DoneTrack) : TrackState

    /** A permanent failure is not tried again. */
    @Serializable
    @SerialName("failed")
    data class Failed(val reason: FailReason = FailReason.Cloud_FailUnknown, val permanent: Boolean = false) : TrackState
}

/**
 * One track of the queue.
 *
 * @property id `library:<MediaStore id>`, or `file:` and the SHA-256 of the address, so the same song or file added
 * twice is one track.
 * @property name the file name, used for the title when the tags have none.
 * @property facts what the music library says; for a picked file only its size is known.
 * @property rpmId chosen before cloud/upload/init and kept across launches, so a track the app was stopped in the
 * middle of is sent again under the same id.
 */
@Serializable
data class QueuedTrack(
    val id: String,
    val origin: TrackOrigin,
    val name: String,
    val facts: LibraryFacts? = null,
    val rpmId: String? = null,
    val state: TrackState = TrackState.Waiting,
) {
    constructor(origin: TrackOrigin, name: String, facts: LibraryFacts?) : this(idFor(origin), origin, name, facts)

    /** What the screens call the track before its tags are read. */
    val shownTitle: String get() = facts?.title ?: name

    companion object {
        private const val LIBRARY = "library:"

        fun idFor(origin: TrackOrigin): String = when (origin) {
            is TrackOrigin.Library -> LIBRARY + origin.id
            is TrackOrigin.File -> "file:" + sha256(origin.uri.toByteArray())
        }

        /** The MediaStore id a track id names, or null for a picked file. The screens use it to show the song's
         * cover. */
        fun libraryId(id: String): Long? = if (id.startsWith(LIBRARY)) id.removePrefix(LIBRARY).toLongOrNull() else null
    }
}

/**
 * A playlist from the music library, made again in rpm cloud once its tracks are there.
 *
 * @property sourceId the library's id for the playlist.
 * @property members [QueuedTrack] ids in the playlist's order, with repeats.
 * @property playlistId the playlist's id in rpm cloud, once it is made.
 * @property entries the rpm ids written to it so far.
 */
@Serializable
data class QueuedPlaylist(
    val sourceId: String,
    val name: String,
    val members: List<String>,
    val playlistId: String? = null,
    val entries: List<String> = emptyList(),
)

/**
 * Everything one account has queued for upload from this phone.
 *
 * A field added later gets a default, so a queue that an earlier version wrote is still read. A change that an earlier
 * version could not read raises [VERSION]; such a version then leaves the file alone instead of moving it aside.
 *
 * @property overMobileData the person allowed uploads over mobile data.
 * @property pausedByPerson the person paused the queue; it does not start by itself.
 * @property neededBytes the size of the track that met a full store, so the run knows how much room it waits for.
 * @property pickStart the index of the first track of the newest pick: what one press of Upload added, with what was
 * added while it ran. The screens count from here. Tracks before it are done or failed, so nothing before it is
 * removed and the index stays right.
 * @property written a new value each time [UploadStore] writes the whole queue, so two writes of the same tracks still
 * differ and a change file names exactly one of them. Null in memory.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class UploadQueue(
    val account: String,
    val tracks: List<QueuedTrack> = emptyList(),
    val playlists: List<QueuedPlaylist> = emptyList(),
    val overMobileData: Boolean = false,
    val pausedByPerson: Boolean = false,
    val neededBytes: Long? = null,
    val pickStart: Int = 0,
    @EncodeDefault val version: Int = VERSION,
    val written: String? = null,
) {
    /** The tracks of the newest pick. A [pickStart] past the end (a queue file changed by hand) is an empty pick. */
    val pick: List<QueuedTrack> get() = tracks.subList(pickStart.coerceIn(0, tracks.size), tracks.size)

    val hasWaiting: Boolean get() = tracks.any { it.state == TrackState.Waiting }

    companion object {
        /** The form this version writes, and the newest it reads. */
        const val VERSION = 1
    }
}

/** How the queue's files are read and written. */
internal val QueueJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}
