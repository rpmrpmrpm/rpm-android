package com.rpm.player.phone.upload

import android.annotation.SuppressLint
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.rpm.player.core.R
import com.rpm.player.core.cloud.CloudClient
import com.rpm.player.core.cloud.Shelf
import com.rpm.player.core.diag.Diag
import com.rpm.player.core.library.LibraryState
import com.rpm.player.core.library.ListName
import com.rpm.player.core.library.StarterTracks
import com.rpm.player.core.upload.AccountCloud
import com.rpm.player.core.upload.Holdings
import com.rpm.player.core.upload.QueuedPlaylist
import com.rpm.player.core.upload.QueuedTrack
import com.rpm.player.core.upload.StoreTransfers
import com.rpm.player.core.upload.UploadEngine
import com.rpm.player.core.upload.UploadStore
import com.rpm.player.media.MediaModule
import com.rpm.player.phone.PhoneApplication
import com.rpm.player.phone.settings.AppLanguages
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Uploads from this phone, for the whole app: the signed-in account's [UploadCentre], the phone's music, and the offer
 * to upload music that is new on the phone. The part of the iPhone's `AppModel` that does this. Made with the app,
 * before any screen, because background work can start the process without one.
 */
class UploadDesk(private val app: PhoneApplication) {
    private val services get() = app.services
    private val prefs = app.getSharedPreferences("rpm.upload", android.content.Context.MODE_PRIVATE)
    private val folder: File = app.filesDir

    /** The upload of the signed-in account. Null while no account is signed in, and in a build without the media
     * module, which can upload nothing. */
    var centre by mutableStateOf<UploadCentre?>(null)
        private set

    /** The same upload, for background work, which can start before the stored queue is read ([centreWhenRead]). */
    private val stored = Awaited<UploadCentre>()

    /** The account [centre] belongs to. */
    private var account: String? by mutableStateOf(null)

    val music = PhoneMusic(app, services.scope)

    /** New songs on the phone that rpm offers to upload: the card's tracks. Empty when there is no card. */
    var newMusic by mutableStateOf<List<LibraryItem>>(emptyList())
        private set

    /** "Upload new music without asking", per account, off until the person turns it on. */
    var withoutAsking by mutableStateOf(false)
        private set

    /** What a tap on a notification asked for (`MainActivity.EXTRA_UPLOAD`), until the shell has shown it. */
    var asked by mutableStateOf<String?>(null)

    private var onScreen = false

    fun begin() {
        services.scope.launch {
            services.auth.session.map { it?.userId }.distinctUntilChanged().collect { user -> if (user == null) end() else make(user) }
        }
        services.scope.launch {
            services.ownFace.quota.collect { quota -> if (quota != null) centre?.quotaChanged(quota) }
        }
    }

    private suspend fun make(user: String) {
        if (account == user) return
        stored.reading()
        // A centre of another account ends, so two engines never share a queue file later.
        close()
        if (!MediaModule.isAvailable) {
            Diag.w(UploadBackground.TAG, "this build has no media module, so it uploads nothing")
            stored.known(null)
            return
        }
        // Reads the stored queue, which can be several megabytes.
        val engine = withContext(Dispatchers.IO) { engine(user) }
        if (services.auth.session.value?.userId != user) return
        account = user
        withoutAsking = prefs.getBoolean(WITHOUT_ASKING + user, false)
        val made = UploadCentre(engine, services.scope, { UploadBackground.ask(app, it) }, ::refreshWall)
        centre = made
        stored.known(made)
        if (onScreen) made.cameToScreen()
        services.ownFace.quota.value?.let(made::quotaChanged)
        services.scope.launch { music.read() }
        services.scope.launch { music.releaseFiles(engine.waitingTracks() + music.files?.tracks.orEmpty()) }
    }

    @SuppressLint("HardwareIds") // Not to follow a person: play counts from tags must have the same id after a reinstall.
    private fun engine(user: String): UploadEngine {
        val media = PhoneMedia()
        return UploadEngine(
            account = user,
            // Sends only under its own account.
            cloud = AccountCloud(CloudClient(services.http) { services.auth.accessTokenFor(user) }),
            media = media,
            reader = PhoneReader(app.contentResolver, music.library, media),
            transfers = StoreTransfers(services.http),
            reach = app.account.reach.now,
            store = UploadStore(folder, user),
            work = UploadStore.fileOf(app.cacheDir, user, ".work"),
            playlistLabel = AppLanguages.resources(app).getString(R.string.Upload_PlaylistLabel),
            playsDevice = "import:file-tags:" + Settings.Secure.getString(app.contentResolver, Settings.Secure.ANDROID_ID),
        )
    }

    /**
     * Ends the upload and returns when it has stopped. **Called before the sign-out**: a transfer goes to a signed
     * address and needs no token, so the sign-out alone does not stop it, and the engine would go on working for an
     * account that has left this phone.
     */
    suspend fun end() {
        stored.known(null)
        close()
    }

    /** The signed-in account's upload, for background work. Android can start the process only for that work, and the
     * stored queue is then still being read, so this waits for it, at most [ms]. Null when no account is signed in. */
    suspend fun centreWhenRead(ms: Long): UploadCentre? = stored.within(ms)

    private suspend fun close() {
        val ending = centre
        centre = null
        account = null
        newMusic = emptyList()
        ending?.end()
        if (ending != null) UploadBackground.stop(app)
    }

    // ── the screen ──

    fun cameToScreen() {
        onScreen = true
        centre?.cameToScreen()
        NewMusicWatch.rest(app)
        // The person may have copied, bought or downloaded music, or changed the access in the phone's settings.
        if (centre != null) services.scope.launch { music.read() }
    }

    fun leftScreen() {
        onScreen = false
        centre?.leftScreen()
        NewMusicWatch.arm(app, this)
    }

    // ── starting an upload ──

    /** Starts an upload: the only way the screens start one. The starter tracks leave the wall at once, because they
     * stand in only while no upload from this phone exists ([StarterTracks.shown]). */
    suspend fun upload(tracks: List<QueuedTrack>, playlists: List<QueuedPlaylist> = emptyList()) {
        val centre = centre ?: return
        if (tracks.isEmpty()) return
        centre.upload(tracks, playlists)
        services.library.startersChanged()
    }

    /** "Choose what to upload" from a full store: the tracks picked become the ones that wait. */
    suspend fun choose(tracks: List<QueuedTrack>, playlists: List<QueuedPlaylist>) {
        centre?.choose(tracks, playlists)
    }

    // ── what the collection holds ──

    private fun ownShelf(state: LibraryState = services.library.state.value) = (state as? LibraryState.Ready)?.collection?.takeIf { it.shelf == Shelf.Own }

    /** The own collection's albums and playlists, to mark what the picker's albums, songs and playlists have in it
     * already. Null while another shelf is on the wall or the own one is not read: nothing is marked then. */
    fun held(state: LibraryState = services.library.state.value): HeldMusic? {
        val own = ownShelf(state) ?: return null
        val lists = own.lists.filter { !it.generated }.mapNotNull { (it.name as? ListName.Text)?.text }
        return HeldMusic(own.albums, lists, AppLanguages.resources(app).getString(R.string.Upload_PlaylistLabel))
    }

    /** The library songs a screen showed when the person pressed Upload or Skip. They are not offered as new music
     * later, picked or not. */
    fun noteSeen(items: List<LibraryItem>) {
        val account = account ?: return
        NewMusic(folder, account).noteSeen(items)
        val seen = items.mapTo(HashSet()) { it.id }
        newMusic = newMusic.filter { it.id !in seen }
    }

    /** Upload on the new-music card. */
    fun uploadNewMusic() {
        val items = newMusic
        if (items.isEmpty()) return
        // Noted before anything waits, so a check that runs meanwhile does not offer them again.
        noteSeen(items)
        services.scope.launch { upload(queued(items)) }
    }

    /** Not now on the new-music card: these songs are not offered again. Songs that arrive later are. */
    fun notNow() = noteSeen(newMusic)

    fun changeWithoutAsking(on: Boolean) {
        val account = account ?: return
        withoutAsking = on
        prefs.edit().putBoolean(WITHOUT_ASKING + account, on).apply()
    }

    /** What [checkNewMusic] reads. The screen runs the check whenever this changes. */
    fun newMusicFacts(state: LibraryState): NewMusicCard.Facts {
        val own = ownShelf(state)
        return NewMusicCard.Facts(
            account, music.access == MusicAccess.Granted, music.listing, own != null, !app.settings.welcomed, own?.albums?.sumOf { it.tracks.size } ?: 0,
        )
    }

    /** Looks for songs on the phone that rpm has not asked about and the account does not hold. */
    suspend fun checkNewMusic() {
        val fresh = fresh()
        when (NewMusicCard.offer(fresh.size, ownShelf() != null, !app.settings.welcomed, withoutAsking)) {
            NewMusicCard.Offer.None -> newMusic = emptyList()
            NewMusicCard.Offer.Card -> newMusic = fresh
            NewMusicCard.Offer.UploadNow -> {
                // Noted at once, so the next check does not upload them a second time.
                newMusic = emptyList()
                noteSeen(fresh)
                services.scope.launch { upload(queued(fresh)) }
            }
        }
    }

    /** The songs the check would offer. Empty while the own collection is not read, because the songs the account holds
     * come from it. */
    suspend fun fresh(): List<LibraryItem> {
        val account = account ?: return emptyList()
        val items = music.items ?: return emptyList()
        val own = ownShelf() ?: return emptyList()
        val held = held() ?: return emptyList()
        // Off the main thread: it compares every song of the phone with every track of the account.
        val fresh = withContext(Dispatchers.Default) {
            NewMusic(folder, account).fresh(items, Holdings(own.albums.flatMap { it.tracks }.filterNot { StarterTracks.isStarter(it.rpmId) }), held)
        }
        return if (this.account == account) fresh else emptyList()
    }

    /** Whether rpm has asked this account about the phone's music, so new music may be offered while the app is
     * closed. */
    val hasAsked: Boolean get() = account?.let { NewMusic(folder, it).hasAsked } == true

    /** Reads the account's storage and the own shelf again as tracks land. Another account's shelf on the wall is left
     * alone. */
    private suspend fun refreshWall() {
        services.ownFace.readQuota()
        if (ownShelf() == null) return
        services.library.refresh()
        // The read starts a moment after it is asked for.
        withTimeoutOrNull(READ_STARTS_MS) { services.library.refreshing.first { it } }
        services.library.refreshing.first { !it }
    }

    private companion object {
        const val WITHOUT_ASKING = "upload.withoutAsking."
        const val READ_STARTS_MS = 2_000L
    }
}
