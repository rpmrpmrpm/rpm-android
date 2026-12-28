package com.rpm.player.phone.shell

import com.rpm.player.core.upload.UploadAlbums
import com.rpm.player.phone.upload.AboveChrome
import com.rpm.player.phone.upload.LibraryUpload
import com.rpm.player.phone.upload.LocalUploadAlbums
import com.rpm.player.phone.upload.NewMusicDim
import com.rpm.player.phone.upload.UploadLayer
import com.rpm.player.phone.upload.UploadStrip
import com.rpm.player.phone.upload.rememberUploadSheets
import com.rpm.player.phone.upload.rememberUploadShows
import com.rpm.player.phone.coach.CoachTargets
import com.rpm.player.phone.coach.LocalCoachTargets
import com.rpm.player.phone.coach.coachTarget
import com.rpm.player.phone.coach.CoachMark
import com.rpm.player.phone.coach.CoachHint
import com.rpm.player.phone.coach.CoachFinale
import com.rpm.player.phone.coach.Welcome
import com.rpm.player.phone.coach.WelcomeSupport
import com.rpm.player.phone.coach.debugWelcomePage
import com.rpm.player.phone.coach.rememberSample
import com.rpm.player.phone.design.HoldMenus
import com.rpm.player.phone.design.HoldMenuLayer
import com.rpm.player.phone.design.LocalHoldMenus
import com.rpm.player.phone.home.Holds
import com.rpm.player.phone.home.LocalHolds
import com.rpm.player.phone.home.QuickRef
import com.rpm.player.phone.library.PlayedLately
import com.rpm.player.core.library.DecadeArticle
import com.rpm.player.core.library.isExplicit
import com.rpm.player.core.library.StarterTracks
import androidx.compose.runtime.produceState
import com.rpm.player.core.cloud.FeedItem
import com.rpm.player.core.cloud.Notice
import com.rpm.player.core.cloud.Post
import com.rpm.player.phone.profile.LocalSampleFaces
import com.rpm.player.phone.profile.BadgeUnlocked
import com.rpm.player.phone.profile.FeedIntro
import com.rpm.player.phone.profile.FeedNotes
import com.rpm.player.core.cloud.personByUsername
import com.rpm.player.phone.profile.FeedScreen
import com.rpm.player.phone.profile.LocalMentionOpener
import com.rpm.player.phone.profile.ProfileSetup
import com.rpm.player.phone.profile.FeedBook
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.drop
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.Player
import com.rpm.player.core.R
import com.rpm.player.core.Services
import com.rpm.player.core.library.LibraryState
import com.rpm.player.core.cloud.CloudTrack
import com.rpm.player.core.cloud.Shelf
import com.rpm.player.core.downloads.DownloadBook
import com.rpm.player.core.library.ArtistWallItem
import com.rpm.player.core.library.MarkedSongs
import com.rpm.player.core.library.CloudAlbum
import com.rpm.player.core.library.GenreWallItem
import com.rpm.player.core.library.TrackList
import com.rpm.player.core.library.listName
import com.rpm.player.core.playback.Queued
import com.rpm.player.core.playback.TrackRef
import com.rpm.player.core.playback.tune
import com.rpm.player.core.playback.startRadio
import com.rpm.player.core.playback.queueOf
import com.rpm.player.core.playback.QueueQuestion
import com.rpm.player.core.playback.QueueStart
import com.rpm.player.core.playback.Replacing
import com.rpm.player.core.playback.Tapped
import com.rpm.player.core.playback.insertNext
import com.rpm.player.core.playback.replacing
import com.rpm.player.core.playback.start
import com.rpm.player.core.library.Filed
import com.rpm.player.phone.design.ActionSheet
import com.rpm.player.phone.design.Backdrop
import com.rpm.player.phone.design.LocalOverChrome
import com.rpm.player.phone.design.LocalTopTaps
import com.rpm.player.phone.design.TopTaps
import com.rpm.player.phone.design.OverChromeHost
import com.rpm.player.phone.design.OverChromeLayer
import com.rpm.player.phone.design.DialogKey
import com.rpm.player.phone.design.KeyRole
import com.rpm.player.phone.library.LocalSongMenu
import com.rpm.player.phone.library.PlaylistPickSheet
import com.rpm.player.phone.library.SongMenu
import com.rpm.player.phone.library.SongMenuLayer
import com.rpm.player.phone.library.SongMenuShown
import com.rpm.player.phone.library.UpNext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalContext
import com.rpm.player.core.playback.rememberNowPlaying
import com.rpm.player.phone.PhoneSettings
import com.rpm.player.phone.design.GlassButton
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.backdropSource
import com.rpm.player.phone.design.rememberBackdrop
import com.rpm.player.phone.design.system
import com.rpm.player.phone.home.HomeActions
import com.rpm.player.phone.home.HomePage
import com.rpm.player.phone.home.LibraryPicker
import com.rpm.player.phone.home.ShelfRow
import com.rpm.player.phone.library.LibraryMode
import com.rpm.player.phone.library.WallReading
import com.rpm.player.phone.library.AlbumPage
import com.rpm.player.phone.library.AlbumCreditsRead
import com.rpm.player.phone.library.ArtistPage
import com.rpm.player.phone.library.GenrePage
import com.rpm.player.phone.radio.LocalStationHolds
import com.rpm.player.phone.radio.RadioHome
import com.rpm.player.phone.radio.RadioPage
import com.rpm.player.phone.radio.StationGroupPage
import com.rpm.player.phone.radio.StationHolds
import com.rpm.player.phone.radio.groupOf
import com.rpm.player.phone.radio.othersThan
import com.rpm.player.phone.settings.SettingsTab
import com.rpm.player.phone.supporter.SupporterNudge
import com.rpm.player.phone.supporter.SupporterNudgeCard
import com.rpm.player.phone.supporter.SupporterNudgeWatch
import com.rpm.player.phone.supporter.SupporterSheet
import com.rpm.player.phone.profile.ListeningShare
import com.rpm.player.phone.design.LocalSongCovers
import com.rpm.player.phone.profile.NoticeOpener
import com.rpm.player.phone.profile.Notices
import com.rpm.player.phone.profile.PersonPage
import com.rpm.player.phone.profile.ProfileScreen
import com.rpm.player.phone.profile.plain
import com.rpm.player.phone.profile.FavoritesPublisher
import com.rpm.player.phone.profile.LocalProfileMusic
import com.rpm.player.phone.profile.ProfileMusic
import com.rpm.player.phone.profile.RecommendPicker
import com.rpm.player.phone.profile.RecommendSheet
import com.rpm.player.phone.profile.RecommendSources
import com.rpm.player.phone.profile.Recommender
import com.rpm.player.core.cloud.FavoriteChange
import com.rpm.player.core.cloud.Recommend
import com.rpm.player.core.library.SongSearch
import com.rpm.player.core.radio.RadioStation
import com.rpm.player.core.radio.StationGroup
import com.rpm.player.phone.profile.reportCounts
import com.rpm.player.core.cloud.FeedReview
import com.rpm.player.core.cloud.ProfileSample
import com.rpm.player.core.cloud.ProfileBadges
import com.rpm.player.core.cloud.Song
import com.rpm.player.core.cloud.Presence
import com.rpm.player.phone.ui.LocalPlaybackMoving
import com.rpm.player.phone.ui.LocalPlayingNow
import com.rpm.player.phone.ui.PlayingNow
import com.rpm.player.core.cloud.stampPresence
import com.rpm.player.phone.player.NowPlayingSheet
import com.rpm.player.phone.player.LandscapeStyle
import com.rpm.player.phone.player.OnListeningEnded
import com.rpm.player.phone.player.PutAwayWhenPlayedOut
import com.rpm.player.phone.player.rememberPlayerWiring
import com.rpm.player.phone.library.LibraryPage
import com.rpm.player.core.frames.FramedList
import com.rpm.player.phone.library.WallStanding
import com.rpm.player.core.library.CoverIndex
import com.rpm.player.core.library.Home
import com.rpm.player.core.library.Walls
import com.rpm.player.core.library.shelf
import com.rpm.player.phone.library.PlaylistPage
import com.rpm.player.phone.library.RereadListsOnReturn
import com.rpm.player.phone.library.rememberPlaylistWrites
import com.rpm.player.phone.library.QueuePage
import com.rpm.player.phone.library.RecordArtists
import com.rpm.player.phone.library.ReviewWalls
import com.rpm.player.phone.library.ArtistPostsBook
import com.rpm.player.phone.player.rememberQueue
import com.rpm.player.phone.signin.SignIn
import com.rpm.player.phone.signin.SignInScreen
import com.rpm.player.phone.ui.RecordSpinner
import com.rpm.player.phone.ui.VinylGround
import com.rpm.player.phone.downloads.DownloadsPage
import com.rpm.player.phone.downloads.FollowDownloadedLists
import com.rpm.player.phone.downloads.LocalPlayable
import com.rpm.player.phone.downloads.LocalSongDownloads
import com.rpm.player.phone.downloads.OfflineBar
import com.rpm.player.phone.downloads.rememberDownloadedLists
import com.rpm.player.phone.downloads.rememberDownloadsHere
import com.rpm.player.phone.stage.StageOrientation
import com.rpm.player.phone.stage.StageOrientationFollows
import com.rpm.player.phone.stage.StageView
import com.rpm.player.phone.player.Speakers
import com.rpm.player.phone.stage.findActivity
import com.rpm.player.phone.stage.rememberTurned
import com.rpm.player.core.playback.NowPlaying
import com.rpm.player.core.diag.FeedbackShot
import com.rpm.player.core.diag.WindowShot
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.platform.LocalContext

/**
 * The first screen of the app, as the iPhone's `RootView`. When signed out, the sign-in gate is shown. When
 * signed in, a wait screen is shown while the library is read. Then the app is shown.
 *
 * The session and the library are read each time either one changes. The state is never stored. So a sign-out
 * from anywhere shows the gate, and a library that finishes loading shows the app. Whichever happens first,
 * the screen follows it.
 */
@Composable
fun Root(services: Services, settings: PhoneSettings, signIn: SignIn, controller: Player?, sittingFrom: Int) {
    val session by services.auth.session.collectAsStateWithLifecycle()
    val library by services.library.state.collectAsStateWithLifecycle()

    val shown = library
    // Whether the read being waited for is a retry of one that failed. The app stays up for it, with the wall waiting,
    // as the iPhone's does: a retry from the library tab does not throw the person back to the launch screen.
    var afterFailure by remember { mutableStateOf(false) }
    LaunchedEffect(shown) {
        afterFailure = when (shown) {
            is LibraryState.Failed -> true
            is LibraryState.Loading -> afterFailure
            else -> false
        }
    }
    val reach by (LocalContext.current.applicationContext as com.rpm.player.phone.PhoneApplication).line.collectAsStateWithLifecycle()
    var opening by rememberSaveable { mutableStateOf(true) }
    // The opening sound starts with the hand-over, as home fades in under the opening screen ([OpeningSound]).
    val soundContext = LocalContext.current
    var fading by remember { mutableStateOf(false) }
    // Whether the shell has lifted its own wait cover, home's front card in: the opening waits for that and not only for
    // the library, or it fades onto that cover and home comes in under the person's eyes.
    var shellShown by remember { mutableStateOf(false) }
    // The colour of the app's glass: an open page's, else the person's, faded as it changes ([GlassTint]).
    com.rpm.player.phone.design.GlassColourFade(settings.isSupporter)
    Box(Modifier.fillMaxSize()) {
        when {
            session == null -> SignInScreen(signIn)
            // A library that could not be read still opens the app, as on iPhone (`AccountStanding.showing` with the wall's
            // `ReadStanding.trouble`): the radio works without it, and the library tab says what went wrong and offers a
            // retry. One call for all three states, so the tab and the stacks stay as they were across the retry.
            shown is LibraryState.Ready || shown is LibraryState.Failed || (shown is LibraryState.Loading && afterFailure) -> {
                val ready = (shown as? LibraryState.Ready) ?: remember(shown.shelf) { nothingRead(shown.shelf) }
                val wall = when (shown) {
                    is LibraryState.Ready -> WallStanding.Showing
                    is LibraryState.Failed -> WallStanding.Trouble
                    else -> WallStanding.Reading
                }
                Shell(services, settings, ready, controller, sittingFrom, wall, onShown = { shellShown = true })
            }
            // The words say "your library", which is wrong over somebody else's: the record alone says the app is waiting.
            shown is LibraryState.Loading -> Waiting(if (shown.shelf != Shelf.Own) null else stringResource(R.string.Rpm_Library_Reading))
            // Signed in, before the library has started: the iPhone's `starting`, the record alone.
            else -> Waiting(null)
        }
        // Over every screen, the sign-in form and the wait included: the missing connection is why any of them can fail,
        // and a notice only on the library would never be seen by somebody signing in. Once the app shows, it says what
        // still plays.
        val showing = session != null && (shown is LibraryState.Ready || shown is LibraryState.Failed || afterFailure)
        OfflineBar(
            showing = !reach.isOnline,
            detail = if (showing) stringResource(R.string.Rpm_Net_OfflineDownloads) else null,
        )
        // The opening screen (Opening), over everything until the sign-in form or home is up, then faded away.
        // Once per process: a later read (another collection, a retry) shows its own wait.
        if (opening) {
            val shownNow by animateFloatAsState(
                if (fading) 0f else 1f,
                tween(OPENING_FADE_MS),
                label = "opening",
                finishedListener = { if (fading) opening = false },
            )
            val reading = (shown as? LibraryState.Loading)?.takeIf { it.shelf == Shelf.Own && it.rows > 0 }
            Opening(
                ready = session == null || shellShown,
                reading = if (reading != null) stringResource(R.string.Rpm_Library_Reading) else null,
                onSwept = {
                    fading = true
                    OpeningSound.play(soundContext, settings.openingSound)
                },
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = shownNow },
            )
        }
    }
}

/** A collection with nothing in it, which the app is drawn around while the library could not be read. */
private fun nothingRead(shelf: Shelf) = LibraryState.Ready(
    com.rpm.player.core.library.Collection.of(shelf, emptyList(), emptyMap(), emptyMap(), emptyList(), CoverIndex.Unknown),
    Home(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList()),
    Walls(emptyList(), emptyList()),
)

/**
 * The app, once there is something to show: a page, with the chrome floating over its bottom edge. The
 * chrome's glass blurs the page under it, so the page is the backdrop. Each page is told how tall the chrome
 * is, so its last row can scroll clear of it.
 *
 * The library and home each keep their own stack of opened records and lists ([Step]). A step stores a name,
 * not the data, so the page is drawn from the collection on every pass. When the collection is read again
 * under an open page, the page redraws with the new rows. This is the iPhone's `LibraryStep`. A page that is
 * opened slides in from the right, as a push does on iPhone. Each page keeps its own saved state. So the wall
 * stays where the user left it when the record is put away.
 *
 * The app opens on home, as on iPhone.
 */
@Composable
private fun Shell(services: Services, settings: PhoneSettings, ready: LibraryState.Ready, controller: Player?, sittingFrom: Int, wall: WallStanding, onShown: () -> Unit) {
    val backdrop = rememberBackdrop()
    val session by services.auth.session.collectAsStateWithLifecycle()
    // The welcome again, on the page the debug switch names (debugWelcomePage). Debuggable builds only.
    val shellContext = LocalContext.current
    LaunchedEffect(Unit) { if (debugWelcomePage(shellContext) != null) settings.replayWelcome() }
    val density = LocalDensity.current
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    var opened by rememberSaveable(stateSaver = Step.stack) { mutableStateOf(listOf<Step>()) }
    var homeOpened by rememberSaveable(stateSaver = Step.stack) { mutableStateOf(listOf<Step>()) }
    // The radio tab's stack: its home, and over it the tuner ([RADIO_TUNER]) and station groups' pages ([RADIO_GROUP]).
    var radioOpened by rememberSaveable { mutableStateOf(listOf<String>()) }
    var playerUp by rememberSaveable { mutableStateOf(false) }
    var chrome by remember { mutableStateOf(0.dp) }
    val pages = rememberSaveableStateHolder()
    val now = rememberNowPlaying(controller)
    val playing = now?.mediaId?.let { TrackRef.parse(it)?.rpmId }
    // The opening sound gives way to the music, as the desktop's does.
    LaunchedEffect(now?.playing) { if (now?.playing == true) OpeningSound.stop() }
    val collection = ready.collection
    val images = services.images
    val queue = rememberQueue(controller, collection)
    // The marked songs exist only on the person's own shelf. Another account's songs cannot be marked by this one.
    val marked = remember(collection) { if (collection.shelf == Shelf.Own) MarkedSongs.of(collection.albums) else null }
    // The songs played lately, newest first, with what this phone played since the library was read.
    val listens by com.rpm.player.core.playback.ListeningHistory.listens.collectAsStateWithLifecycle()
    val history = remember(collection, listens) { PlayedLately.of(collection, listens) }
    val heard by services.radio.listens.top.collectAsStateWithLifecycle()
    // The launch's wait cover (`covering` and `homeReady` on iPhone). The shell is new for each collection shown, so a
    // switch to another collection is covered the same way.
    var homeReady by remember { mutableStateOf(false) }
    var covering by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(COVER_FIRST_MS)
        withTimeoutOrNull(HOME_WAITS_AT_MOST_MS) { snapshotFlow { homeReady }.first { it } }
        covering = false
        onShown()
    }
    // Whether a pull on a wall is reading the collection again.
    val refreshing by services.library.refreshing.collectAsStateWithLifecycle()
    // The collections this account can show: its own, and those shared with it (`shelfRows` on iPhone).
    var picking by rememberSaveable { mutableStateOf(false) }
    val shared by services.shared.list.collectAsStateWithLifecycle()
    val ownFace by services.ownFace.face.collectAsStateWithLifecycle()
    val ownName = stringResource(R.string.Rpm_Share_OwnLibrary)
    val unknownName = stringResource(R.string.Rpm_Share_Unknown)
    val shelfRows = remember(shared, ownFace, collection.shelf, ownName, unknownName) {
        ShelfRow.of(services.shared.rows(collection.shelf), collection.shelf, ownFace, ownName, unknownName)
    }
    val rules by services.radio.rules.collectAsStateWithLifecycle()
    // The station rules are read once at start, and again at most once an hour. Home's stations are filtered through
    // them.
    LaunchedEffect(Unit) { services.radio.refreshRules() }
    val stations = remember(heard, rules) { rules.shown(heard.map { it.station }).take(HOME_STATIONS) }
    val playlistWrites = rememberPlaylistWrites(services)
    RereadListsOnReturn(services)
    val downloads = rememberDownloadsHere()
    FollowDownloadedLists(downloads, collection)
    var showingDownloads by rememberSaveable { mutableStateOf(false) }
    // The supporter pop-up ([SupporterNudgeCard]), and the subscription sheet opened from it.
    var nudging by rememberSaveable { mutableStateOf(false) }
    var supportingFromNudge by rememberSaveable { mutableStateOf(false) }
    // Uploads from this phone: the strip, the ring and the card over the chrome, and their sheets ([UploadLayer]).
    val phoneApp = shellContext.applicationContext as com.rpm.player.phone.PhoneApplication
    val uploads = phoneApp.uploads
    val uploadSheets = rememberUploadSheets()
    val uploadAlbums = uploads.centre?.albums?.takeIf { collection.shelf == Shelf.Own } ?: UploadAlbums.NONE

    // ── profiles ──

    // The reader's own page behind the profile tab, and their notifications, for the life of the session.
    // The sample page that the reader's own profile shows while the server has no profile pages yet. Only in a build
    // signed with the debug key (the handset and debug builds): a listener's build never shows made-up posts.
    val sampleContext = LocalContext.current.applicationContext
    val sample: (() -> ProfileSample?)? = remember(sampleContext) {
        if (!isDebugSigned(sampleContext)) return@remember null
        {
            runCatching {
                val json = sampleContext.resources.openRawResource(com.rpm.player.core.R.raw.profile_sample).bufferedReader().use { it.readText() }
                ProfileSample.parse(json, System.currentTimeMillis())
            }.getOrNull()
        }
    }
    val me = remember(session?.userId) { session?.userId?.let { PersonPage(services.community, it, isOwn = true, sample = sample) } }
    val notices = remember(session?.userId) { Notices(services.community, sample) }
    // Other people's pages, opened from a name, newest last. They show in one sheet; its back key goes to the page before.
    var people by remember(session?.userId) { mutableStateOf(listOf<PersonPage>()) }
    // The reader's own page, risen over the app from the Feed tab's profile key.
    var showingMe by remember(session?.userId) { mutableStateOf(false) }
    // The profile setup, risen over the app from the last page of the Feed tab's introduction.
    var settingUp by remember(session?.userId) { mutableStateOf(false) }
    // The bar at the foot of the Feed tab, which the setup also speaks through when it ends.
    val feedNotes = remember(session?.userId) { FeedNotes() }
    val feedScope = rememberCoroutineScope()
    // Everyone's posts, for the Feed tab.
    val feed = remember(session?.userId) {
        FeedBook(services.community, sample) {
            // The reader's own page is read first, so their sample posts carry their page's name and photo.
            val own = me ?: return@FeedBook null
            if (own.profile == null) own.read()
            val profile = own.profile ?: return@FeedBook null
            FeedBook.Me(profile.displayName, profile.userId, profile.hasAvatar, services.ownFace.quota.value?.wearsMark == true || own.isSample)
        }
    }
    /** Opens a person's page, and [post] on it with its replies when one is given. */
    fun openPerson(userId: String, post: Post? = null) {
        if (userId.isEmpty()) return
        if (userId == session?.userId) {
            people = emptyList()
            me?.pendingPost = post
            showingMe = true
        } else {
            people = people + PersonPage(services.community, userId, isOwn = false, sample = sample).also { it.pendingPost = post }
        }
    }
    // The bell and a tapped push open the same things ([NoticeOpener]).
    val noticeOpener = remember(session?.userId) {
        // The reader's own post with this id, when the part of their page that has been read holds it.
        fun ownPost(id: String): Post? = me?.feed?.firstNotNullOfOrNull { (it as? FeedItem.OfPost)?.post?.takeIf { post -> post.postId == id } }
        NoticeOpener(
            services.scope,
            // The sample page's notifications name sample posts, which only that page holds.
            readPost = { owner, id -> if (me?.isSample == true) ownPost(id) else notices.readPost(owner, id) },
            held = ::ownPost,
            onPost = { post -> openPerson(post.ownerId, post) },
            onPerson = { openPerson(it) },
            onEditPage = {
                me?.let {
                    openPerson(it.userId)
                    it.pendingEdit = true
                }
            },
        )
    }
    fun openNotice(note: Notice) {
        val reader = session?.userId ?: return
        notices.showing = false
        noticeOpener.open(note, reader)
    }
    // A push that arrives reads the bell again, so the app holds the bell of the reader on screen.
    DisposableEffect(notices) {
        phoneApp.notices = notices
        onDispose { if (phoneApp.notices === notices) phoneApp.notices = null }
    }
    // A post still being read for the last account opens nothing for the next one.
    DisposableEffect(noticeOpener) { onDispose { noticeOpener.drop() } }
    // Nor does it open over the bell's list opened after it, nor after the reader's own page was closed. The first values
    // are left out: they are how the app starts, and a push that started the app may be opening.
    LaunchedEffect(noticeOpener) {
        snapshotFlow { notices.showing }.drop(1).collect { if (it) noticeOpener.drop() }
    }
    LaunchedEffect(noticeOpener) {
        snapshotFlow { showingMe }.drop(1).collect { shown ->
            if (shown) return@collect
            noticeOpener.drop()
            notices.showing = false
            me?.pendingEdit = false
        }
    }
    // A tapped @mention: the server says whose username it is, and their page opens. A name that is nobody's opens nothing.
    val openMention: (String) -> Unit = { username ->
        feedScope.launch { services.community.personByUsername(username)?.let { openPerson(it.userId) } }
    }
    // The photos the sample people borrow: an artist's each, found once a sample is shown. Empty in a listener's build.
    val sampleFaces by produceState(emptyMap<String, String>(), sample) {
        value = sample?.invoke()?.faces?.mapNotNull { (id, artist) ->
            services.artwork.of(artist, "")?.let { art -> (art.thumbs.firstOrNull() ?: art.backgrounds.firstOrNull())?.let { id to it } }
        }?.toMap().orEmpty()
    }
    fun openAlbum(album: CloudAlbum) {
        tab = Tab.Library
        settings.changeLibraryMode(LibraryMode.Albums)
        opened = listOf(Step.Record(album.key))
    }
    // The reader's own copy of a reviewed album, matched by artist and title.
    fun albumOf(review: FeedReview): CloudAlbum? {
        val artist = plain(review.albumArtist)
        val title = plain(review.albumTitle)
        if (title.isEmpty()) return null
        return collection.albums.firstOrNull { plain(it.album) == title && plain(it.artist) == artist }
    }
    // The song on this phone now: for the post box's switch, and for "listening to". The radio is not a song.
    // The reader's plan, for the supporter's mark on their own page: their own profile does not say.
    val ownQuota by services.ownFace.quota.collectAsStateWithLifecycle()
    val playingSong = now?.takeIf { it.station == null && it.title.isNotEmpty() }?.let { Song(it.artist, it.title, it.album) }
    val listening = remember(services) { ListeningShare(services.community, services.scope) }
    LaunchedEffect(playingSong) { listening.note(playingSong) }
    // The badges the reader's own collection unlocks, worked out here and sent once the page is read; the server
    // notifies the reader of each new one.
    // The starter tracks shown in place of an empty collection are not the reader's: they unlock nothing and are not counted.
    val starterShelf = remember(collection) { StarterTracks.isStarterShelf(collection) }
    val ownBadges = remember(collection.albums, ready.walls.genres, collection.shelf) {
        if (collection.shelf != Shelf.Own || starterShelf) emptyList()
        else ProfileBadges.unlocked(
            collection.albums.size,
            collection.albums.sumOf { it.tracks.size },
            ready.walls.genres.associate { it.name to it.albums.size },
        )
    }
    // A badge sent can be a notification, so the count for the dot is read again after it. The badges the server took
    // new are celebrated ([BadgeUnlocked]) once the app has nothing over it.
    // Kept per account: another account signed in has not unlocked them.
    var celebrating by remember(session?.userId) { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(ownBadges, me?.profile?.userId) {
        val fresh = me?.reportBadges(ownBadges).orEmpty()
        if (fresh.isNotEmpty()) {
            notices.readUnread()
            celebrating = fresh
        }
    }
    // The Feed tab's profile key has the dot: the count is read each time the tab is shown.
    LaunchedEffect(tab, session?.userId) { if (tab == Tab.Feed && session != null) notices.readUnread() }
    // The size of the collection, for the counts on the reader's page. Sent again only when it changes.
    LaunchedEffect(collection.albums.size, collection.shelf) {
        if (collection.shelf == Shelf.Own && !starterShelf) reportCounts(services, collection.albums)
    }

    // ── Send feedback ──

    // Every build offers it. The screenshot is taken first, while the screen being reported is still showing, and the
    // page opens over it: from the settings' key, or from a shake on any screen. Without an activity there is no
    // screenshot, and the page opens without one.
    val shotActivity = LocalContext.current.findActivity()
    val shotScope = rememberCoroutineScope()
    var feedbackShot by remember { mutableStateOf<FeedbackShot?>(null) }
    val openFeedback: () -> Unit = {
        if (feedbackShot == null) shotScope.launch { feedbackShot = FeedbackShot(shotActivity?.let { WindowShot.capture(it) }) }
    }
    ShakeWatch(onShake = openFeedback)

    // ── what can be done to a song or a record from anywhere ──

    // The question asked before a tap replaces a queue the person changed, while it is on screen (the iPhone's
    // `queueQuestion`). It is here and not on each page, because a tap on every page reaches [play].
    var queueQuestion by remember { mutableStateOf<QueueQuestion?>(null) }
    // The list the question would start and what was tapped, counted as played only once an answer starts the list:
    // Cancel starts nothing, and "Play now, keep queue" on a tapped song plays that song alone.
    var questionList by remember { mutableStateOf<Pair<TrackList, Tapped>?>(null) }
    // The song the playlist picker is open for, or null while it is closed (the iPhone's `filing`). The song and not a
    // flag, because the picker needs to know only which song it is filing.
    var filing by remember { mutableStateOf<CloudTrack?>(null) }
    // Opens the playlist picker for any song, from anywhere: the song menu, and the now playing sheet's own key.
    val file: (CloudTrack) -> Unit = { filing = it }
    val favouriteRecords by services.albumFavourites.marks.collectAsStateWithLifecycle()

    // ── recommendations and the favourites on the reader's page ──

    // Recommend in the menus, the picker and the compose step over everything; only while signed in.
    val recommender = remember { Recommender() }
    LaunchedEffect(me) { recommender.enabled = me != null }
    // What the reader hearts, sent to their page while they show their favourites there.
    val prefsContext = LocalContext.current.applicationContext
    val publisher = remember(services) {
        FavoritesPublisher(services.community, prefsContext.getSharedPreferences("profile-favorites", android.content.Context.MODE_PRIVATE), services.scope)
    }
    // The reader's own songs and records with a heart, as the page shows them. Not for a borrowed or starter shelf.
    fun heartedNow(): List<FavoriteChange> {
        val at = System.currentTimeMillis()
        val songs = collection.tracksById.values
            .filter { it.tags?.favorite == true && !StarterTracks.isStarter(it.rpmId) }
            .mapNotNull { FavoritesPublisher.of(it, at) }
        val records = collection.albums.filter { favouriteRecords.isFavourite(it) && !StarterTracks.isStarter(it) }.mapNotNull { FavoritesPublisher.of(it, at) }
        return songs + records
    }
    // Whether the favourites are on is on the reader's own profile: read once after sign-in, a little after the start.
    LaunchedEffect(me) {
        val own = me ?: return@LaunchedEffect
        delay(5_000)
        own.readOwnProfile()
    }
    val ownProfile = me?.profile
    // The online dot's heartbeat: while signed in with the dot on, and while the app is on screen or plays. It stops
    // otherwise, and the dot goes grey on its own five minutes after the last one.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val life by lifecycle.currentStateAsState()
    val beating = ownProfile?.sharesPresence == true &&
        (life.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) || now?.playing == true)
    LaunchedEffect(beating, session?.userId) {
        if (!beating) return@LaunchedEffect
        Presence.beat {
            // Asked again at each tick, and not only when the page is composed again: in the background that can wait.
            val here = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) || controller?.isPlaying == true
            if (here) services.community.stampPresence()
        }
    }
    LaunchedEffect(collection, favouriteRecords, ownProfile?.sharesFavorites, ownProfile?.favoritesSince, session?.userId) {
        val user = session?.userId ?: return@LaunchedEffect
        // Only the reader's own collection holds their hearts; a borrowed one would read as every heart taken back.
        if (collection.shelf != Shelf.Own || starterShelf) return@LaunchedEffect
        val own = me?.profile
        val hearted = if (own?.sharesFavorites == true) withContext(Dispatchers.Default) { heartedNow() } else emptyList()
        publisher.follow(user, own, hearted)
    }

    val songMenus = remember { SongMenuShown() }
    // The long-press menus on records and playlists, and what they offer.
    val holdMenus = remember { HoldMenus() }
    val resources = LocalContext.current.resources
    val stationHolds = remember(resources) { StationHolds(resources, settings, services.radio, recommender) }
    val holds = remember(collection, controller, resources) {
        Holds(resources, settings, recommender) { album ->
            // As play next on a song: into an empty queue the record waits, paused.
            controller?.insertNext(queueOf(collection.shelf, album, collection.cover(album), collection.disc(album)))
        }
    }
    // The long-press menu on a song outside the queue, handed down to every page that lists songs. Made again only when
    // the collection or the controller changes, because a new menu redraws every row that reads it.
    val songMenu = remember(collection, controller) {
        SongMenu(
            isMarked = { collection.tracksById[it.rpmId]?.tags?.favorite == true },
            // A song is this account's when its own collection holds it. Another account's songs cannot be marked or
            // filed by this one, and neither can a starter track, which the cloud does not hold.
            isMine = { collection.shelf == Shelf.Own && collection.tracksById.containsKey(it.rpmId) && !StarterTracks.isStarter(it.rpmId) },
            // Nothing starts, as on iPhone (`AppModel.playNext`): into an empty queue the song waits, paused.
            upNext = UpNext.Send { track -> controller?.insertNext(listOf(queued(collection, track))) },
            // The writes run in the app's scope, so leaving the page does not cut one off half made.
            onMark = { track, on -> services.scope.launch { services.ownWriter.mark(track.rpmId, on) } },
            onFile = file,
            // A radio replaces the queue without asking, as on iPhone: it is a new thing to listen to, not a list
            // to keep the old one beside.
            startRadio = { track -> controller?.startRadio(queued(collection, track)) },
            shown = songMenus,
            // A starter track goes away once the person has music, so it is not put on Quick selection.
            quick = { track -> if (StarterTracks.isStarter(track.rpmId)) null else holds.quick(QuickRef.of(track)) },
            recommend = { track -> recommender.menuItem(resources) { Recommender.of(track) } },
            // Only reached for a song of this account's own shelf that is not a starter track (isMine above).
            download = { track -> downloads.songItem(track, resources) },
        )
    }
    val queueMenu = remember(songMenu) { songMenu.with(UpNext.ItIsTheQueue) }

    // Any list of songs from outside the queue: a record, a list, the marked songs. It replaces the queue, or asks
    // first if the person changed the songs still to come (the iPhone's `AppModel.play`). A start of a whole [list] (its
    // Play key, Shuffle, or a song tapped on its page) counts as one play of it ([ListStarts]).
    fun play(queue: List<Queued>, from: Int, tapped: Tapped, list: TrackList? = null) {
        val player = controller ?: return
        when (val replacing = player.replacing(queue, from, tapped)) {
            is Replacing.Clear -> {
                player.start(replacing.start)
                list?.let { services.listStarts.started(collection.shelf, it) }
            }
            is Replacing.Asks -> {
                questionList = list?.let { it to tapped }
                queueQuestion = replacing.question
            }
        }
    }

    // The record pages' reviews, one wall per record for the life of this collection, and the acts each record's
    // artist line opens.
    val reviewWalls = remember(collection.shelf) { ReviewWalls(services.community) }
    val recordArtists = remember(ready.walls) { RecordArtists(ready.walls) }
    // The copyright line and label under each record's songs, read once per record for the life of this collection.
    val creditsRead = remember(collection.shelf) { AlbumCreditsRead(services.cloud, collection.shelf) }

    // One record page. It is used for whichever tab's stack the record was opened on, and what it opens (a similar
    // record, the artist) goes on the same stack.
    @Composable
    fun record(album: CloudAlbum, push: (Step) -> Unit, onBack: () -> Unit) {
        val queue = { queueOf(collection.shelf, album, collection.cover(album), collection.disc(album)) }
        AlbumPage(
            album,
            collection.cover(album),
            images,
            playing,
            bottomRoom = chrome,
            onPlay = { at -> play(queue(), at, Tapped.Song) },
            onShuffle = { play(queue().shuffled(), 0, Tapped.List) },
            onBack = onBack,
            collection = collection,
            dossiers = services.dossiers,
            artists = remember(album, recordArtists) { recordArtists.of(album) },
            onArtist = { push(Step.Artist(it.name)) },
            onOpenAlbum = { push(Step.Record(it.key)) },
            classical = services.classicalMarks.isClassical(collection.shelf, album),
            wall = reviewWalls.of(album),
            me = session?.userId,
            readCredits = creditsRead::of,
            onPlayAll = { play(queue(), 0, Tapped.List) },
            marked = favouriteRecords.isFavourite(album),
            // A starter record is not in the cloud, which keeps the marks.
            onMark = if (StarterTracks.isStarter(album)) null else { on -> services.scope.launch { services.albumFavourites.mark(album, on) } },
            download = downloads.key(album, collection.shelf),
            canPlay = downloads.canPlay,
            onPerson = ::openPerson,
        )
    }

    // The marked songs' page. This list has no picture, and its order is the order of the marks.
    @Composable
    fun songs(name: String, tracks: List<CloudTrack>, onBack: () -> Unit) {
        val queue = { tracks.map { queued(collection, it) } }
        PlaylistPage(
            name,
            tracks,
            missing = 0,
            blurb = null,
            picture = null,
            coverOf = { track -> collection.albumOf[track.rpmId]?.let { collection.cover(it) } },
            images = images,
            playing = playing,
            bottomRoom = chrome,
            onPlay = { at -> play(queue(), at, Tapped.Song) },
            onShuffle = { play(queue().shuffled(), 0, Tapped.List) },
            onBack = onBack,
            onPlayAll = { play(queue(), 0, Tapped.List) },
        )
    }

    // One list's page. It is the same for either stack.
    @Composable
    fun playlist(list: TrackList, onBack: () -> Unit) {
        val queue = { list.tracks.map { queued(collection, it) } }
        val shownName = listName(list.name)
        PlaylistPage(
            shownName,
            list.tracks,
            list.missing,
            list.blurb,
            collection.cover(list),
            coverOf = { track -> collection.albumOf[track.rpmId]?.let { collection.cover(it) } },
            images,
            playing,
            bottomRoom = chrome,
            onPlay = { at -> play(queue(), at, Tapped.Song, list) },
            onShuffle = { play(queue().shuffled(), 0, Tapped.List, list) },
            onBack = onBack,
            onPlayAll = { play(queue(), 0, Tapped.List, list) },
            framed = FramedList.of(list, shownName),
            // The menu at the top right. A generated list's other selection, only where the computer sent enough songs
            // for one.
            menu = playlistWrites.menu(collection, list, onNewList = if (list.slices > 1) ({ services.library.newList(list) }) else null),
            adding = playlistWrites.adding(collection, list),
            canReorder = playlistWrites.canReorder(collection, list),
            onMove = { order -> playlistWrites.move(collection, list, order) },
            download = downloads.key(list, collection.shelf, shownName),
            article = list.kind?.let { kind ->
                val context = LocalContext.current
                remember(kind, list.genre, list.decade) {
                    DecadeArticle.text(kind, list.genre, list.decade, context.resources, context.packageName)
                }
            },
        )
    }

    // The artist pages' walls, one per artist for the life of the shell, so two pages of one artist share theirs.
    val artistWalls = remember(services) { ArtistPostsBook(services.community, services.scope) }

    // One artist's page. It is the same for either stack. A record opened from it goes on the same stack.
    @Composable
    fun artist(artist: ArtistWallItem, push: (Step) -> Unit, onBack: () -> Unit) {
        ArtistPage(
            artist,
            collection,
            images,
            services.dossiers,
            services.worldPlays,
            ready.walls,
            services.artwork,
            bottomRoom = chrome,
            onPlay = { tracks, at -> play(tracks.map { queued(collection, it) }, at, Tapped.Song) },
            onOpen = { push(Step.Record(it.key)) },
            onOpenArtist = { push(Step.Artist(it.name)) },
            onBack = onBack,
            onPlayAll = { tracks -> play(tracks.map { queued(collection, it) }, 0, Tapped.List) },
            wall = artistWalls.of(artist.name),
            me = session?.userId,
        )
    }

    // One genre's page; what is opened from it goes on the same stack.
    @Composable
    fun genre(genre: GenreWallItem, push: (Step) -> Unit, onBack: () -> Unit) {
        GenrePage(
            genre,
            ready,
            images,
            services.artwork,
            bottomRoom = chrome,
            onOpen = { push(Step.Record(it.key)) },
            onPlay = { tracks, at, tapped -> play(tracks.map { queued(collection, it) }, at, tapped) },
            onArtist = { push(Step.Artist(it.name)) },
            onList = { push(Step.Playlist(it.id)) },
            onGenre = { push(Step.Genre(it)) },
            onBack = onBack,
        )
    }

    // The page on top of a stack, or [root] when nothing is pushed. If a step's record, list or artist is no
    // longer in the collection after a re-read, [root] is shown instead of an empty page.
    @Composable
    fun page(step: Step?, push: (Step) -> Unit, onBack: () -> Unit, root: @Composable () -> Unit) {
        val album = (step as? Step.Record)?.let { collection.album(it.key) }
        val list = (step as? Step.Playlist)?.let { collection.list(it.id) }
        val act = (step as? Step.Artist)?.let { ready.walls.artist(it.name) }
        val kind = (step as? Step.Genre)?.let { ready.walls.genre(it.name) }
        when {
            album != null -> record(album, push, onBack)
            list != null -> playlist(list, onBack)
            act != null -> artist(act, push, onBack)
            kind != null -> genre(kind, push, onBack)
            step == Step.Queue -> CompositionLocalProvider(LocalSongMenu provides queueMenu) {
                QueuePage(queue, sittingFrom, controller, images, bottomRoom = chrome, onBack = onBack)
            }
            step == Step.Marked && marked != null -> songs(stringResource(R.string.Playlists_FavoriteTracks), marked, onBack)
            step == Step.History && history.isNotEmpty() -> songs(stringResource(R.string.Playlists_RecentlyPlayed), history, onBack)
            else -> root()
        }
    }

    val homeActions = HomeActions(
        onOpen = { homeOpened = homeOpened.pushed(Step.Record(it.key)) },
        onOpenList = { homeOpened = homeOpened.pushed(Step.Playlist(it.id)) },
        onPlay = { tracks, at, tapped -> play(tracks.map { queued(collection, it) }, at, tapped) },
        onRadio = { track -> controller?.startRadio(queued(collection, track)) },
        onTune = { station ->
            controller?.let {
                it.tune(station, rules.logoStamp, station.detail(java.util.Locale.getDefault()))
                services.scope.launch { services.radio.browser.click(station.uuid) }
            }
        },
    )

    // What a song, a record or a station on a person's page does: the reader's own copy plays or opens, a station
    // plays. Matched by folded names, through an index built the first time it is needed.
    val tracksByTitle = remember(collection) { lazy { collection.tracksById.values.groupBy { plain(it.title) } } }
    val albumsByTitle = remember(collection) { lazy { collection.albums.groupBy { plain(it.album) } } }
    fun ownAlbum(artist: String, title: String): CloudAlbum? {
        val t = plain(title)
        if (t.isEmpty()) return null
        val a = plain(artist)
        val named = albumsByTitle.value[t].orEmpty()
        return named.firstOrNull { plain(it.artist) == a } ?: named.firstOrNull { album -> album.tracks.any { plain(it.artist) == a } }
    }
    fun ownTrack(song: Song): CloudTrack? {
        val t = plain(song.title)
        if (t.isEmpty()) return null
        val a = plain(song.artist)
        val hits = tracksByTitle.value[t].orEmpty().filter { plain(it.artist) == a || plain(it.tags?.albumArtist) == a }
        val album = plain(song.album)
        return hits.firstOrNull { plain(it.album) == album } ?: hits.firstOrNull()
    }
    val profileMusic = remember(collection, controller) {
        ProfileMusic(
            songOf = ::ownTrack,
            albumOf = ::ownAlbum,
            playSong = { track ->
                val album = collection.albumOf[track.rpmId]
                if (album != null) {
                    val at = album.tracks.indexOfFirst { it.rpmId == track.rpmId }.coerceAtLeast(0)
                    play(queueOf(collection.shelf, album, collection.cover(album), collection.disc(album)), at, Tapped.Song)
                } else {
                    play(listOf(queued(collection, track)), 0, Tapped.Song)
                }
            },
            // The record is on the library's stack, under the pages that rose over the app: they go down.
            openAlbum = { album ->
                people = emptyList()
                showingMe = false
                openAlbum(album)
            },
            playStation = { station -> homeActions.onTune(station) },
            coverOf = { collection.cover(it) },
            albumCover = { artist, title -> services.albumCovers.of(artist, title) },
            logoStamp = rules.logoStamp,
        )
    }
    // The station playing, as the radio holds it: a saved one, or one heard lately.
    fun playingStation(): RadioStation? {
        val id = now?.station?.logo?.uuid ?: return null
        return (services.radio.saved.value.stations + heard.map { it.station }).firstOrNull { it.answersTo(id) }
    }
    // What plays now, as a recommendation, for the player's menu and the picker's first row.
    val playingRecommend: Recommend? = if (now?.station != null) playingStation()?.let { Recommend.of(it) } else playingSong?.let { Recommend.of(it) }
    val recommendSources = RecommendSources(
        playing = playingRecommend,
        songs = { asked ->
            withContext(Dispatchers.Default) {
                if (asked.isEmpty()) collection.tracksById.values.filter { it.tags?.favorite == true }.take(PICK_MOST)
                else SongSearch.through(collection.albums, asked).map { it.track }.take(PICK_MOST)
            }
        },
        albums = { asked ->
            withContext(Dispatchers.Default) {
                if (asked.isEmpty()) collection.albums.filter { favouriteRecords.isFavourite(it) }.take(PICK_MOST)
                else SongSearch.records(collection.albums, asked).take(PICK_MOST)
            }
        },
        stations = { asked ->
            val saved = services.radio.saved.value.stations
            val words = plain(asked)
            if (words.isEmpty()) saved.take(PICK_MOST) else saved.filter { plain(it.display).contains(words) || plain(it.name).contains(words) }.take(PICK_MOST)
        },
        albumOfTrack = { collection.albumOf[it.rpmId] },
        coverOf = { collection.cover(it) },
        logoStamp = rules.logoStamp,
    )

    // The player's wiring: its lyrics, the speakers, the heart, and the way out when the listening ends.
    val wiring = rememberPlayerWiring(services, collection, now)
    PutAwayWhenPlayedOut(controller)
    // The listening ended, because the queue was stopped or played out: the player goes down, and the tab is the one the
    // music came from, the library for a record and the radio for a station. Home is never the answer.
    OnListeningEnded(controller, now) { wasTheRadio ->
        wiring.leaving = true
        tab = if (wasTheRadio) Tab.Radio else Tab.Library
    }

    // The app turns with the phone. Turned with the player down, the pages are laid out on their side, with the tabs in
    // a rail ([SideChrome]). Turned with the player up, the player is the stage, or with the modern style of the
    // setting the player itself on its side. Turning back shows the upright player.
    StageOrientationFollows(loaded = now != null)
    val pagesSideways = rememberSideLayout()
    val sideways = rememberTurned() && playerUp && now != null && controller != null
    val modern = settings.landscapePlayer == LandscapeStyle.Modern
    val onStage = sideways && !modern
    // A tapped push, once an account is signed in. One for another account opens nothing: rpm opens as usual.
    LaunchedEffect(phoneApp.tappedPush, session?.userId) {
        val note = phoneApp.tappedPush ?: return@LaunchedEffect
        val reader = session?.userId ?: return@LaunchedEffect
        phoneApp.tappedPush = null
        if (note.to != reader) return@LaunchedEffect
        // The stage covers every page. The upright player does not, and stays under the page that opens.
        if (onStage) playerUp = false
        openNotice(note.notice)
    }
    val playerSideways = sideways && modern

    // When the connection goes, the person's own records are shown, with the ones not on the phone greyed: a borrowed
    // collection cannot be read without a network. An open page of the own shelf stays open; its record may be on the
    // phone. The settled reading is used, the one the offline bar draws, so a short handover does not move the screen.
    val online = downloads.online
    var wasOnline by remember { mutableStateOf(online) }
    LaunchedEffect(online) {
        if (wasOnline && !online) {
            if (collection.shelf != Shelf.Own) {
                opened = emptyList()
                homeOpened = emptyList()
                services.library.open(Shelf.Own)
            }
            tab = Tab.Library
            settings.changeLibraryMode(LibraryMode.Albums)
        }
        wasOnline = online
    }

    // The pages' sheets are drawn over the chrome (`OverChrome`), as the iPhone's cover the tab bar and the mini player.
    val overChrome = remember { OverChromeHost() }
    // Where the first-run hints point ([CoachTargets]), and the song the welcome plays.
    val coachTargets = remember { CoachTargets() }
    val welcomeSong = if (!settings.welcomed && collection.shelf == Shelf.Own) rememberSample(collection) else null
    // Whether a hint of the app's tour showed in this run: the closing card follows only such a run, as on the desktop.
    var touredNow by remember { mutableStateOf(false) }
    // The player's hints wait until the sheet has risen.
    var playerSettled by remember { mutableStateOf(false) }
    LaunchedEffect(playerUp) {
        playerSettled = false
        if (playerUp) {
            delay(PLAYER_RISES_MS)
            playerSettled = true
        }
    }
    // Each tab's way back to the top of the page it shows: a tap on the tab that is already showing, or on an empty part
    // of a page's header ([TopTaps]).
    val topTaps = remember { Tab.entries.associateWith { TopTaps() } }
    // The covers of the songs stations announce reach the mini player and the player through LocalSongCovers.
    // Whether the music moves, for the playing bars: they bob while it plays and hold still while it is paused.
    val moving = rememberUpdatedState(now?.playing == true)
    // What has the playing mark in every list, and the download marks of songs shown outside a record or a playlist.
    val playingNow = rememberUpdatedState(PlayingNow(playing, now?.station?.logo?.uuid))
    val songDownloads = remember(downloads, collection.shelf) { downloads.songs(collection.shelf) }
    CompositionLocalProvider(LocalPlayable provides downloads.playable, LocalOverChrome provides overChrome, LocalSongCovers provides services.songCovers, LocalCoachTargets provides coachTargets, LocalProfileMusic provides profileMusic, LocalPlaybackMoving provides moving, LocalPlayingNow provides playingNow, LocalSongDownloads provides songDownloads, LocalUploadAlbums provides uploadAlbums) {
    Box(Modifier.fillMaxSize()) {
        // On its side, the page's ground runs on under the rail of tabs. It reads the page's drawing, so it stays out of
        // the box that records it.
        if (pagesSideways) SideGround(backdrop)
        Box(Modifier.fillMaxSize().backdropSource(backdrop)) {
          CompositionLocalProvider(LocalSongMenu provides songMenu, LocalTopTaps provides topTaps.getValue(tab), LocalHoldMenus provides holdMenus, LocalHolds provides holds, LocalStationHolds provides stationHolds) {
            // The tabs' pages slide: to a tab further right, the page goes out to the left and the new one comes in
            // from the right, and the other way to a tab further left. The tab bar ([Chrome]) is outside and stays.
            // On its side, the pages are laid out beside the rail of tabs.
            val pageRoom = if (pagesSideways) Modifier.padding(sideRoom()) else Modifier
            AnimatedContent(targetState = tab, modifier = pageRoom, transitionSpec = { tabSlide() }, label = "tabs") { shown ->
              CompositionLocalProvider(LocalTopTaps provides topTaps.getValue(shown)) {
                when (shown) {
                    Tab.Library -> AnimatedContent(
                        targetState = opened,
                        transitionSpec = { pushOrPop() },
                        label = "library stack",
                    ) { stack ->
                        val step = stack.lastOrNull()
                        pages.SaveableStateProvider(Step.stateKey("library", stack)) {
                            page(step, push = { opened = opened.pushed(it) }, onBack = { opened = opened.backFrom(stack) }) {
                                LibraryPage(
                                    ready,
                                    images,
                                    settings,
                                    bottomRoom = chrome,
                                    artwork = services.artwork,
                                    onOpen = { opened = opened.pushed(Step.Record(it.key)) },
                                    onOpenList = { opened = opened.pushed(Step.Playlist(it.id)) },
                                    onOpenArtist = { opened = opened.pushed(Step.Artist(it.name)) },
                                    onOpenGenre = { opened = opened.pushed(Step.Genre(it.name)) },
                                    playing = playing,
                                    // A song found in search plays its record from that song. A single song would be a
                                    // queue of one, and playback would stop after it. Nobody who searches for a song
                                    // wants that. The iPhone app's `play(track)` does the same.
                                    onPlaySong = { hit ->
                                        val album = hit.album
                                        val at = album.tracks.indexOfFirst { it.rpmId == hit.track.rpmId }
                                        if (at >= 0) play(queueOf(collection.shelf, album, collection.cover(album), collection.disc(album)), at, Tapped.Song)
                                    },
                                    onMakePlaylist = playlistWrites::make,
                                    standing = wall,
                                    onRetry = services.library::retry,
                                    reading = WallReading(
                                        refreshing,
                                        services.library::refresh,
                                        shelfRows.firstOrNull { it.isOpen && !it.isOwn }?.name,
                                        services.library::rereadLists,
                                        // The open collection's owner by the name their profile gives, and the
                                        // account's sign-in name on its own collection before its profile is read.
                                        owner = shelfRows.firstOrNull { it.isOpen }?.face?.name
                                            ?: session?.displayName?.takeIf { collection.shelf == Shelf.Own && it.isNotBlank() },
                                        upload = uploads.centre?.takeIf { collection.shelf == Shelf.Own }?.let { LibraryUpload(it) { uploadSheets.adding = true } },
                                    ),
                                    history = history,
                                    onOpenHistory = { opened = opened.pushed(Step.History) },
                                )
                            }
                        }
                    }
                    // Home has its own stack. A record opened here slides in over home and back out to it. The library's
                    // stack is not changed by a trip that began on home.
                    Tab.Home -> AnimatedContent(targetState = homeOpened, transitionSpec = { pushOrPop() }, label = "home stack") { stack ->
                        val step = stack.lastOrNull()
                        pages.SaveableStateProvider(Step.stateKey("home", stack)) {
                            page(step, push = { homeOpened = homeOpened.pushed(it) }, onBack = { homeOpened = homeOpened.backFrom(stack) }) {
                                HomePage(
                                    ready,
                                    stations,
                                    rules.logoStamp,
                                    images,
                                    bottomRoom = chrome,
                                    actions = homeActions,
                                    onScreen = tab == Tab.Home && homeOpened.isEmpty(),
                                    onSwitch = if (shelfRows.size > 1) ({ picking = true }) else null,
                                    onReady = { homeReady = true },
                                    quickAdded = settings.quickAdded,
                                    stationCards = rules.cards,
                                )
                            }
                        }
                    }
                    // The radio's home, and the tuner sliding in over it, as a page opened on home does.
                    Tab.Radio -> AnimatedContent(targetState = radioOpened, transitionSpec = { pushOrPop() }, label = "radio stack") { stack ->
                        val step = stack.lastOrNull()
                        // A group's page is opened by its id. A group that is gone from the rules opens nothing.
                        val group = step?.takeIf { it.startsWith(RADIO_GROUP) }?.let { groupOf(rules, it.removePrefix(RADIO_GROUP)) }
                        val openGroup = { opened: StationGroup -> radioOpened = radioOpened + (RADIO_GROUP + opened.id) }
                        if (step == null) {
                            RadioHome(
                                services.radio,
                                collection,
                                images,
                                pinned = settings.pinnedStations,
                                bottomRoom = chrome,
                                onScreen = tab == Tab.Radio && radioOpened.isEmpty(),
                                // Counted once per process: every call gives the same number.
                                launch = remember { settings.countLaunch() },
                                onTune = homeActions.onTune,
                                onOpenTuner = { radioOpened = radioOpened + RADIO_TUNER },
                                onOpenGroup = openGroup,
                            )
                        } else if (step.startsWith(RADIO_GROUP)) {
                            if (group != null) {
                                StationGroupPage(
                                    services.radio,
                                    group,
                                    others = othersThan(rules, group),
                                    collection = collection,
                                    images = images,
                                    tuned = now?.station?.logo?.uuid,
                                    bottomRoom = chrome,
                                    onTune = homeActions.onTune,
                                    // The saved stations of a shared collection are its owner's, and are never changed from here.
                                    onSave = { station -> if (services.radio.saved.value.mine) services.radio.favorites.toggle(station) },
                                    onOpenGroup = openGroup,
                                    onBack = { radioOpened = radioOpened.backFrom(stack) },
                                )
                            } else {
                                LaunchedEffect(step) { radioOpened = radioOpened.backFrom(stack) }
                            }
                        } else {
                            RadioPage(
                                services.radio,
                                images,
                                tuned = now?.station?.logo?.uuid,
                                said = now?.station?.said,
                                bottomRoom = chrome,
                                onTune = homeActions.onTune,
                                // The saved stations of a shared collection are its owner's, and are never changed from here.
                                onSave = { station -> if (services.radio.saved.value.mine) services.radio.favorites.toggle(station) },
                                onBack = { radioOpened = radioOpened.backFrom(stack) },
                                layout = settings.radioLayout,
                                onLayout = settings::changeRadioLayout,
                            )
                        }
                    }
                    Tab.Feed -> CompositionLocalProvider(LocalSampleFaces provides sampleFaces, LocalMentionOpener provides openMention) {
                        // The first time the tab opens it shows what the groove is, and offers to set up a profile.
                        if (!settings.feedIntroDone) {
                            FeedIntro(
                                bottomRoom = chrome,
                                canSetUp = me != null,
                                onSetUp = {
                                    settings.finishFeedIntro()
                                    settingUp = true
                                },
                                onDone = settings::finishFeedIntro,
                            )
                        } else {
                            FeedScreen(
                                feed,
                                images,
                                session?.userId,
                                unread = notices.unread,
                                bottomRoom = chrome,
                                onMyProfile = { showingMe = true },
                                onOpenPerson = { openPerson(it) },
                                onOpenPost = { post -> openPerson(post.ownerId, post) },
                                albumOf = ::albumOf,
                                coverOf = { collection.cover(it) },
                                albumCover = { artist, title -> services.albumCovers.of(artist, title) },
                                onOpenAlbum = ::openAlbum,
                                own = me,
                                playing = playingSong,
                                notes = feedNotes,
                                lessFrom = settings.lessFrom,
                                onShowLess = settings::showLessFrom,
                            )
                        }
                    }
                    Tab.Settings -> SettingsTab(
                        services,
                        settings,
                        controller,
                        bottomRoom = chrome,
                        downloaded = downloads.downloaded,
                        onDownloads = { showingDownloads = true },
                        onFeedback = openFeedback,
                        own = me,
                    )
                }
              }
            }
          }
        }
        NewMusicDim(uploads)
        // A tap on the tab that is showing takes its page back to the top.
        val showTab = { shown: Tab -> if (shown == tab) topTaps.getValue(shown).tap() else tab = shown }
        val miniPlayer: (@Composable () -> Unit)? = if (now != null && controller != null) {
            {
                CompositionLocalProvider(LocalSongCovers provides services.songCovers) {
                    Box(Modifier.coachTarget(CoachTargets.MINI_PLAYER)) {
                        MiniPlayer(now, controller, images, backdrop, onOpen = { wiring.leaving = false; playerUp = true })
                    }
                }
            }
        } else {
            // The upload strip has the mini player's place while nothing plays.
            uploads.centre?.takeIf { rememberUploadShows(it) }?.let { centre -> { UploadStrip(centre, backdrop) { uploadSheets.upload = true } } }
        }
        if (pagesSideways) {
            SideChrome(backdrop, showing = tab, onShow = showTab, miniPlayer = miniPlayer, onBottomRoom = { chrome = it })
        } else {
            Chrome(
                backdrop,
                showing = tab,
                onShow = showTab,
                miniPlayer = miniPlayer,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { chrome = with(density) { it.height.toDp() } },
            )
        }
        AboveChrome(
            uploads,
            playing = now != null && controller != null,
            backdrop,
            onOpen = { uploadSheets.upload = true },
            modifier = Modifier.align(Alignment.BottomCenter).aboveChrome(pagesSideways, chrome),
        )
        // The wait cover stays over the first frames, then until home has drawn what it opens on, so the app shows a
        // finished page and not one filling in. Taps are held back while it is up.
        WaitCover(covering, words = collection.shelf == Shelf.Own)
        // Whose collection the app shows, over everything as on the iPhone. Opening one clears every stack: their
        // pages belong to the collection being put away.
        if (picking) {
            LibraryPicker(
                shelfRows,
                images,
                backdrop,
                onOpen = { shelf ->
                    picking = false
                    opened = emptyList()
                    homeOpened = emptyList()
                    services.library.open(shelf)
                },
                onClose = { picking = false },
            )
        }
        // Over everything, the tabs and the mini player included. It stays on the last thing played while it goes down
        // after the listening ended. While the stage shows in its place, it is not drawn at all.
        val sheetNow = now ?: wiring.lastNow
        if (playerUp && sheetNow != null && controller != null && !onStage) {
            // While the player shows with karaoke on, the next song's words are measured ahead, so its karaoke is ready
            // from its first line.
            val karaokeWanted = com.rpm.player.phone.player.karaokeOn(services, settings)
            val next = queue.playing?.let { queue.entries.getOrNull(it + 1) }
            LaunchedEffect(next?.mediaId, karaokeWanted) { if (karaokeWanted) wiring.warmNext(next) }
            val album = playing?.let { collection.albumOf[it] }
            val artist = playing?.let { wiring.artistOf(it, ready) }
            val served by services.trackSources.served.collectAsStateWithLifecycle()
            CompositionLocalProvider(LocalSongCovers provides services.songCovers) {
                NowPlayingSheet(
                    sheetNow,
                    controller,
                    images,
                    queue,
                    sittingFrom,
                    lyrics = wiring.lyrics.sheet,
                    lookingUpLyrics = wiring.lyrics.looking,
                    onNeedLyrics = { wiring.readLyrics(sheetNow) },
                    karaoke = com.rpm.player.phone.player.karaokeOn(services, settings),
                    measured = wiring.timing.lines(sheetNow.mediaId),
                    onNeedTiming = { wiring.readTiming(sheetNow) },
                    songMenu = songMenu,
                    marked = wiring.isMarked(playing),
                    onMark = playing?.let { id -> wiring.canMark(sheetNow).takeIf { it }?.let { { on: Boolean -> wiring.mark(id, on) } } },
                    // The playlist picker, over everything, for the song playing. Not for a song on a borrowed shelf: a
                    // playlist names this account's songs.
                    onFile = playing?.let { collection.tracksById[it] }?.takeIf { wiring.canMark(sheetNow) }?.let { track -> { file(track) } },
                    // The records are on the library's albums stack, so the page is pushed there.
                    onAlbum = album?.let { { tab = Tab.Library; settings.changeLibraryMode(LibraryMode.Albums); opened = listOf(Step.Record(it.key)) } },
                    // The artists view of the library, with the artist's page pushed on its stack.
                    onArtist = artist?.let { { tab = Tab.Library; settings.changeLibraryMode(LibraryMode.Artists); opened = listOf(Step.Artist(it.name)) } },
                    onRecommend = playingRecommend?.takeIf { recommender.enabled }?.let { item -> { recommender.recommend(item) } },
                    speakers = wiring.speakers,
                    sleep = services.sleep,
                    leaving = wiring.leaving,
                    bars = settings.playerBars,
                    playingKilobits = served[sheetNow.mediaId],
                    sideways = playerSideways,
                    tap = services.audioTap,
                    visual = settings.landscapeVisual,
                    onVisual = settings::changeLandscapeVisual,
                    onClosed = {
                        playerUp = false
                        wiring.leaving = false
                    },
                )
            }
        }
        // The reader's own page, risen over everything from the Feed tab's profile key, under other people's pages.
        AnimatedVisibility(
            showingMe && me != null,
            enter = slideInVertically(tween(320)) { it },
            exit = slideOutVertically(tween(260)) { it },
        ) {
            me?.let { own ->
                CompositionLocalProvider(LocalSampleFaces provides sampleFaces, LocalMentionOpener provides openMention, LocalHoldMenus provides holdMenus, LocalStationHolds provides stationHolds) {
                    ClearOfSides {
                        ProfileScreen(
                            own,
                            notices,
                            images,
                            session?.userId,
                            bottomRoom = 0.dp,
                            playing = playingSong,
                            albumOf = ::albumOf,
                            onBack = { showingMe = false },
                            onOpenPerson = ::openPerson,
                            onOpenAlbum = { album -> showingMe = false; openAlbum(album) },
                            ownWearsMark = ownQuota?.wearsMark == true,
                            ownBadges = ownBadges,
                            artistPhoto = { artist, album -> services.artwork.of(artist, album)?.backgrounds?.firstOrNull() },
                            coverOf = { collection.cover(it) },
                            albumCover = { artist, title -> services.albumCovers.of(artist, title) },
                            onOpenPost = { post -> openPerson(post.ownerId, post) },
                            onOpenNotice = ::openNotice,
                            onTop = people.isEmpty(),
                            onRecommend = { recommender.picking = true },
                            publishFavorites = { profile ->
                                val user = session?.userId
                                if (user != null && collection.shelf == Shelf.Own && !starterShelf) {
                                    publisher.publishNow(user, profile.favoritesSince, withContext(Dispatchers.Default) { heartedNow() })
                                }
                            },
                        )
                    }
                }
            }
        }
        // Other people's pages, risen over everything as the iPhone's sheet.
        AnimatedVisibility(
            people.isNotEmpty(),
            enter = slideInVertically(tween(320)) { it },
            exit = slideOutVertically(tween(260)) { it },
        ) {
            people.lastOrNull()?.let { page ->
                key(page.userId) {
                    CompositionLocalProvider(LocalSampleFaces provides sampleFaces, LocalMentionOpener provides openMention, LocalHoldMenus provides holdMenus, LocalStationHolds provides stationHolds) {
                        ClearOfSides {
                            ProfileScreen(
                                page,
                                notices = null,
                                images,
                                session?.userId,
                                bottomRoom = 0.dp,
                                playing = null,
                                albumOf = ::albumOf,
                                onBack = { if (people.lastOrNull() === page) people = people.dropLast(1) },
                                onOpenPerson = { openPerson(it) },
                                onOpenAlbum = { album -> people = emptyList(); showingMe = false; openAlbum(album) },
                                artistPhoto = { artist, album -> services.artwork.of(artist, album)?.backgrounds?.firstOrNull() },
                                coverOf = { collection.cover(it) },
                                albumCover = { artist, title -> services.albumCovers.of(artist, title) },
                                onOpenPost = { post -> openPerson(post.ownerId, post) },
                            )
                        }
                    }
                }
            }
        }
        // The profile setup, risen over everything from the Feed tab's introduction. When it ends the feed is read again,
        // so a first post stands at the top, and the bar says the profile is set up.
        AnimatedVisibility(
            settingUp && me != null,
            enter = slideInVertically(tween(320)) { it },
            exit = slideOutVertically(tween(260)) { it },
        ) {
            me?.let { own ->
                ClearOfSides {
                    ProfileSetup(
                        own,
                        images,
                        ownBadges = ownBadges,
                        playing = playingSong,
                        artistPhoto = { artist, album -> services.artwork.of(artist, album)?.backgrounds?.firstOrNull() },
                        keep = services.scope,
                        onDone = { finished ->
                            settingUp = false
                            if (finished) {
                                feedNotes.say(com.rpm.player.core.R.string.ProfileSetup_Done)
                                feedScope.launch { feed.read() }
                            }
                        },
                    )
                }
            }
        }
        // **Over the pages that rise over the app** (the reader's own page, other people's), so the menus and sheets a
        // page opens through OverChrome show above that page and not hidden behind it.
        OverChromeLayer(overChrome)
        // The downloaded albums, risen over the settings tab as the iPhone's sheet.
        AnimatedVisibility(
            showingDownloads,
            enter = slideInVertically(tween(320)) { it },
            exit = slideOutVertically(tween(260)) { it },
        ) {
            ClearOfSides {
                DownloadsPage(
                    downloads.rows,
                    // A song downloaded on its own shows the cover of the record it is from.
                    coverOf = { album ->
                        val record = collection.album(album.key)
                            ?: album.tracks.singleOrNull()?.takeIf { DownloadBook.isSongKey(album.key) }?.let { collection.albumOf[it.rpmId] }
                        record?.let(collection::cover)
                    },
                    images = images,
                    onRemove = downloads.engine::remove,
                    onClose = { showingDownloads = false },
                    explicitOf = { album -> (collection.album(album.key) ?: album).isExplicit },
                    lists = rememberDownloadedLists(collection),
                    total = downloads.total,
                )
            }
        }
        HoldMenuLayer(holdMenus, backdrop)
        if (recommender.picking && me != null) {
            RecommendPicker(
                recommendSources,
                backdrop,
                images,
                onPick = recommender::recommend,
                onClose = { recommender.picking = false },
            )
        }
        val recommending = recommender.draft
        if (recommending != null && me != null) {
            key(recommending) {
                RecommendSheet(
                    recommending,
                    me,
                    backdrop,
                    images,
                    onClose = { recommender.draft = null },
                    // Everyone's Feed shows it too.
                    onSent = { feedScope.launch { feed.read() } },
                )
            }
        }
        SongOverlays(
            services,
            collection,
            backdrop,
            songMenus,
            filing,
            onMake = playlistWrites::make,
            onFiled = { filing = null },
            queueQuestion,
            onAnswered = { start ->
                val asked = questionList
                queueQuestion = null
                questionList = null
                val player = controller
                if (start != null && player != null) {
                    player.start(start)
                    // Discard replaces the queue with the list; keeping the queue plays the whole list only for a key.
                    if (asked != null && (start is QueueStart.Replace || asked.second == Tapped.List)) {
                        services.listStarts.started(collection.shelf, asked.first)
                    }
                }
            },
        )
        // The first-run hints, over everything but the phone on its side: the player's while it is up, the app's
        // otherwise. Not while the welcome, the wait cover or the collections picker is up, and never over another
        // account's collection.
        if (settings.welcomed && !covering && !picking && !sideways && !pagesSideways && collection.shelf == Shelf.Own) {
            val tour = if (playerUp) CoachMark.PLAYER_TOUR.takeIf { playerSettled } else CoachMark.APP_TOUR
            val due = tour?.firstNotNullOfOrNull { mark -> if (settings.hasSeen(mark.key)) null else coachTargets.of(mark.target)?.let { mark to it } }
            when {
                due != null -> {
                    val (mark, target) = due
                    if (!playerUp) LaunchedEffect(mark) { touredNow = true }
                    CoachHint(
                        mark,
                        target,
                        onNext = { settings.seeCoach(mark.key) },
                        // The close key ends the tour it belongs to.
                        onClose = { tour.forEach { settings.seeCoach(it.key) } },
                    )
                }
                !playerUp && touredNow && !settings.hasSeen(CoachMark.DONE) -> CoachFinale(onDone = { settings.seeCoach(CoachMark.DONE) })
            }
        }
        // The welcome, on the very first launch, over the app it opens on.
        if (!settings.welcomed && collection.shelf == Shelf.Own && !covering) {
            Welcome(
                collection,
                images,
                settings,
                welcomeSong,
                welcomeSupport(services),
                desk = uploads,
                quota = ownQuota,
                onOpenUpload = { uploadSheets.upload = true },
                onPlay = { song ->
                    settings.finishWelcome()
                    val album = collection.albumOf[song.rpmId]
                    if (album != null) {
                        val at = album.tracks.indexOfFirst { it.rpmId == song.rpmId }.coerceAtLeast(0)
                        play(queueOf(collection.shelf, album, collection.cover(album), collection.disc(album)), at, Tapped.Song)
                    } else {
                        play(listOf(queued(collection, song)), 0, Tapped.Song)
                    }
                    wiring.leaving = false
                    playerUp = true
                },
                onDone = settings::finishWelcome,
            )
        }
        UploadLayer(
            services,
            uploads,
            uploadSheets,
            backdrop,
            solid = !settings.welcomed,
            onStorage = { supportingFromNudge = true },
            onCollection = {
                tab = Tab.Library
                if (settings.welcomed) opened = emptyList()
            },
        )
        // The supporter pop-up, on every 50th launch for an account that does not pay ([SupporterNudge]). It waits until
        // the app is up with nothing over it: not over the welcome, the wait cover, the player, the stage, a picker, a
        // menu or a sheet.
        val nudgeIdle = settings.welcomed && !covering && !picking && !playerUp && !sideways && filing == null &&
            queueQuestion == null && songMenus.open == null && holdMenus.open == null && overChrome.shown.isEmpty() &&
            !showingMe && people.isEmpty() && !showingDownloads && feedbackShot == null && !supportingFromNudge &&
            !uploadSheets.anyOpen && uploads.newMusic.isEmpty()
        SupporterNudgeWatch(services, settings, nudgeIdle, onDue = { nudging = true })
        if (nudging) {
            SupporterNudgeCard(
                backdrop,
                onSupport = {
                    nudging = false
                    supportingFromNudge = true
                },
                onClose = { nudging = false },
            )
        }
        // A badge just unlocked, celebrated when nothing is over the app, as the supporter pop-up waits; never with it.
        if (celebrating.isNotEmpty() && nudgeIdle && !nudging) {
            BadgeUnlocked(
                celebrating,
                colour = me?.profile?.badgeColour.orEmpty(),
                onWear = { badge ->
                    celebrating = emptyList()
                    services.scope.launch { me?.wear(badge) }
                },
                onClose = { celebrating = emptyList() },
            )
        }
        val nudgedAccount = session?.userId
        if (supportingFromNudge && nudgedAccount != null) {
            val app = LocalContext.current.applicationContext as com.rpm.player.phone.PhoneApplication
            SupporterSheet(app.supporters, nudgedAccount, onClose = { supportingFromNudge = false })
        }
        // Over everything, the player included: the stage is the whole screen while the phone is turned.
        Stage(onStage, now, controller, services, wiring.speakers, onClose = { playerUp = false })
        Reports(services, feedbackShot, onFeedbackClosed = { feedbackShot = null })
    }
    }
}

/**
 * The welcome's supporter ask: for an account the quota says does not pay (a closed beta tester included, as on the
 * settings page). Null while the quota is not known, so a supporter is never asked because the quota has not arrived.
 */
@Composable
private fun welcomeSupport(services: Services): WelcomeSupport? {
    val quota by services.ownFace.quota.collectAsStateWithLifecycle()
    val session by services.auth.session.collectAsStateWithLifecycle()
    val app = LocalContext.current.applicationContext as com.rpm.player.phone.PhoneApplication
    val accountId = session?.userId
    return remember(app, accountId) { accountId?.let { WelcomeSupport(app.supporters, it) } }
        ?.takeIf { quota?.supporterOffer == com.rpm.player.core.cloud.SupporterOffer.BECOME }
}

/**
 * What is drawn over everything for a song or a queue: the open song menu, the playlist picker while a song is being
 * filed (the iPhone's `filing` overlay), and the question asked before a changed queue is replaced (its
 * `confirmationDialog`). Kept apart from [Shell], which only holds their state.
 *
 * @param onMake makes a playlist from the picker's New playlist, with the song being filed in it.
 * @param onAnswered the start the answer to the queue question chose, or null for Cancel.
 */
@Composable
private fun SongOverlays(
    services: Services,
    collection: com.rpm.player.core.library.Collection,
    backdrop: Backdrop,
    songMenus: SongMenuShown,
    filing: CloudTrack?,
    onMake: suspend (name: String, folder: List<String>, tracks: List<CloudTrack>) -> String?,
    onFiled: () -> Unit,
    queueQuestion: QueueQuestion?,
    onAnswered: (QueueStart?) -> Unit,
) {
    val context = LocalContext.current
    // The picker fades in and out over 0.18 s, as the iPhone's overlay does. The song is kept while it fades out, so the
    // panel does not go blank as it leaves.
    // Not state: it only follows [filing], which is.
    val filed = remember { object { var track: CloudTrack? = null } }
    if (filing != null) filed.track = filing
    AnimatedVisibility(filing != null, enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
        val track = filed.track ?: return@AnimatedVisibility
        key(track.rpmId) {
            PlaylistPickSheet(
                track,
                collection,
                backdrop,
                onAdd = { list, song, again ->
                    when (services.ownWriter.addToPlaylist(song.rpmId, list.storeId, again)) {
                        Filed.Added -> null
                        Filed.AlreadyIn -> context.getString(R.string.Rpm_PlaylistPick_AlreadyIn, listName(list.name, context.resources))
                        Filed.Failed -> context.getString(R.string.Rpm_PlaylistPick_Failed)
                    }
                },
                onMake = onMake,
                onClose = onFiled,
            )
        }
    }
    SongMenuLayer(songMenus, backdrop)
    queueQuestion?.let { question ->
        key(question) {
            ActionSheet(
                backdrop,
                stringResource(R.string.Rpm_Queue_DiscardTitle),
                stringResource(R.string.Rpm_Queue_DiscardMessage),
                listOf(
                    DialogKey(stringResource(R.string.Rpm_Queue_Discard), KeyRole.Destructive) { onAnswered(question.discard()) },
                    DialogKey(stringResource(R.string.Rpm_Queue_PlayNowKeep)) { onAnswered(question.keepQueue()) },
                ),
                cancel = DialogKey(stringResource(R.string.Common_Cancel), KeyRole.Cancel) { onAnswered(null) },
            )
        }
    }
}

/**
 * The stage over the app ([StageView]), faded in and out over a quarter of a second. What it shows is held through the
 * fade out, so a stage that closes because the music stopped does not go blank before it has faded.
 */
@Composable
private fun Stage(shown: Boolean, now: NowPlaying?, controller: Player?, services: Services, speakers: Speakers?, onClose: () -> Unit) {
    val activity = LocalContext.current.findActivity()
    var held by remember { mutableStateOf(now) }
    if (now != null) held = now
    AnimatedVisibility(shown, enter = fadeIn(tween(250)), exit = fadeOut(tween(250))) {
        val playing = held
        if (playing != null && controller != null) {
            StageView(playing, controller, services.images, services.audioTap, speakers, onPortrait = { activity?.let(StageOrientation::requestPortrait) }, onClose = onClose)
        }
    }
}

/**
 * The number of stations that home shows: the radio card and the quick selection. This is the same as the TV app's
 * seven.
 */
private const val HOME_STATIONS = 7

/** The most rows each kind of the recommendation picker shows. */
private const val PICK_MOST = 100

/** The radio tab's page over its home: the tuner. */
private const val RADIO_TUNER = "tuner"

/** The radio stack's name for a station group's page: this, then the group's id. */
private const val RADIO_GROUP = "group:"

/**
 * A page that is opened slides in from the right, over the page it was opened from. That page moves back by a
 * third. When the page is put away, it slides back out over that page. This matches a push and a pop on the
 * iPhone's stacks.
 */
private fun <T> AnimatedContentTransitionScope<List<T>>.pushOrPop(): ContentTransform =
    if (targetState.size >= initialState.size) {
        slideInHorizontally { it } togetherWith slideOutHorizontally { -it / 3 }
    } else {
        (slideInHorizontally { -it / 3 } togetherWith slideOutHorizontally { it }).apply { targetContentZIndex = -1f }
    }

/**
 * Between the main tabs, both pages slide the whole width, in the order the tabs stand in the bar ([Tab]): to a tab on
 * the right, the page leaves to the left and the new page comes in from the right; to a tab on the left, the reverse.
 */
private fun AnimatedContentTransitionScope<Tab>.tabSlide(): ContentTransform =
    if (targetState.ordinal > initialState.ordinal) {
        slideInHorizontally(tween(TAB_SLIDE_MS)) { it } togetherWith slideOutHorizontally(tween(TAB_SLIDE_MS)) { -it }
    } else {
        slideInHorizontally(tween(TAB_SLIDE_MS)) { -it } togetherWith slideOutHorizontally(tween(TAB_SLIDE_MS)) { it }
    }

/** How long a slide between two main tabs takes. */
private const val TAB_SLIDE_MS = 280

/** One song to queue, with the names, cover and disc of the record it is on. */
private fun queued(collection: com.rpm.player.core.library.Collection, track: CloudTrack): Queued {
    val album = collection.albumOf[track.rpmId]
    return Queued(
        collection.shelf,
        track,
        album?.album ?: track.album.orEmpty(),
        album?.artist ?: track.artist.orEmpty(),
        album?.let { collection.cover(it) },
        album?.let { collection.disc(it) },
    )
}

/** How long the wait cover stays over the shell at least, and how much longer it waits at most for home's front card:
 * a photograph is a network request, and a slow one must not hold the app (`homeWaitsAtMost` on iPhone). */
private const val COVER_FIRST_MS = 400L

/** How long the player takes to rise before its first-run hints point at its parts. */
private const val PLAYER_RISES_MS = 700L
private const val HOME_WAITS_AT_MOST_MS = 2_100L

/**
 * The wait screen laid over the shell while it is [covering], fading out over 0.35 s when it stops. Its own composable,
 * so the fade redraws only the cover. The words are shown only over the person's own collection, as on iPhone.
 */
@Composable
private fun WaitCover(covering: Boolean, words: Boolean) {
    val shown by animateFloatAsState(if (covering) 1f else 0f, tween(if (covering) 150 else 350), label = "wait cover")
    if (shown <= 0f) return
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = shown }
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } },
    ) {
        Waiting(if (words) stringResource(R.string.Rpm_Library_Reading) else null)
    }
}

/** The wait screen: a spinning glass record, and what is being waited for. The iPhone's `waiting` view is the same. */
@Composable
private fun Waiting(what: String?) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        VinylGround()
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            RecordSpinner(120.dp)
            // The footnote size in iOS's secondary label colour, as the iPhone draws it.
            if (what != null) BasicText(what, style = system(13f).copy(color = Ink.secondary))
            LaunchReadout()
        }
    }
}

/** Whether this build is signed with the Android debug key: the handset and debug builds, never a store build. */
private fun isDebugSigned(context: android.content.Context): Boolean = runCatching {
    val info = context.packageManager.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES)
    val signers = info.signingInfo?.apkContentsSigners.orEmpty()
    val factory = java.security.cert.CertificateFactory.getInstance("X.509")
    signers.any { signer ->
        val cert = factory.generateCertificate(signer.toByteArray().inputStream()) as java.security.cert.X509Certificate
        cert.subjectX500Principal.name.contains("CN=Android Debug")
    }
}.getOrDefault(false)
