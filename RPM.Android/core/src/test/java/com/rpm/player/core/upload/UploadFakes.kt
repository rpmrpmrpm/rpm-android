package com.rpm.player.core.upload

import com.rpm.player.core.cloud.ByteRange
import com.rpm.player.core.cloud.CloudPlaylist
import com.rpm.player.core.cloud.CloudQuota
import com.rpm.player.core.cloud.CloudTrack
import com.rpm.player.core.cloud.CloudTrackTags
import com.rpm.player.core.cloud.FingerprintReport
import com.rpm.player.core.cloud.PlaylistPut
import com.rpm.player.core.cloud.PlaylistWrite
import com.rpm.player.core.cloud.TrackPlaysEntry
import com.rpm.player.core.cloud.UploadComplete
import com.rpm.player.core.cloud.UploadInit
import com.rpm.player.core.cloud.UploadSlot
import com.rpm.player.core.net.Reach
import java.io.File
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

// Stand-ins for the server, the media module, the sources, the transfers and the network, so the whole sequence runs on
// the JVM. FakeCloud and FakeTransfers write into one log, in the order the calls arrive.

internal fun used(used: Long, of: Long, unlimited: Boolean = false) = CloudQuota(usedBytes = used, quotaBytes = of, unlimited = unlimited)

internal val ROOM = used(0, of = 100_000_000)

internal val FREELY = Reach(isOnline = true, costsData = false, isConstrained = false)
internal val AWAY = Reach(isOnline = false, costsData = true, isConstrained = false)
internal val MOBILE = Reach(isOnline = true, costsData = true, isConstrained = false)

internal fun uploadSlot(tag: String = "") = UploadSlot(
    UploadSlot.Status.Upload, "https://s/sidecar$tag", expiresInSeconds = 900, blobUrl = "https://s/blob$tag", checksumSha256 = "sum",
)

internal fun challengeSlot(nonce: ByteArray, vararg ranges: ByteRange) = UploadSlot(
    UploadSlot.Status.Challenge, "https://s/sidecar", expiresInSeconds = 900, challengeId = "c",
    nonce = Base64.getEncoder().encodeToString(nonce), ranges = ranges.toList(),
)

internal class FakeCloud(private val log: MutableList<String>) : UploadCloud {
    @Volatile var onOwnTracks: suspend () -> List<CloudTrack> = { emptyList() }
    @Volatile var onQuota: suspend () -> CloudQuota = { ROOM }
    @Volatile var onVerify: suspend (List<String>) -> Map<String, Boolean> = { ids -> ids.associateWith { true } }
    @Volatile var onBegin: suspend (UploadInit) -> UploadSlot = { uploadSlot() }
    @Volatile var onComplete: suspend (UploadComplete) -> CloudQuota = { ROOM }
    @Volatile var onArtSlot: suspend () -> String = { "https://s/art" }
    @Volatile var onRenditionStored: suspend () -> Unit = {}
    @Volatile var onPlays: suspend () -> Unit = {}
    @Volatile var onReports: suspend () -> Unit = {}
    @Volatile var onOwnPlaylists: suspend () -> List<CloudPlaylist> = { emptyList() }
    @Volatile var onPutPlaylist: suspend (String, PlaylistWrite) -> PlaylistPut = { _, _ -> PlaylistPut.Written(1) }

    val inits = CopyOnWriteArrayList<UploadInit>()
    val completes = CopyOnWriteArrayList<UploadComplete>()
    val proofs = CopyOnWriteArrayList<List<String>>()
    val plays = CopyOnWriteArrayList<Pair<String, List<TrackPlaysEntry>>>()
    val reports = CopyOnWriteArrayList<List<FingerprintReport>>()
    val playlistsPut = CopyOnWriteArrayList<Pair<String, PlaylistWrite>>()

    override suspend fun ownTracks(): List<CloudTrack> { log += "ownTracks"; return onOwnTracks() }
    override suspend fun quota(): CloudQuota { log += "quota"; return onQuota() }
    override suspend fun verify(rpmIds: List<String>): Map<String, Boolean> {
        log += "verify ${rpmIds.joinToString(",")}"
        return onVerify(rpmIds)
    }
    override suspend fun beginUpload(request: UploadInit): UploadSlot { log += "begin"; inits += request; return onBegin(request) }
    override suspend fun prove(challengeId: String, answers: List<String>) { log += "prove"; proofs += answers }
    override suspend fun completeUpload(request: UploadComplete): CloudQuota { log += "complete"; completes += request; return onComplete(request) }
    override suspend fun artSlot(key: String, contentType: String): String { log += "artSlot"; return onArtSlot() }
    override suspend fun renditionSlot(rpmId: String, rate: Int): String { log += "renditionSlot $rate"; return "https://s/rendition/$rate" }
    override suspend fun renditionStored(rpmId: String, rate: Int) { log += "renditionStored $rate"; onRenditionStored() }
    override suspend fun sendLoudness(rpmId: String, lufs: Double, truePeak: Double) { log += "loudness" }
    override suspend fun reportFingerprints(items: List<FingerprintReport>) { log += "reports ${items.size}"; onReports(); reports += items }
    override suspend fun sendPlays(deviceId: String, rows: List<TrackPlaysEntry>) { log += "plays ${rows.size}"; plays += deviceId to rows; onPlays() }
    override suspend fun ownPlaylists(): List<CloudPlaylist> { log += "ownPlaylists"; return onOwnPlaylists() }
    override suspend fun putPlaylist(playlistId: String, write: PlaylistWrite): PlaylistPut {
        log += "putPlaylist ${write.name}"
        playlistsPut += playlistId to write
        return onPutPlaylist(playlistId, write)
    }
}

internal class FakeTransfers(private val log: MutableList<String>) : Transfers {
    /** Called for each PUT before it is logged as done; throw to fail it. */
    @Volatile var on: suspend (String) -> Unit = {}
    val sent = ConcurrentHashMap<String, ByteArray>()

    override suspend fun put(file: File, address: String, contentType: String, checksum: String?, progress: (Double) -> Unit) {
        on(address)
        sent[address] = file.readBytes()
        log += "PUT $address" + (checksum?.let { " $it" } ?: "")
        progress(1.0)
    }
}

internal class FakeMedia : UploadMedia {
    /** The canonical copy's bytes and hash for each source file name; "a" x 64 over three bytes by default. */
    val copies = ConcurrentHashMap<String, Pair<ByteArray, String>>()
    val canonicalCalls = AtomicInteger()
    @Volatile var failure: Exception? = null
    @Volatile var print = Fingerprint(emptyList(), 0.0)
    @Volatile var onRendition: suspend (Int) -> Unit = {}

    override suspend fun canonical(source: File, output: File): CanonicalCopy {
        canonicalCalls.incrementAndGet()
        failure?.let { throw it }
        val (bytes, hash) = copies[source.name] ?: (byteArrayOf(1, 2, 3) to "a".repeat(64))
        output.writeBytes(bytes)
        return CanonicalCopy(output, hash, bytes.size.toLong())
    }

    override suspend fun tags(file: File) = FileTags()
    override suspend fun fingerprint(file: File) = print
    override suspend fun rendition(file: File, output: File, kilobits: Int, seconds: Double) {
        onRendition(kilobits)
        output.writeBytes(byteArrayOf(kilobits.toByte()))
    }
    override suspend fun loudness(file: File) = Loudness(-14.5, 0.9)
    override suspend fun jpeg(picture: Picture): Picture? = if (picture.bytes.size > 1) Picture(byteArrayOf(-1, -40, -1), "image/jpeg") else null
}

/** Gives each queued track a small file and the tags set for it. */
internal class FakeReader : TrackReader {
    class Source(
        var tags: TrackTags = TrackTags(TagField.Title to TagValue.Text("Song"), TagField.Artist to TagValue.Text("ABBA")),
        var cover: Picture? = null,
        var plays: Int = 0,
        var failure: Exception? = null,
    )

    private val sources = ConcurrentHashMap<String, Source>()
    val prepares = CopyOnWriteArrayList<String>()
    val closes = AtomicInteger()
    @Volatile var onPrepare: suspend (String) -> Unit = {}

    fun set(id: String, change: Source.() -> Unit) = sources.getOrPut(id) { Source() }.change()

    override suspend fun prepare(track: QueuedTrack, folder: File): PreparedTrack {
        prepares += track.id
        onPrepare(track.id)
        val source = sources[track.id] ?: Source()
        source.failure?.let { throw it }
        val file = File(folder, track.name).apply { writeBytes(ByteArray(8) { it.toByte() }) }
        return PreparedTrack(file, ".m4a", 8, source.tags, source.cover, source.plays) { closes.incrementAndGet() }
    }
}

/** One engine with its fakes and a fresh folder. */
internal class Rig {
    val log = CopyOnWriteArrayList<String>()
    val cloud = FakeCloud(log)
    val transfers = FakeTransfers(log)
    val media = FakeMedia()
    val reader = FakeReader()
    val reach = MutableStateFlow(FREELY)
    val clock = AtomicLong(1_800_000_000_000)
    val folder: File = Files.createTempDirectory("engine").toFile().apply { deleteOnExit() }
    val store = UploadStore(folder, "acc-1")
    val work = File(folder, "work")
    val sleeps = CopyOnWriteArrayList<Long>()
    private val ids = AtomicInteger()

    fun engine() = UploadEngine(
        account = "acc-1", cloud = cloud, media = media, reader = reader, transfers = transfers, reach = reach,
        store = store, work = work, playlistLabel = "this phone", playsDevice = "import:file-tags:phone",
        now = clock::get, sleep = { sleeps += it }, mint = { "new-id-${ids.incrementAndGet()}" },
    )

    /** Starts the stored queue on an engine in the foreground and returns when the run has ended. */
    suspend fun run(engine: UploadEngine = engine()): UploadEngine {
        engine.setPermit(true)
        engine.start()
        engine.settled()
        return engine
    }

    /** Queues the tracks, as an earlier launch would have left them. */
    fun queue(vararg tracks: QueuedTrack, playlists: List<QueuedPlaylist> = emptyList()) =
        store.save(UploadQueue("acc-1", tracks.toList(), playlists))

    fun stored(): UploadQueue = UploadStore(folder, "acc-1").load()
    fun state(id: String): TrackState? = stored().tracks.firstOrNull { it.id == id }?.state
    fun done(id: String): DoneTrack? = (state(id) as? TrackState.Done)?.track
    fun workFiles(): List<String> = work.list().orEmpty().toList()

    /** The calls after the run's start (the listing and the quota). */
    fun steps(): List<String> = log.filter { it != "ownTracks" && it != "quota" }

    /** A song with audio of its own, on the record named, so no two songs are the same track. */
    fun song(id: Long, album: String = "Arrival", track: Int = id.toInt(), plays: Int = 0): QueuedTrack {
        val queued = libraryTrack(id, "Song $id", album, track)
        reader.set(queued.id) {
            tags = onArrival(track, album, "Song $id")
            this.plays = plays
        }
        media.copies[queued.name] = byteArrayOf(id.toByte()) to (id % 10).toString().repeat(64)
        return queued
    }

    /** A song with the default audio ("a" x 64). */
    fun arrival(id: Long = 1, track: Int = 1): QueuedTrack = libraryTrack(id, track = track).also { reader.set(it.id) { tags = onArrival(track) } }
}

internal fun libraryTrack(id: Long, title: String = "Song", album: String? = "Arrival", track: Int = 1) = QueuedTrack(
    TrackOrigin.Library(id), "$title.m4a",
    LibraryFacts(title = title, artist = "ABBA", albumArtist = "ABBA", album = album, trackNumber = track, duration = 200.0, fileExtension = ".m4a", bytes = 3),
)

/** The tags of a song on ABBA's Arrival, as the reader would give them. */
internal fun onArrival(track: Int = 1, album: String = "Arrival", title: String = "Song") = TrackTags(
    TagField.Title to TagValue.Text(title), TagField.Artist to TagValue.Text("ABBA"), TagField.AlbumArtist to TagValue.Text("ABBA"),
    TagField.Album to TagValue.Text(album), TagField.TrackNumber to TagValue.Whole(track), TagField.DurationSeconds to TagValue.Real(200.0),
)

/** A copy the account stores of the test audio, on ABBA's record with the given name. */
internal fun stored(rpmId: String, album: String = "Arrival", track: Int = 1, sha256: String = "a".repeat(64), seconds: Double = 200.0, title: String = "Song") =
    CloudTrack(rpmId, sha256, title = title, artist = "ABBA", album = album, tags = CloudTrackTags(durationSeconds = seconds, trackNumber = track, albumArtist = "ABBA"))

internal fun isBlob(address: String) = address.substringAfterLast('/').startsWith("blob")

/** Runs a test on real threads, for at most 20 seconds. */
internal fun onThreads(body: suspend () -> Unit) = runBlocking(Dispatchers.Default) { withTimeout(20_000) { body() } }

/** Polls until the engine's snapshot meets the condition. */
internal suspend fun until(engine: UploadEngine, condition: (UploadSnapshot) -> Boolean): UploadSnapshot = withTimeout(5_000) {
    while (true) {
        val now = engine.snapshot()
        if (condition(now)) return@withTimeout now
        delay(2)
    }
    @Suppress("UNREACHABLE_CODE") error("")
}

internal suspend fun waitUntil(condition: () -> Boolean) = withTimeout(5_000) { while (!condition()) delay(2) }
