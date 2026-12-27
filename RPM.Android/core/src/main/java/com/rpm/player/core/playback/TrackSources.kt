package com.rpm.player.core.playback

import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import com.rpm.player.core.cloud.Shelf
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import com.rpm.player.core.cloud.CloudTrack
import com.rpm.player.core.cloud.LinkedState
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import com.rpm.player.core.home.Computers
import com.rpm.player.core.home.HeldCatalog
import com.rpm.player.core.home.HomeCatalogs
import com.rpm.player.core.home.PeerRefused
import com.rpm.player.core.home.PeerTrack
import com.rpm.player.core.home.PeerWire
import com.rpm.player.core.library.StarterTracks
import com.rpm.player.core.net.escapeSegment
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Where a track's bytes come from. */
sealed interface TrackSource {
    data class Computer(val key: String) : TrackSource
    data object Cloud : TrackSource

    /** A file on this device: a download ([LocalCopies]). */
    data class Local(val file: java.io.File) : TrackSource

    /** A file inside the app, under its assets: a starter track ([StarterTracks]). */
    data class Bundled(val asset: String) : TrackSource
}

/**
 * Chooses, for each track, the computer or the cloud, and keeps that choice until the playback service
 * moves past the track ([keepOnly]) or starts it over from the cloud ([useCloud]). Media3 opens a
 * track again for a seek or a retry, at a byte offset into the file it is decoding. The computer's
 * file (the original, FLAC for most of the library) and the cloud's file (AAC) are different files,
 * so every open for one decoder must reach the same one. A seek back to 0:00 reuses the decoder too,
 * so not even an open at byte 0 chooses again.
 *
 * A file on this device is chosen first, when the track is the person's own and was downloaded ([copies]). It plays
 * with no network and costs no data. Otherwise a computer is chosen when it is paired, on the network, not failed
 * recently, holds the track, and the track's format plays here; otherwise the cloud.
 *
 * The cloud is asked for the rate the settings chose, except that the original is not asked for a track whose original
 * this device does not decode: by its catalogue row ([decodesOriginal]), or because this device was given it once and
 * could not decode it ([undecodable]). That track is asked for at the top AAC rung, as on the iPhone. A computer
 * serves the original too, so it is not chosen for such a track either.
 */
class TrackSources(
    private val computers: Computers,
    private val catalogs: HomeCatalogs,
    private val streamLinks: StreamLinks,
    /** Whether the FFmpeg extension is in this build and decodes ALAC, AC-3 and E-AC-3. */
    private val extension: Boolean,
    /** The rate the app's settings ask the cloud for. */
    private val rate: StreamRate = StreamRate(PlaybackService.STREAM_KILOBITS),
    /** The tracks downloaded to this device. None on the TV. */
    private val copies: LocalCopies = LocalCopies.None,
    /** The cloud catalogue's row for a track, when the app has its shelf loaded, or null. Its file type and codec say
     * whether this device decodes the original. */
    private val catalogued: (TrackRef) -> CloudTrack? = { null },
) {
    /** Keyed by media id, so the same track on two shelves is two choices. */
    private val chosen = ConcurrentHashMap<String, TrackSource>()

    /**
     * Tracks whose original this device was given and could not decode, by media id, for as long as the app runs: the
     * iPhone's `FoundUndecodable`. The catalogue can be silent or wrong, and a device can lack a decoder the catalogue
     * cannot know about (a build without the FFmpeg extension), so the player finds out from the decoder and notes it
     * here ([undecodable]). Every later open of the track then asks the cloud for its AAC copy at once.
     */
    private val found: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * The rate each cloud track was first opened at, kept for as long as its source choice. A seek opens the track again
     * at a byte offset into the file being decoded, and another rate is another file, so a rate changed in the settings
     * reaches the next track and not the one under way.
     */
    private val rates = ConcurrentHashMap<String, Int>()

    private val servedNow = MutableStateFlow<Map<String, Int>>(emptyMap())

    /**
     * The rate each track was last opened at, by media id, as the player's seek bar shows it: what the cloud said it
     * sends (which can be lower than the rate asked for), the rate a download was made at, and the original for a
     * computer's file. A track whose rate is not known, and a starter track, is not in it. It is the iPhone's
     * `playingKilobits`.
     */
    val served: StateFlow<Map<String, Int>> = servedNow.asStateFlow()

    private fun noteServed(mediaId: String, kilobits: Int?) {
        servedNow.update { if (kilobits == null) it - mediaId else it + (mediaId to kilobits) }
    }

    fun sourceOf(mediaId: String): TrackSource? = chosen[mediaId]

    /** The track failed from a computer or from its file and starts over (the service prepares it again). Every
     * open of the new decoder reaches the cloud. */
    fun useCloud(mediaId: String) {
        chosen[mediaId] = TrackSource.Cloud
        rates.remove(mediaId)
    }

    /** Keeps only the choices for [mediaIds] (the item playing and the one Media3 may be loading next). */
    fun keepOnly(mediaIds: Set<String>) {
        chosen.keys.retainAll(mediaIds)
        rates.keys.retainAll(mediaIds)
        servedNow.update { it.filterKeys(mediaIds::contains) }
    }

    /** The source chosen for [ref], choosing now if none is held. */
    fun choice(ref: TrackRef): TrackSource = chosen.getOrPut(ref.mediaId) {
        choose(ref).also { com.rpm.player.core.diag.Diag.d(TAG, "${ref.mediaId} from $it") }
    }

    /** The address to open [ref] at, from [source]. Blocking; called on a loader thread. */
    fun address(source: TrackSource, ref: TrackRef): StreamLink {
        val link = open(source, ref)
        noteServed(
            ref.mediaId,
            when (source) {
                // A computer serves the file itself.
                is TrackSource.Computer -> AudioLadder.ORIGINAL
                TrackSource.Cloud -> rates[ref.mediaId]?.let { asked -> streamLinks.servedKilobits(ref, asked) ?: asked }
                is TrackSource.Local -> copies.kilobitsOf(ref.rpmId)
                is TrackSource.Bundled -> null
            },
        )
        return link
    }

    private fun open(source: TrackSource, ref: TrackRef): StreamLink {
        return when (source) {
            is TrackSource.Computer -> {
                // Chosen earlier. If the computer has gone since, the open fails and the service starts the
                // track over from the cloud.
                val computer = computers.usable(source.key) ?: throw IOException("computer ${source.key} is away")
                val token = runBlocking { computers.token(computer) }
                // A ticket for this one track, not the token: the player does not pin the computer's key, so
                // this URL is what someone on the network could read (PeerWire.mediaTicket).
                StreamLink(
                    computer.base + PeerWire.TRACK_ROUTE + escapeSegment(ref.rpmId) +
                        "?s=" + Uri.encode(PeerWire.mediaHandle(token)) +
                        "&t=" + Uri.encode(PeerWire.mediaTicket(token, PeerWire.TRACK_ROUTE, ref.rpmId)),
                )
            }
            TrackSource.Cloud -> cloudLink(ref)
            is TrackSource.Local -> StreamLink(Uri.fromFile(source.file).toString())
            is TrackSource.Bundled -> StreamLink("asset:///" + source.asset)
        }
    }

    /**
     * The signed address of [ref] in the cloud. A linked track that does not play here is refused before anything is
     * signed, and one the cloud will not sign is refused with the cloud's reason. Both throw [LinkedNotPlayed], which
     * names the track, so the playback service can say why and pass over it.
     */
    private fun cloudLink(ref: TrackRef): StreamLink {
        val row = catalogued(ref)
        linkedRefusal(ref, row)?.let { throw LinkedNotPlayed(ref.mediaId, it, row?.provider) }
        return try {
            streamLinks.resolveBlocking(ref, kilobits = rates.getOrPut(ref.mediaId) { asked(ref, row) })
        } catch (e: com.rpm.player.core.cloud.ApiException.LinkedRefused) {
            throw LinkedNotPlayed(ref.mediaId, PlaybackFailure.linked(e.refusal), row?.provider)
        }
    }

    /** Why the linked track [row] does not play on this device as far as its catalogue row says, or null: for the
     * track lists, which dim it, and the downloads, which leave out one that does not decode. See the companion's
     * [linkedRefusal]. */
    fun refusalOf(row: CloudTrack): PlaybackFailure? = linkedRefusal(row, extension, refusedHere = false)

    /** Why the linked track [ref] does not play here, before anything is signed, or null. See the companion's
     * [linkedRefusal]; a track whose original the decoder refused here ([undecodable]) counts as not decoding. */
    private fun linkedRefusal(ref: TrackRef, row: CloudTrack?): PlaybackFailure? =
        row?.let { linkedRefusal(it, extension, refusedHere = ref.mediaId in found) }

    /** The rate to ask the cloud for [ref]: the setting, or the top AAC rung when this device does not decode the
     * original. A row the app has not loaded says nothing, and the original is asked for; the decoder then finds out.
     *
     * A linked track is always asked for as the original: the cloud has no other copy of it, and answers with the
     * original whatever is asked. Asked at a lower rate, the answer (rate 0) would read as a stand-in for that rate, and
     * [StreamLinks] would sign it again every two minutes. */
    private fun asked(ref: TrackRef, row: CloudTrack?): Int {
        if (row?.isLinked == true) return AudioLadder.ORIGINAL
        val setting = rate.kilobits
        if (setting != AudioLadder.ORIGINAL) return setting
        val decodes = ref.mediaId !in found &&
            row?.let { decodesOriginal(it, extension) } != false
        return AudioLadder.asked(setting, decodes)
    }

    /**
     * This device could not decode what [mediaId] was opened at. When that was an original (a computer's file, a
     * download, or the cloud's original), the track is noted and the cloud chosen for it, and the answer is true: open
     * it again, and the cloud's AAC copy is asked for. Otherwise (the cloud's AAC copy, a starter track, a track not
     * opened yet) nothing changes and the answer is false: the failure stands.
     */
    fun undecodable(mediaId: String): Boolean {
        val original = when (chosen[mediaId]) {
            is TrackSource.Computer, is TrackSource.Local -> true
            TrackSource.Cloud -> rates[mediaId] == AudioLadder.ORIGINAL
            is TrackSource.Bundled, null -> false
        }
        if (!original) return false
        found.add(mediaId)
        useCloud(mediaId)
        com.rpm.player.core.diag.Diag.d(TAG, "$mediaId does not decode here; its AAC copy is asked for")
        return true
    }

    /** A track on a shelf another account shares always plays from the cloud: the computers on this
     * network hold the person's own music, not the owner's. A starter track is in the app and nowhere else.
     * A computer serves the original, so it is not chosen for a track whose original did not decode here. */
    private fun choose(ref: TrackRef): TrackSource {
        if (ref.shelf != Shelf.Own) return TrackSource.Cloud
        StarterTracks.assetOf(ref.rpmId)?.let { return TrackSource.Bundled(it) }
        copies.fileOf(ref.rpmId)?.let { return TrackSource.Local(it) }
        if (ref.mediaId in found) return TrackSource.Cloud
        return HeldCatalog.nasFirst(catalogs.here.value.values).firstOrNull { catalog ->
            catalog.tracks[ref.rpmId]?.let { playsHere(it, extension) } == true && computers.usable(catalog.computer) != null
        }?.let { TrackSource.Computer(it.computer) } ?: TrackSource.Cloud
    }

    /** A failed address, open or read. A 401 drops the computer's token. Anything else marks the computer
     * as away, so the next choice is the cloud. This includes a 403 from the session: the computer no
     * longer trusts the TV. */
    fun failed(source: TrackSource, error: IOException) {
        val key = (source as? TrackSource.Computer)?.key ?: return
        val status = (error as? HttpDataSource.InvalidResponseCodeException)?.responseCode ?: (error as? PeerRefused)?.status
        if (status == 401) {
            computers.discovery.found.value[key]?.let(computers::forgetToken)
        } else {
            computers.markAway(key)
        }
    }

    companion object {
        /** Where each choice is logged, for `adb logcat -s rpm.sources`. */
        private const val TAG = "rpm.sources"

        /** File types Media3 reads without the FFmpeg extension. */
        private val CONTAINERS = setOf("flac", "mp3", "m4a", "m4b", "mp4", "aac", "ogg", "oga", "opus", "wav")

        /** Words in a codec text that name a format only the FFmpeg extension decodes here: ALAC, AC-3 and E-AC-3. TagLib
         * names the MP4 sample entry ("MPEG-4 Audio (alac)", "MPEG-4 Audio (ec-3)"); other readers write the name out
         * ("Apple Lossless", "Dolby Digital Plus", "E-AC-3", "ATSC A/52"). The iPhone's `PlaysHere.dolby`, and ALAC. */
        private val NEEDS_EXTENSION = listOf(
            "alac", "apple lossless", "ac-3", "ac3", "ac 3", "ec-3", "eac3", "dolby", "enhanced ac", "a/52", "a52",
        )

        /** Whether this TV can decode the computer's file: its container, and, for ALAC, AC-3 or E-AC-3, only with the
         * FFmpeg [extension]. A track that does not play here plays from the cloud's AAC instead. */
        fun playsHere(track: PeerTrack, extension: Boolean): Boolean = decodesOriginal(track.path, track.codec, extension)

        /** Whether this device decodes a catalogue row's original: by its file type (the tag, else its path) and its
         * codec. */
        fun decodesOriginal(row: CloudTrack, extension: Boolean): Boolean =
            decodesOriginal(row.tags?.extension?.takeIf(String::isNotBlank) ?: row.relativePath, row.tags?.codecDescription, extension)

        /**
         * Why the linked track [row] does not play on this device, known before anything is signed, or null when it
         * may play (or is not linked). Its provider needs a new sign-in, or its format does not decode here: a linked
         * file has no copy made by rpm, so there is no AAC copy to fall back on. [refusedHere] says the decoder already
         * refused it on this device. The track lists, the downloads and the player all ask this, so they agree.
         */
        fun linkedRefusal(row: CloudTrack, extension: Boolean, refusedHere: Boolean): PlaybackFailure? {
            if (!row.isLinked) return null
            if (row.state == LinkedState.NeedsSignin) return PlaybackFailure.LinkedNeedsSignin
            if (refusedHere || !decodesOriginal(row, extension)) return PlaybackFailure.LinkedNotHere
            return null
        }

        /**
         * Whether this device decodes an original file as it is, without a copy made by the cloud: the iPhone's
         * `PlaysHere.decodes`. [file] is the file's type or its path ("m4a", ".m4a", "Album/01 Song.m4a"); a file
         * whose type is not known does not play here. [codec] is the catalogue's codec text, null when not known.
         */
        fun decodesOriginal(file: String?, codec: String?, extension: Boolean): Boolean {
            val name = file?.trim()?.lowercase().orEmpty()
            val type = if ('.' in name) name.substringAfterLast('.') else name
            if (type !in CONTAINERS) return false
            if (extension) return true
            val said = codec?.lowercase().orEmpty()
            return NEEDS_EXTENSION.none { it in said }
        }

        /**
         * Whether a playback error says this device cannot play the format it was given (no decoder, a decoder that
         * would not start or refused the stream, an output that would not take the encoded audio, a container no
         * extractor reads), and not that the network, the store or the file failed. Such a track is played from the
         * cloud's AAC copy instead ([undecodable]).
         */
        fun refusedHere(errorCode: Int): Boolean = errorCode in REFUSALS

        private val REFUSALS = setOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        )

        /** Whether the FFmpeg extension loaded and decodes the three formats it was built for. */
        fun extensionDecodes(): Boolean = try {
            FfmpegLibrary.isAvailable() &&
                listOf(MimeTypes.AUDIO_ALAC, MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_E_AC3).all(FfmpegLibrary::supportsFormat)
        } catch (_: Throwable) {
            false
        }
    }
}

/**
 * Opens `rpm-cloud://track/<rpmId>` at the source [TrackSources] chose for the track, through one client
 * that pins each computer's key and checks every other host the ordinary way. A computer's failure, at
 * the open or in the middle of a read, is reported so the next choice avoids it.
 */
@OptIn(UnstableApi::class)
class SourcedDataSource(
    private val upstream: DataSource,
    /** Opens a stored object in the cloud, which answers sooner than anything else [upstream] opens. */
    private val stored: DataSource,
    private val sources: TrackSources,
    /** Opens a downloaded track's file, and a starter track in the app's assets. The network source opens neither
     * address. */
    private val files: DataSource,
) : DataSource {

    private var source: TrackSource? = null

    /** The source the last open went to, which every read and the close go to as well. */
    private var reading: DataSource = upstream

    /** The live encode this item was opened at, and the track it is for. Media3 makes one data source per item, and
     * every later open of it (a seek, a resume, a start over) goes to the same encode ([LiveEncodeSource]). */
    private var live: Pair<TrackRef, LiveEncodeSource>? = null

    override fun open(dataSpec: DataSpec): Long {
        val ref = CloudTrackUri.ref(dataSpec.uri)
        if (ref == null) {
            source = null
            reading = upstream
            return upstream.open(dataSpec)
        }
        val chosen = sources.choice(ref)
        source = chosen
        live?.takeIf { it.first == ref && chosen == TrackSource.Cloud }?.let { (_, encode) ->
            reading = encode
            return encode.open(dataSpec)
        }
        val address = try {
            sources.address(chosen, ref)
        } catch (e: Exception) {
            val failure = e as? IOException ?: IOException("could not reach a source for ${ref.mediaId}", e)
            sources.failed(chosen, failure)
            throw failure
        }
        // A live encode is read through drops, taken up where it broke off, and seeked by second (LiveEncodeSource).
        reading = when {
            chosen is TrackSource.Local || chosen is TrackSource.Bundled -> files
            address.live -> LiveEncodeSource(upstream, address.url).also { live = ref to it }
            chosen == TrackSource.Cloud -> stored
            else -> upstream
        }
        return try {
            reading.open(dataSpec.withUri(Uri.parse(address.url)))
        } catch (e: IOException) {
            sources.failed(chosen, e)
            throw e
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = try {
        reading.read(buffer, offset, length)
    } catch (e: IOException) {
        source?.let { sources.failed(it, e) }
        throw e
    }

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
        stored.addTransferListener(transferListener)
        files.addTransferListener(transferListener)
    }

    override fun getUri(): Uri? = reading.uri

    override fun getResponseHeaders(): Map<String, List<String>> = reading.responseHeaders

    override fun close() = reading.close()

    class Factory(
        private val upstream: DataSource.Factory,
        private val stored: DataSource.Factory,
        private val sources: TrackSources,
        private val files: DataSource.Factory,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = SourcedDataSource(upstream.createDataSource(), stored.createDataSource(), sources, files.createDataSource())
    }
}
