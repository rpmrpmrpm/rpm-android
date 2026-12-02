package com.rpm.player.phone.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import com.rpm.player.core.R
import com.rpm.player.core.cloud.FeedItem
import com.rpm.player.core.cloud.FeedReview
import com.rpm.player.core.cloud.Post
import com.rpm.player.core.cloud.Song
import androidx.compose.ui.geometry.Rect
import com.rpm.player.phone.design.PullDownMenu
import com.rpm.player.phone.design.PullItem
import com.rpm.player.core.library.CloudAlbum
import com.rpm.player.core.library.Cover
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import com.rpm.player.phone.player.Spinner
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.rpm.player.phone.design.OverChrome
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.PageHeading
import com.rpm.player.phone.design.UnderHeader
import com.rpm.player.phone.design.backdropSource
import com.rpm.player.phone.design.dissolvesAtTop
import com.rpm.player.phone.design.scrolled
import com.rpm.player.phone.design.kicker
import com.rpm.player.phone.design.rememberBackdrop
import com.rpm.player.phone.library.HeaderKey
import com.rpm.player.phone.library.Said
import com.rpm.player.phone.library.ReportSheet
import com.rpm.player.phone.library.KeyGroup
import com.rpm.player.phone.ui.VinylGround
import kotlinx.coroutines.launch

private val MARGIN = 20.dp

/** How long the feed's first answer takes to fade in over the waiting wheel (0.25 s, ease out, on iPhone). */
private const val FIRST_FADE_MS = 250

/**
 * The Feed tab: everyone's posts and album reviews, newest first. Its header is the collection's: the title, a line under it, and its
 * keys on one glass capsule at the right; the one key here opens the reader's own profile page, with a dot while
 * notifications wait. It is the iPhone's `FeedPage`.
 *
 * A post's name or photo opens that person's page; the post itself opens on their page with its replies. A review opens
 * whole over the tab.
 *
 * @param me the reader's user id, so their own posts cannot be voted on.
 * @param unread how many notifications wait, for the dot on the profile key.
 */
@Composable
fun FeedScreen(
    feed: FeedBook,
    images: ImageLoader,
    me: String?,
    unread: Int,
    bottomRoom: Dp,
    onMyProfile: () -> Unit,
    onOpenPerson: (String) -> Unit,
    onOpenPost: (Post) -> Unit,
    /** The reader's own copy of a reviewed album; null when it is not in their collection. */
    albumOf: (FeedReview) -> CloudAlbum?,
    coverOf: (CloudAlbum) -> Cover?,
    albumCover: (suspend (artist: String, title: String) -> String?)?,
    onOpenAlbum: (CloudAlbum) -> Unit,
    /** The reader's own page, for the post box at the top; null while signed out, and there is no box then. */
    own: PersonPage? = null,
    /** The song playing on this phone, for the post box's switch; null when nothing is. */
    playing: Song? = null,
    /** The bar at the foot that says what the reader just did. */
    notes: FeedNotes = remember { FeedNotes() },
    /** The people the reader sees less of ("Show less from this user"), by user id. */
    lessFrom: Set<String> = emptySet(),
    onShowLess: (userId: String, less: Boolean) -> Unit = { _, _ -> },
) {
    // The review open in full, by its key, so its votes stay current.
    var reading by remember { mutableStateOf<String?>(null) }
    // The post whose corner menu is open, and where its key is.
    var postMenu by remember { mutableStateOf<Pair<Post, Rect>?>(null) }
    // The reader's own post waiting on "Delete this post?".
    var deleting by remember { mutableStateOf<Post?>(null) }
    // A post the server found may offend, waiting on the writer.
    var offending by remember { mutableStateOf(false) }
    // A post being reported, and whether it is its writer who is reported.
    var reporting by remember { mutableStateOf<Pair<Post, Boolean>?>(null) }

    /** Sends the post box's draft and says how it went in the bar; a post that may offend is asked about first. */
    suspend fun sendPost(own: PersonPage, ask: Boolean) {
        when (own.post(playing, ask)) {
            PostResult.Posted -> {
                notes.say(R.string.Feed_Posted)
                feed.read()
            }
            PostResult.MayOffend -> offending = true
            PostResult.Failed -> own.editTrouble?.let { trouble ->
                own.editTrouble = null
                notes.say(trouble)
            }
            PostResult.Nothing -> Unit
        }
    }
    val scope = rememberCoroutineScope()
    val page = rememberBackdrop()
    val ground = rememberBackdrop()
    val list = rememberLazyListState()
    // A touch anywhere on the tab but the post box, or a scroll, lets go of the box and puts the keyboard away.
    val postBox = remember { PostBoxHold() }
    LetGoOnScroll(postBox, list.interactionSource)
    LaunchedEffect(Unit) { feed.read() }
    // The first answer fades in over the waiting wheel, so the page does not change at once some time after it has slid
    // in (`FeedPage.settled` on iPhone). A feed already answered when the tab is shown, and a later read, change the
    // rows without it.
    val settled = feed.answered || feed.trouble != null
    val firstFade = remember(feed) { if (settled) null else Animatable(0f) }
    LaunchedEffect(feed, settled) { if (settled) firstFade?.animateTo(1f, tween(FIRST_FADE_MS, easing = EaseOut)) }
    val fading = if (firstFade == null) Modifier else Modifier.graphicsLayer { alpha = firstFade.value }

    Box(Modifier.fillMaxSize().backdropSource(page).letsGoOfPostBox(postBox)) {
        UnderHeader(ground, ground = { VinylGround() }, header = {
            Column(Modifier.statusBarsPadding()) {
                Box(Modifier.padding(start = MARGIN, end = 16.dp, bottom = 10.dp)) {
                    PageHeading(stringResource(R.string.Rpm_Tab_Feed), if (feed.isSample) stringResource(R.string.Rpm_Profile_SampleNote) else "") {
                        Box {
                            val label = stringResource(R.string.Rpm_Feed_MyProfile)
                            KeyGroup(ground) {
                                Box(Modifier.semantics { contentDescription = label }) { HeaderKey(Glyph.profile, onMyProfile) }
                            }
                            if (unread > 0) {
                                Box(Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp).size(10.dp).clip(CircleShape).background(Ink.red))
                            }
                        }
                    }
                }
            }
        }) { top ->
            // What scrolls up under the header fades out, as on the collection.
            LazyColumn(Modifier.fillMaxSize().dissolvesAtTop(top) { list.scrolled() }, state = list) {
                item(key = "top") { Spacer(Modifier.height(top + 4.dp)) }
                // The reader's post box, as on their own page: a post written here goes out at once, and the feed is
                // read again so it stands at the top.
                if (own != null) {
                    item(key = "box", contentType = "box") {
                        PostBox(own, playing, Modifier.padding(horizontal = MARGIN).padding(bottom = 14.dp), hold = postBox) {
                            scope.launch { sendPost(own, ask = true) }
                        }
                    }
                }
                val trouble = feed.trouble
                when {
                    trouble != null -> item(key = "trouble") { Quiet(stringResource(trouble), fading.padding(horizontal = MARGIN)) }
                    feed.answered && feed.items.isEmpty() -> item(key = "empty") {
                        Quiet(stringResource(R.string.Rpm_Feed_Empty), fading.padding(horizontal = MARGIN))
                    }
                    // The first read is not answered yet: the wheel stands where the posts will be.
                    !feed.answered && feed.items.isEmpty() -> item(key = "waiting") {
                        Box(
                            Modifier.fillMaxWidth().padding(horizontal = MARGIN).padding(vertical = 16.dp)
                                .animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = tween(FIRST_FADE_MS, easing = EaseOut)),
                            contentAlignment = Alignment.Center,
                        ) { Spinner(20.dp, Color.White) }
                    }
                    else -> items(thinned(feed.items, lessFrom), key = { it.key }, contentType = { if (it is FeedItem.OfPost) "post" else "review" }) { item ->
                        val modifier = fading.padding(horizontal = MARGIN).padding(bottom = 12.dp)
                        when (item) {
                            is FeedItem.OfPost -> {
                                val post = item.post
                                PostRow(
                                    post,
                                    rememberFace(post.ownerId, post.hasAvatar),
                                    images,
                                    isOwn = post.ownerId == me,
                                    supporter = post.authorSupporter,
                                    modifier = modifier,
                                    onVote = { value -> scope.launch { feed.vote(post, value) } },
                                    onOpen = { onOpenPost(post) },
                                    // The reader's own posts have Delete in their menu; everyone else's, report and block.
                                    onMenu = if (post.authorDeleted) null else { at -> postMenu = post to at },
                                    onPerson = { onOpenPerson(post.ownerId) },
                                )
                            }
                            is FeedItem.OfReview -> {
                                val review = item.review
                                ReviewRow(
                                    review,
                                    isOwn = review.userId == me,
                                    albumOf(review),
                                    coverOf,
                                    albumCover,
                                    images,
                                    modifier,
                                    onVote = { value -> scope.launch { feed.voteReview(review, value) } },
                                    onRead = { reading = item.key },
                                    author = { ReviewAuthor(review, images) { onOpenPerson(review.userId) } },
                                )
                            }
                        }
                    }
                }
                if (feed.next != null) {
                    item(key = "more") {
                        LaunchedEffect(feed.next) { feed.more() }
                        Spacer(Modifier.height(40.dp))
                    }
                }
                item(key = "foot") { Spacer(Modifier.height(40.dp + bottomRoom)) }
            }
        }
    }

    postMenu?.let { (post, at) ->
        val name = post.authorName
        val items = if (post.ownerId == me) {
            listOf(PullItem(stringResource(R.string.Rpm_Profile_DeletePost), destructive = true) { deleting = post })
        } else listOf(
            PullItem(stringResource(R.string.Feed_ReportPost)) { reporting = post to false },
            PullItem(stringResource(R.string.Feed_ReportUser)) { reporting = post to true },
            PullItem(stringResource(R.string.Feed_ShowLess)) {
                onShowLess(post.ownerId, true)
                notes.say(R.string.Feed_ShownLess, name, undo = { onShowLess(post.ownerId, false) })
            },
            PullItem(stringResource(R.string.Feed_Block), destructive = true) {
                scope.launch {
                    if (feed.block(post.ownerId)) {
                        notes.say(R.string.Feed_Blocked, name, undo = { scope.launch { feed.unblock(post.ownerId) } })
                    } else {
                        notes.say(R.string.Rpm_Profile_Offline)
                    }
                }
            },
        )
        OverChrome { PullDownMenu(page, at, items, onDismiss = { postMenu = null }) }
    }
    deleting?.let { post ->
        DeletePostSheet(
            page,
            onDelete = {
                deleting = null
                scope.launch { notes.say(if (feed.delete(post)) R.string.Feed_Deleted else R.string.Rpm_Profile_Offline) }
            },
            onCancel = { deleting = null },
        )
    }
    if (offending && own != null) {
        MayOffendSheet(
            page,
            onPostAnyway = {
                offending = false
                scope.launch { sendPost(own, ask = false) }
            },
            onEdit = { offending = false },
        )
    }
    reporting?.let { (post, aboutPerson) ->
        val name = post.authorName
        OverChrome {
            ReportSheet(
                if (aboutPerson) stringResource(R.string.Report_WhyPerson, name) else stringResource(R.string.Report_WhyPost),
                page,
                bottomRoom,
                onSend = { reason, note -> if (feed.report(post, aboutPerson, reason, note)) null else Said(R.string.Rpm_Profile_Offline) },
                onClose = { reporting = null },
                onSent = {
                    reporting = null
                    if (aboutPerson) notes.say(R.string.Feed_ReportedUser, name) else notes.say(R.string.Feed_ReportedPost)
                },
            )
        }
    }
    OverChrome { FeedNoteBar(notes, bottomRoom) }

    // The review read in full, over the tab and the tab bar. It is looked up in the feed each time, so a vote shows at once.
    val open = reading?.let { key -> feed.items.firstOrNull { it.key == key } as? FeedItem.OfReview }?.review
    OverChrome {
        AnimatedVisibility(open != null, enter = slideInVertically(tween(320)) { it }, exit = slideOutVertically(tween(260)) { it }) {
            val shown = remember { androidx.compose.runtime.mutableStateOf<FeedReview?>(null) }
            open?.let { shown.value = it }
            shown.value?.let { review ->
                ReviewPage(
                    review,
                    isOwn = review.userId == me,
                    album = albumOf(review),
                    coverOf = coverOf,
                    albumCover = albumCover,
                    images = images,
                    ground = "",
                    onVote = { value -> scope.launch { feed.voteReview(review, value) } },
                    onOpenAlbum = { album -> reading = null; onOpenAlbum(album) },
                    onClose = { reading = null },
                    author = { ReviewAuthor(review, images) { reading = null; onOpenPerson(review.userId) } },
                )
            }
        }
    }
}
