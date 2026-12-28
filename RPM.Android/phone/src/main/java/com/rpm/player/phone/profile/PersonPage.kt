package com.rpm.player.phone.profile

import kotlinx.coroutines.CancellationException
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.rpm.player.core.R
import com.rpm.player.core.cloud.ApiException
import com.rpm.player.core.cloud.CommunityClient
import com.rpm.player.core.cloud.PageGround
import com.rpm.player.core.cloud.ProfileSample
import com.rpm.player.core.cloud.setPageGround
import com.rpm.player.core.cloud.setBadges
import com.rpm.player.core.cloud.setBio
import com.rpm.player.core.cloud.setBannerSource
import com.rpm.player.core.cloud.FeedItem
import com.rpm.player.core.cloud.AuthoredReply
import com.rpm.player.core.cloud.FeedShow
import com.rpm.player.core.cloud.ProfileFavorites
import com.rpm.player.core.cloud.Recommend
import com.rpm.player.core.cloud.favorites
import com.rpm.player.core.cloud.FavoriteAlbum
import com.rpm.player.core.cloud.FavoriteSong
import com.rpm.player.core.cloud.FavoriteStation
import com.rpm.player.core.cloud.favoriteAlbums
import com.rpm.player.core.cloud.favoriteSongs
import com.rpm.player.core.cloud.favoriteStations
import com.rpm.player.core.cloud.repliesBy
import com.rpm.player.core.cloud.setSharesFavorites
import com.rpm.player.core.cloud.setSharesPresence
import com.rpm.player.core.cloud.setGlow
import com.rpm.player.core.cloud.Friendship
import com.rpm.player.core.cloud.Notice
import com.rpm.player.core.cloud.PersonProfile
import com.rpm.player.core.cloud.usernameAvailable
import com.rpm.player.core.cloud.setUsername
import com.rpm.player.core.cloud.NameAvailability
import com.rpm.player.core.cloud.MAY_OFFEND
import com.rpm.player.core.cloud.Post
import com.rpm.player.core.cloud.Reply
import com.rpm.player.core.cloud.ReplyTree
import com.rpm.player.core.cloud.ReportTarget
import com.rpm.player.core.cloud.Review
import com.rpm.player.core.cloud.Song
import com.rpm.player.core.cloud.acceptFriend
import com.rpm.player.core.cloud.avatarAddress
import com.rpm.player.core.cloud.bannerAddress
import com.rpm.player.core.cloud.block
import com.rpm.player.core.cloud.clearListening
import com.rpm.player.core.cloud.deleteAvatar
import com.rpm.player.core.cloud.deleteBanner
import com.rpm.player.core.cloud.deletePost
import com.rpm.player.core.cloud.deleteReply
import com.rpm.player.core.cloud.feed
import com.rpm.player.core.cloud.markNoticesRead
import com.rpm.player.core.cloud.notices
import com.rpm.player.core.cloud.ownPage
import com.rpm.player.core.cloud.personPage
import com.rpm.player.core.cloud.post
import com.rpm.player.core.cloud.removeFriend
import com.rpm.player.core.cloud.replies
import com.rpm.player.core.cloud.reply
import com.rpm.player.core.cloud.requestFriend
import com.rpm.player.core.cloud.setAvatar
import com.rpm.player.core.cloud.setBanner
import com.rpm.player.core.cloud.setDisplayName
import com.rpm.player.core.cloud.setListening
import com.rpm.player.core.cloud.unblock
import com.rpm.player.core.cloud.unreadNotices
import com.rpm.player.core.cloud.vote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What a key on someone else's page does to the friendship. */
enum class FriendStep { Add, Cancel, Accept, Decline, Remove }

/**
 * How a post went: posted; held back because it may offend, for the writer to decide ([PersonPage.post] with `ask`);
 * failed ([PersonPage.editTrouble] says why); or nothing to send.
 */
enum class PostResult { Posted, MayOffend, Failed, Nothing }

/**
 * One person's page: their profile, their feed, and the thread that is open on it. It is the iPhone's `PersonPage`.
 * The profile tab holds one for the reader; a name tapped on a review opens one for that person.
 *
 * **The newest read wins, not the last one to answer.** Each read takes a number, and its answer is used only while no
 * newer read has started. Every call runs on the main thread, from the page's scope.
 */
class PersonPage(
    private val community: CommunityClient,
    val userId: String,
    val isOwn: Boolean,
    /** The sample page for a server that has no profile page yet. Null: no sample. See [ProfileSample]. */
    private val sample: (() -> ProfileSample?)? = null,
) {
    /**
     * Whether the page shows the sample: the reader's own page, read from a server that has no feed route yet (404).
     * The page says so above the feed. Writes then fail as they would, except the page ground, which is kept here so
     * it can be tried.
     */
    var isSample by mutableStateOf(false)
        private set

    /**
     * A post to open with its replies once the page has been read: a post opened from the Feed tab, or from a reply on
     * another person's Replies tab. State, so a page already open opens it too.
     */
    var pendingPost by mutableStateOf<Post?>(null)

    /** Whether the edit page opens once this page has been read: a new badge was tapped in the bell or on a push. Only on
     * the reader's own page. */
    var pendingEdit by mutableStateOf(false)
    private var sampled: ProfileSample? = null

    var profile by mutableStateOf<PersonProfile?>(null)
        private set
    var feed by mutableStateOf<List<FeedItem>>(emptyList())
        private set

    /** The `before` of the next feed page; null when there is no more. */
    var next by mutableStateOf<Long?>(null)
        private set

    /** Whether the feed has been read. False while it is read and after a failed read. */
    var answered by mutableStateOf(false)
        private set

    @get:StringRes
    var trouble by mutableStateOf<Int?>(null)
        private set

    /** Whether a read of the page has finished, whether it found the page ([answered]) or failed ([trouble]). */
    val readFinished: Boolean get() = answered || trouble != null

    var sending by mutableStateOf(false)
        private set
    var draft by mutableStateOf("")
    var withSong by mutableStateOf(false)

    /**
     * Why the last change failed: a post, a delete, a friend step, a block, the photo, the banner or the name. The page
     * shows it in a panel. [trouble] is only for a page that could not be read, and takes the place of the feed.
     */
    @get:StringRes
    var editTrouble by mutableStateOf<Int?>(null)
    var saving by mutableStateOf(false)
        private set

    private var newest = 0
    private var readingMore = false

    val photo: String? get() = profile?.let { avatarAddress(it.userId, it.hasAvatar, it.avatarUpdatedAt) }
    val banner: String? get() = profile?.let(::bannerAddress)

    // ── the tabs ──

    /** The tab shown. Every page opens on All posts. */
    var tab by mutableStateOf(ProfileTab.All)

    /** The person's album reviews. A server that does not know `show=reviews` answers the whole feed: its reviews are the tab. */
    val reviews = TabList<FeedItem>({ it.key }) { before ->
        val page = community.feed(userId, before, show = FeedShow.Reviews)
        TabPage(page.items.filterIsInstance<FeedItem.OfReview>(), page.next)
    }

    /**
     * The person's recommendations. A server that does not know `show=recommendations` answers the whole feed, with its
     * plain posts and reviews: the tab is not ready there.
     */
    val recommendations = TabList<FeedItem>({ it.key }) { before ->
        val page = community.feed(userId, before, show = FeedShow.Recommendations)
        if (page.items.any { (it as? FeedItem.OfPost)?.post?.recommend == null }) throw NotReady()
        TabPage(page.items, page.next)
    }

    /** The replies the person wrote, each with the post it is under. */
    val authored = TabList<AuthoredReply>({ it.key }) { before ->
        val page = community.repliesBy(userId, before)
        TabPage(page.items, page.next)
    }

    /** The person's favourites, in sections. Null until read. */
    var favorites by mutableStateOf<ProfileFavorites?>(null)
        private set

    @get:StringRes
    var favoritesTrouble by mutableStateOf<Int?>(null)
        private set

    /** Whether the favourites are due to be read: not read yet, or the page was read again since. */
    var favoritesDue by mutableStateOf(true)
        private set
    private var favoritesTicket = 0

    /** Whether the reader's own switch is being changed. */
    var switchingFavorites by mutableStateOf(false)
        private set

    suspend fun readFavorites() {
        val mine = ++favoritesTicket
        favoritesDue = false
        try {
            val found = community.favorites(userId)
            if (mine != favoritesTicket) return
            favorites = found
            favoritesTrouble = null
        } catch (stop: CancellationException) {
            if (mine == favoritesTicket) favoritesDue = true
            throw stop
        } catch (failed: Exception) {
            if (mine == favoritesTicket) favoritesTrouble = troubleOf(failed)
        }
    }

    /**
     * Turns showing the reader's favourites on their page on or off. On, [publish] then sends what this phone has hearted
     * (the first publish); the tab is read again after. Only on the reader's own page.
     */
    suspend fun shareFavorites(on: Boolean, publish: suspend (PersonProfile) -> Unit) {
        if (!isOwn || switchingFavorites) return
        switchingFavorites = true
        try {
            val own = community.setSharesFavorites(on)
            profile = profile?.copy(sharesFavorites = own.sharesFavorites, favoritesSince = own.favoritesSince) ?: own
            if (own.sharesFavorites) publish(own)
        } catch (stop: CancellationException) {
            throw stop
        } catch (failed: Exception) {
            editTrouble = troubleOf(failed)
            return
        } finally {
            switchingFavorites = false
        }
        readFavorites()
    }

    /** Every favourite song, for Show all: a new list each time it opens. */
    fun allFavoriteSongs() = TabList<FavoriteSong>({ it.artist + "\u001F" + it.title + "\u001F" + it.album }) { before ->
        community.favoriteSongs(userId, before).let { TabPage(it.items, it.next) }
    }

    fun allFavoriteAlbums() = TabList<FavoriteAlbum>({ it.artist + "\u001F" + it.title }) { before ->
        community.favoriteAlbums(userId, before).let { TabPage(it.items, it.next) }
    }

    fun allFavoriteStations() = TabList<FavoriteStation>({ it.station?.uuid.orEmpty() }) { before ->
        community.favoriteStations(userId, before).let { TabPage(it.items, it.next) }
    }

    /** Asks every tab but All posts to be read again the next time it shows: the page was read again. */
    private fun tabsStale() {
        reviews.stale()
        recommendations.stale()
        authored.stale()
        favoritesTicket++
        favoritesDue = true
    }

    // ── reading ──

    suspend fun read() {
        val ticket = ++newest
        try {
            val found = if (isOwn) community.ownPage() else community.personPage(userId)
            val page = try {
                community.feed(userId)
            } catch (missing: ApiException) {
                // The live server answers a route it does not have with 404, or with 401 even for a caller whose own
                // profile was just read with the same session. Either means: no profile pages yet.
                if (missing !is ApiException.NotFound && missing !is ApiException.Unauthorized) throw missing
                val shown = sampled ?: sample?.invoke()?.also { sampled = it } ?: throw missing
                if (ticket != newest) return
                if (!isOwn) {
                    // A sample person's page: their sample profile, and their posts from the sample feed.
                    val person = shown.people[userId] ?: throw missing
                    isSample = true
                    profile = person
                    feed = shown.everyone.filter {
                        when (it) {
                            is FeedItem.OfPost -> it.post.ownerId == userId
                            is FeedItem.OfReview -> it.review.userId == userId
                        }
                    }
                    next = null
                    answered = true
                    trouble = null
                    return
                }
                isSample = true
                profile = found?.let { own ->
                    own.copy(
                        counts = own.counts ?: shown.counts,
                        listening = own.listening ?: shown.listening,
                        pageGround = profile?.pageGround?.takeIf { it.isNotEmpty() } ?: own.pageGround,
                        // What was chosen on the sample page stays; until then the sample's badge.
                        badge = profile?.badge?.takeIf { profile?.badgeColour?.isNotEmpty() == true } ?: own.badge.ifEmpty { shown.badge },
                        badgeColour = profile?.badgeColour?.takeIf { it.isNotEmpty() } ?: own.badgeColour.ifEmpty { shown.badgeColour },
                        bannerSource = profile?.bannerSource?.takeIf { it.isNotEmpty() } ?: own.bannerSource,
                    )
                }
                feed = shown.feed.items.map { it.ownedBy(found) }
                next = null
                answered = true
                trouble = null
                return
            }
            if (ticket != newest) return
            isSample = false
            profile = found
            feed = page.items
            next = page.next
            answered = true
            trouble = null
            tabsStale()
        } catch (stop: CancellationException) {
            throw stop
        } catch (_: Exception) {
            if (ticket == newest) trouble = R.string.Rpm_Profile_Offline
        }
    }

    /**
     * Reads the reader's own profile alone, when nothing has read it yet: the favourites publisher needs to know whether
     * they are on before the page is ever opened. The page itself still reads everything when it opens.
     */
    suspend fun readOwnProfile() {
        if (!isOwn || profile != null) return
        val found = runCatching { community.ownPage() }.getOrNull() ?: return
        if (profile == null) profile = found
    }

    /**
     * Keeps the reader's own switches from a read of their own profile made elsewhere (the settings tab), so the page and
     * the heartbeat follow them without reading the profile again. The whole profile is kept when none was read yet.
     */
    fun keepSwitches(found: PersonProfile) {
        if (!isOwn || found.userId != userId) return
        profile = profile?.copy(sharesPresence = found.sharesPresence, glow = found.glow) ?: found
    }

    /**
     * Turns the online dot on or off. The page and the heartbeat follow at once; a failed write puts the switch back.
     * Returns whether it was stored. Only on the reader's own page.
     */
    suspend fun sharePresence(on: Boolean): Boolean {
        if (!isOwn) return false
        val before = profile?.sharesPresence ?: false
        profile = profile?.copy(sharesPresence = on)
        return try {
            community.setSharesPresence(on)
            true
        } catch (stop: CancellationException) {
            profile = profile?.copy(sharesPresence = before)
            throw stop
        } catch (_: Exception) {
            profile = profile?.copy(sharesPresence = before)
            false
        }
    }

    /** Turns the sparkles around a supporter's photo on or off, at once on the page; a failed write puts it back. */
    suspend fun showGlow(on: Boolean): Boolean {
        if (!isOwn) return false
        val before = profile?.glow ?: true
        profile = profile?.copy(glow = on)
        return try {
            community.setGlow(on)
            true
        } catch (stop: CancellationException) {
            profile = profile?.copy(glow = before)
            throw stop
        } catch (_: Exception) {
            profile = profile?.copy(glow = before)
            false
        }
    }

    suspend fun more() {
        val before = next ?: return
        if (readingMore) return
        readingMore = true
        try {
            val ticket = newest
            val page = runCatching { community.feed(userId, before) }.getOrNull() ?: return
            if (ticket != newest) return
            // A post written while the page was read can appear on two pages; keep the first.
            val known = feed.mapTo(HashSet()) { it.key }
            feed = feed + page.items.filter { it.key !in known }
            next = page.next
        } finally {
            readingMore = false
        }
    }

    // ── the owner's posts ──

    /**
     * Posts the draft. With [ask], a post the server finds may offend is not posted: [PostResult.MayOffend], and the
     * page asks the writer, who can post it anyway (`ask = false`) or change it.
     */
    suspend fun post(song: Song?, ask: Boolean = true): PostResult {
        val body = draft.trim()
        if (!isOwn || body.isEmpty() || sending) return PostResult.Nothing
        sending = true
        try {
            community.post(body, if (withSong) song else null, check = ask)
            // Only the text that was sent is removed. Anything typed while it was on its way stays.
            if (draft.trim() == body) draft = ""
            withSong = false
        } catch (stop: CancellationException) {
            throw stop
        } catch (refused: ApiException.Status) {
            if (refused.code == MAY_OFFEND) return PostResult.MayOffend
            editTrouble = R.string.Rpm_Profile_Offline
            return PostResult.Failed
        } catch (_: Exception) {
            editTrouble = R.string.Rpm_Profile_Offline
            return PostResult.Failed
        } finally {
            sending = false
        }
        read()
        return PostResult.Posted
    }

    /**
     * Posts a recommendation with [note] (which may be empty). With [ask], one the server finds may offend is not
     * posted ([PostResult.MayOffend]). The new post goes to the top of All posts and Recommendations.
     *
     * A server that does not know recommendations yet keeps the note as a plain post and drops the item: that post is
     * deleted again at once, and the answer is [PostResult.Failed] with [editTrouble] saying the page is not ready.
     */
    suspend fun recommend(item: Recommend, note: String, ask: Boolean = true): PostResult {
        if (!isOwn || sending) return PostResult.Nothing
        sending = true
        val posted = try {
            community.post(note.trim(), null, check = ask, recommend = item)
        } catch (stop: CancellationException) {
            throw stop
        } catch (refused: ApiException.Status) {
            if (refused.code == MAY_OFFEND) return PostResult.MayOffend
            // 400 from a server without recommendations: an empty note is refused as an empty post.
            editTrouble = if (refused.code == 400) R.string.Rpm_Profile_TabNotReady else R.string.Rpm_Profile_RecommendFailed
            return PostResult.Failed
        } catch (_: Exception) {
            editTrouble = R.string.Rpm_Profile_RecommendFailed
            return PostResult.Failed
        } finally {
            sending = false
        }
        if (posted.recommend?.known != true) {
            runCatching { community.deletePost(posted.postId) }
            editTrouble = R.string.Rpm_Profile_TabNotReady
            return PostResult.Failed
        }
        val entry = FeedItem.OfPost(posted)
        feed = listOf(entry) + feed.filterNot { it.key == entry.key }
        recommendations.change { list -> listOf(entry) + list.filterNot { it.key == entry.key } }
        return PostResult.Posted
    }

    /** Whether the reader could take [username] now; null when it could not be asked. */
    suspend fun checkUsername(username: String): NameAvailability? = community.usernameAvailable(username)

    /** Deletes one of the owner's posts. True when it is gone; on the sample page it goes from here only. */
    suspend fun delete(post: Post): Boolean {
        if (!isSample) {
            runCatching { community.deletePost(post.postId) }.onFailure { editTrouble = R.string.Rpm_Profile_Offline; return false }
        }
        val key = FeedItem.OfPost(post).key
        feed = feed.filterNot { it.key == key }
        recommendations.change { list -> list.filterNot { it.key == key } }
        if (openPost?.postId == post.postId) closeThread()
        return true
    }

    suspend fun vote(post: Post, value: Int) {
        val changed = runCatching { community.vote(post, value) }.getOrNull() ?: return
        // The answer carries the post as the server holds it; one from a server that drops the recommendation keeps
        // the one shown.
        val shown = if (changed.recommend == null && post.recommend != null) changed.copy(recommend = post.recommend) else changed
        val swap = { list: List<FeedItem> -> list.map { if (it is FeedItem.OfPost && it.post.postId == shown.postId) FeedItem.OfPost(shown) else it } }
        feed = swap(feed)
        recommendations.change(swap)
        authored.change { list -> list.map { if (it.post.postId == shown.postId) it.copy(post = shown) else it } }
        if (openPost?.postId == shown.postId) openPost = shown
    }

    suspend fun voteReview(review: Review, value: Int) {
        val changed = community.vote(review.albumId, review.userId, value) ?: return
        val swap = { list: List<FeedItem> -> list.map { if (it is FeedItem.OfReview && it.review.albumId == changed.albumId) FeedItem.OfReview(it.review.with(changed)) else it } }
        feed = swap(feed)
        reviews.change(swap)
    }

    /** Votes on a reply on the Replies tab, in place. */
    suspend fun vote(item: AuthoredReply, value: Int) {
        val changed = runCatching { community.vote(item.ownerId, item.reply, value) }.getOrNull() ?: return
        authored.change { list -> list.map { if (it.key == item.key) it.copy(reply = changed) else it } }
    }

    /** Returns null when the report was sent, or why it failed. */
    suspend fun report(post: Post, reason: String, note: String): Int? =
        runCatching { community.report(ReportTarget.Post(post.ownerId, post.postId), reason, note.ifEmpty { null }) }
            .fold({ null }, { R.string.Rpm_Profile_Offline })

    // ── the person ──

    /**
     * Reports this person, or the writer of [from] with that post as what made the reader report them. Null when it
     * was sent, or why it failed.
     */
    suspend fun reportPerson(reason: String, note: String, from: Post? = null): Int? {
        val target = from?.let { ReportTarget.User(it.ownerId, it.ownerId, it.postId) } ?: ReportTarget.User(userId)
        if (target.userId == userId && isOwn) return null
        return runCatching { community.report(target, reason, note.ifEmpty { null }) }.fold({ null }, { R.string.Rpm_Profile_Offline })
    }

    suspend fun friend(step: FriendStep) {
        runCatching {
            when (step) {
                FriendStep.Add -> community.requestFriend(userId)
                FriendStep.Accept -> community.acceptFriend(userId)
                FriendStep.Cancel, FriendStep.Decline, FriendStep.Remove -> community.removeFriend(userId)
            }
        }.onFailure { editTrouble = R.string.Rpm_Profile_Offline; return }
        read()
    }

    suspend fun block() {
        runCatching { community.block(userId) }.onFailure { editTrouble = R.string.Rpm_Profile_Offline; return }
        read()
    }

    suspend fun unblock() {
        runCatching { community.unblock(userId) }.onFailure { editTrouble = R.string.Rpm_Profile_Offline; return }
        read()
    }

    // ── the owner's page ──

    /**
     * Sends the badges this phone worked out when the server does not hold them all yet. The server notifies the reader
     * of each new one. Only on the reader's own page, once it is read: the badge shown and its colour go with them.
     * Returns the badges the server took that it did not hold before, oldest first: empty when there were none. The
     * caller reads the notification count again and celebrates them ([BadgeUnlocked]).
     */
    suspend fun reportBadges(unlocked: List<String>): List<String> {
        val shown = profile ?: return emptyList()
        if (!isOwn || isSample || unlocked.all { it in shown.badges }) return emptyList()
        val stored = runCatching { community.setBadges(unlocked, shown.badge, shown.badgeColour) }.getOrNull() ?: return emptyList()
        profile = profile?.copy(badges = stored.badges)
        return stored.badges.filter { it !in shown.badges }
    }

    /**
     * Shows [badge] under the reader's name, in the colour the page has now. Only on the reader's own page. Returns true
     * when the server took it.
     */
    suspend fun wear(badge: String): Boolean {
        val shown = profile ?: return false
        if (!isOwn || isSample) return false
        val stored = runCatching { community.setBadges(shown.badges, badge, shown.badgeColour) }.getOrNull() ?: return false
        profile = profile?.copy(badges = stored.badges, badge = stored.badge, badgeColour = stored.badgeColour)
        return true
    }

    /**
     * Saves everything changed on the edit page: the name, the photo, the banner and where it comes from, the
     * background, and the badge with its colour. Each part is sent only when it changed. Returns true when all of it was
     * saved; otherwise [editTrouble] says why, and the edit page stays open with the changes, to try again.
     *
     * On the sample page the banner's source, the background and the badge are kept here only, as the server cannot keep
     * them yet; [read] keeps them over the sample.
     *
     * @param ownBadges the badges this phone worked out, sent with the badge so one unlocked since the last send can be
     *   chosen at once.
     */
    internal suspend fun save(edit: PageEdit, ownBadges: List<String>): Boolean {
        val shown = profile ?: return false
        if (saving) return false
        saving = true
        try {
            // The username first: it is the one that can be taken from under the reader, and it never changes after.
            val username = PersonProfile.normalUsername(edit.username)
            if (shown.username.isEmpty() && username.isNotEmpty()) {
                try {
                    community.setUsername(username)
                    // Kept here at once, so a later part failing does not send it again on the next try.
                    profile = profile?.copy(username = username)
                } catch (refused: ApiException.Status) {
                    editTrouble = when (refused.code) {
                        409 -> R.string.Profile_NameTaken
                        400 -> R.string.Profile_NameNotAllowed
                        else -> R.string.Rpm_Profile_Offline
                    }
                    return false
                }
            }
            val name = edit.name.trim()
            // Compared with what the server holds now, not what the page opened with: a name saved by an earlier try
            // that failed further on is not sent again (it would be refused for the next 14 days).
            if (name != (profile?.displayName ?: edit.nameAtStart)) {
                try {
                    community.setDisplayName(name)
                    profile = profile?.copy(displayName = name, displayNameChangedAt = System.currentTimeMillis())
                } catch (refused: ApiException.Status) {
                    editTrouble = when (refused.code) {
                        409 -> R.string.Profile_NameTooSoon
                        400 -> R.string.Profile_NameNotAllowed
                        else -> R.string.Rpm_Profile_Offline
                    }
                    return false
                }
            }
            val bio = edit.bio.trim()
            if (bio != (profile?.bio ?: edit.bioAtStart)) {
                try {
                    community.setBio(bio)
                    profile = profile?.copy(bio = bio)
                } catch (refused: ApiException.Status) {
                    editTrouble = if (refused.code == 400) R.string.Profile_NameNotAllowed else R.string.Rpm_Profile_Offline
                    return false
                }
            }
            val photo = edit.photo
            if (photo != null) community.setAvatar(photo, "image/jpeg") else if (edit.dropPhoto) community.deleteAvatar()
            val banner = edit.banner
            if (banner != null) community.setBanner(banner, "image/jpeg") else if (edit.dropBanner) community.deleteBanner()
            val badges = (shown.badges + ownBadges).distinct()
            if (isSample) {
                profile = profile?.copy(
                    bannerSource = if (edit.follows) "listening" else "photo",
                    pageGround = edit.ground.wire,
                    badges = badges,
                    badge = edit.badge,
                    badgeColour = edit.colour,
                )
            } else {
                if (edit.follows != edit.followsAtStart) community.setBannerSource(edit.follows)
                if (edit.ground != edit.groundAtStart) community.setPageGround(edit.ground)
                if (edit.badge != edit.badgeAtStart || edit.colour != edit.colourAtStart) community.setBadges(badges, edit.badge, edit.colour)
            }
            editTrouble = null
        } catch (stop: CancellationException) {
            throw stop
        } catch (_: Exception) {
            editTrouble = R.string.Rpm_Profile_Offline
            return false
        } finally {
            saving = false
        }
        read()
        return true
    }

    // ── the open thread ──

    var openPost by mutableStateOf<Post?>(null)
        private set
    var replies by mutableStateOf<List<Reply>>(emptyList())
        private set
    var threadAnswered by mutableStateOf(false)
        private set

    @get:StringRes
    var threadTrouble by mutableStateOf<Int?>(null)
        private set
    var replying by mutableStateOf(false)
        private set
    var replyDraft by mutableStateOf("")

    /** The reply the box answers; null for the post itself. */
    var replyingTo by mutableStateOf<Reply?>(null)

    private var threadTicket = 0

    val replyLines: List<ReplyTree.Line>
        get() = openPost?.let { ReplyTree(it.postId, replies).lines }.orEmpty()

    /**
     * Opens [pendingPost] with its replies, once a read of the page has finished.
     *
     * The replies are read on [scope], not in the caller: the caller is an effect with [pendingPost] as its key, so it is
     * stopped as soon as the post is taken here.
     */
    fun openPendingPost(scope: CoroutineScope) {
        val post = pendingPost ?: return
        if (!readFinished) return
        pendingPost = null
        scope.launch { open(post) }
    }

    suspend fun open(post: Post) {
        openPost = post
        replies = emptyList()
        threadAnswered = false
        threadTrouble = null
        replyingTo = null
        readThread()
    }

    /** Reads the replies of a thread that was left open before they arrived: the page was closed during the read. */
    suspend fun readUnansweredThread() {
        if (openPost != null && !threadAnswered) readThread()
    }

    fun closeThread() {
        openPost = null
        replies = emptyList()
        replyingTo = null
    }

    private suspend fun readThread() {
        val post = openPost ?: return
        val ticket = ++threadTicket
        if (isSample) {
            replies = sampled?.replies?.get(post.postId).orEmpty()
            threadAnswered = true
            return
        }
        try {
            val said = community.replies(post.ownerId, post.postId)
            if (ticket != threadTicket || openPost?.postId != post.postId) return
            replies = said
            threadAnswered = true
            threadTrouble = null
        } catch (stop: CancellationException) {
            throw stop
        } catch (_: Exception) {
            if (ticket == threadTicket) threadTrouble = R.string.Rpm_Profile_Offline
        }
    }

    suspend fun sendReply() {
        val post = openPost ?: return
        val body = replyDraft.trim()
        if (body.isEmpty() || replying) return
        replying = true
        try {
            community.reply(post.ownerId, post.postId, replyingTo?.replyId, body)
            if (replyDraft.trim() == body) replyDraft = ""
            replyingTo = null
        } catch (stop: CancellationException) {
            throw stop
        } catch (_: Exception) {
            threadTrouble = R.string.Rpm_Profile_Offline
            return
        } finally {
            replying = false
        }
        readThread()
        // The feed has no read of a single post, so the first page is read again for the post's reply count.
        read()
    }

    suspend fun voteReply(reply: Reply, value: Int) {
        val post = openPost ?: return
        val changed = runCatching { community.vote(post.ownerId, reply, value) }.getOrNull() ?: return
        replies = replies.map { if (it.replyId == changed.replyId) changed else it }
    }

    suspend fun deleteReply(reply: Reply) {
        val post = openPost ?: return
        runCatching { community.deleteReply(post.ownerId, post.postId, reply.replyId) }
            .onFailure { threadTrouble = R.string.Rpm_Profile_Offline; return }
        readThread()
        read()
    }

    suspend fun reportReply(reply: Reply, reason: String, note: String): Int? {
        val post = openPost ?: return null
        return runCatching { community.report(ReportTarget.Reply(post.ownerId, post.postId, reply.replyId), reason, note.ifEmpty { null }) }
            .fold({ null }, { R.string.Rpm_Profile_Offline })
    }

    val friendship: Friendship get() = profile?.friendship ?: Friendship.None
}

/** A sample entry shown as written by [owner]: the reader's own name, on their own page. */
private fun FeedItem.ownedBy(owner: PersonProfile?): FeedItem {
    val name = owner?.displayName.orEmpty()
    val id = owner?.userId.orEmpty()
    return when (this) {
        is FeedItem.OfPost -> FeedItem.OfPost(post.copy(ownerId = id, authorName = name))
        is FeedItem.OfReview -> FeedItem.OfReview(review.copy(userId = id, authorName = name))
    }
}

/** The reader's notifications, and the count on the badge. It is the iPhone's `Notices`. */
class Notices(private val community: CommunityClient, private val sample: (() -> ProfileSample?)? = null) {
    var unread by mutableIntStateOf(0)
        private set
    var items by mutableStateOf<List<Notice>>(emptyList())
        private set
    var next by mutableStateOf<String?>(null)
        private set
    var answered by mutableStateOf(false)
        private set

    @get:StringRes
    var trouble by mutableStateOf<Int?>(null)
        private set

    /** Whether the list is open over the reader's own page. */
    var showing by mutableStateOf(false)

    /** Whether the person sees the list now: it is open and the app is in front. A push then shows no notification. */
    var onScreen = false

    /** Whether the sample's notifications were shown: its count then stays read, as real ones do. */
    private var sampleSeen = false

    /** One post by its ids, for a notification that names it: null when it is gone, thrown on a failure. */
    suspend fun readPost(ownerId: String, postId: String): Post? = community.post(ownerId, postId)

    /** Reads the count for the badge. A failure keeps the last count. */
    suspend fun readUnread() {
        try {
            unread = community.unreadNotices()
        } catch (missing: ApiException) {
            // A server with no notifications yet (404, or 401 for a route it does not have): the sample's count, so the
            // badge can be seen.
            if (missing is ApiException.NotFound || missing is ApiException.Unauthorized) {
                sample?.invoke()?.let { unread = if (sampleSeen) 0 else it.notices.unread }
            }
        } catch (_: Exception) {
            // The last count stays.
        }
    }

    /** Reads the first page, then marks everything on it as read: the list is on screen. */
    suspend fun read() {
        try {
            val page = try {
                community.notices()
            } catch (missing: ApiException) {
                if (missing !is ApiException.NotFound && missing !is ApiException.Unauthorized) throw missing
                sample?.invoke()?.notices?.also { items = it.items; next = null; answered = true; trouble = null; unread = 0; sampleSeen = true } ?: throw missing
                return
            }
            items = page.items
            next = page.next
            answered = true
            trouble = null
            val newest = page.items.firstOrNull()
            if (newest != null && page.unread > 0) {
                runCatching { community.markNoticesRead(newest.id) }
                unread = 0
            }
        } catch (stop: CancellationException) {
            throw stop
        } catch (_: Exception) {
            trouble = R.string.Rpm_Profile_Offline
        }
    }

    private var readingMore = false

    suspend fun more() {
        val before = next ?: return
        if (readingMore) return
        readingMore = true
        try {
            val page = runCatching { community.notices(before) }.getOrNull() ?: return
            val known = items.mapTo(HashSet()) { it.id }
            items = items + page.items.filter { it.id !in known }
            next = page.next
        } finally {
            readingMore = false
        }
    }

    suspend fun answer(userId: String, accept: Boolean) {
        runCatching { if (accept) community.acceptFriend(userId) else community.removeFriend(userId) }
        items = items.filterNot { it.kind == Notice.FRIEND_REQUEST && it.fromUserId == userId }
    }
}

/**
 * Sends what plays to the reader's profile, as "listening to". It is the iPhone's `ListeningShare`.
 *
 * At most one send a minute: a song that changes faster waits, and only the newest one is sent. The same song noted
 * again within 20 minutes is not sent again. After that it is, because the server stops showing a song 30 minutes
 * after it was sent.
 */
class ListeningShare(private val community: CommunityClient, private val scope: CoroutineScope) {
    private var sentKey: String? = null
    private var sentAt = 0L
    private var waiting: Job? = null

    fun note(song: Song?) {
        waiting?.cancel()
        waiting = null
        if (song == null || song.title.isEmpty()) {
            if (sentKey == null) return
            sentKey = null
            sentAt = 0
            scope.launch { runCatching { community.clearListening() } }
            return
        }
        val key = song.artist + "\u001F" + song.title
        val now = System.currentTimeMillis()
        if (key == sentKey && now - sentAt < 20 * 60_000L) return
        val wait = if (sentAt == 0L) 0L else (60_000L - (now - sentAt)).coerceAtLeast(0)
        waiting = scope.launch {
            if (wait > 0) delay(wait)
            sentKey = key
            sentAt = System.currentTimeMillis()
            runCatching { community.setListening(song) }
        }
    }
}
