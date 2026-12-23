package com.rpm.player.core.cloud

import com.rpm.player.core.auth.AuthClient
import com.rpm.player.core.auth.AuthWire
import com.rpm.player.core.auth.Session
import com.rpm.player.core.auth.SessionStore
import com.rpm.player.core.net.WireJson
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The profile page's calls and wire types. It is the iPhone's `ProfilePageClientTests`, on the same fixtures. Nothing
 * goes to the network: every request is answered by an interceptor here.
 */
class ProfilePageClientTest {

    private class Signed : SessionStore {
        override fun read() = Session("u", "e", "n", accessToken = "t", refreshToken = "r", expiresAtMillis = Long.MAX_VALUE)
        override fun write(session: Session) {}
        override fun clear() {}
    }

    private object NoWire : AuthWire {
        override suspend fun login(email: String, password: String) = error("not used")
        override suspend fun startSocial(provider: com.rpm.player.core.auth.Provider, returnTo: com.rpm.player.core.auth.SocialReturn) = error("not used")
        override suspend fun poll(sessionId: String) = error("not used")
        override suspend fun collect(sessionId: String, code: String) = error("not used")
        override suspend fun refresh(refreshToken: String) = error("not used")
        override suspend fun revoke(refreshToken: String) = error("not used")
        override suspend fun deleteAccount(accessToken: String, confirmEmail: String) = error("not used")
        override suspend fun register(name: String, email: String, password: String) = error("not used")
        override suspend fun confirm(email: String, code: String) = error("not used")
        override suspend fun resendCode(email: String) = error("not used")
        override suspend fun forgotPassword(email: String) = error("not used")
        override suspend fun resetPassword(email: String, code: String, password: String) = error("not used")
    }

    private val asked = mutableListOf<Request>()

    private fun community(json: String = "{}", code: Int = 200): CommunityClient {
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                asked += chain.request()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("")
                    .body(json.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val auth = AuthClient(NoWire, Signed(), clock = { 0L }).apply { load() }
        return CommunityClient(http, auth)
    }

    private fun bytes(request: Request): ByteArray {
        val buffer = Buffer()
        request.body!!.writeTo(buffer)
        return buffer.readByteArray()
    }

    private fun sent(request: Request): JsonObject = WireJson.parseToJsonElement(String(bytes(request))).jsonObject

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.content

    private fun fixture(name: String): String = javaClass.getResource("/fixtures/$name.json")!!.readText()

    @Serializable
    private data class RepliesFixture(val items: List<Reply>)

    // ── reading ──

    @Test fun aProfileReadsThePageFields() {
        val profile = WireJson.decodeFromString(PersonProfile.serializer(), fixture("profile-page"))
        assertTrue(profile.hasBanner)
        assertEquals(1_790_000_000_456L, profile.bannerUpdatedAt)
        assertEquals("Once in a Lifetime", profile.listening?.song?.title)
        assertEquals(1610, profile.counts?.albums)
        assertEquals(Friendship.Incoming, profile.friendship)
        assertFalse(profile.blocked)
        assertTrue(profile.sharesListening)
    }

    @Test fun aFriendshipWordFromANewerServerReadsAsNone() {
        val profile = WireJson.decodeFromString(PersonProfile.serializer(), """{"userId":"u1","friendship":"following"}""")
        assertEquals(Friendship.None, profile.friendship)
        val own = WireJson.decodeFromString(PersonProfile.serializer(), """{"userId":"u1","friendship":"self"}""")
        assertEquals(Friendship.Own, own.friendship)
    }

    @Test fun theFeedReadsPostsAndReviewsAndSkipsUnknownKinds() = runTest {
        val page = community(fixture("profile-feed")).feed("u-ana", before = 42)
        assertEquals(2, page.items.size)
        assertEquals(1_790_000_100_000L, page.next)
        assertEquals("limit=20&before=42", asked.single().url.query)

        val post = (page.items[0] as FeedItem.OfPost).post
        assertEquals("New speakers today.", post.body)
        assertEquals("Talking Heads", post.song?.artist)
        assertEquals(1, post.myVote)
        assertEquals(4, post.replyCount)

        val review = (page.items[1] as FeedItem.OfReview).review
        assertEquals(9, review.rating)
        assertEquals("Remain in Light", review.albumTitle)
        assertEquals(1980, review.albumYear)
        assertEquals(9, review.review.rating)
    }

    @Test fun repliesBecomeATreeInReadingOrder() {
        val replies = WireJson.decodeFromString(RepliesFixture.serializer(), fixture("post-replies")).items
        val tree = ReplyTree("p1", replies)
        assertEquals(listOf("r1", "r2", "r3", "r4", "r5"), tree.lines.map { it.reply.replyId })
        assertEquals(listOf(0, 1, 2, 0, 0), tree.lines.map { it.depth })
        assertTrue(tree.lines[1].reply.deleted)
    }

    @Test fun notificationsKeepUnknownKindsApart() {
        val page = WireJson.decodeFromString(NoticePage.serializer(), fixture("notifications"))
        assertEquals(2, page.unread)
        assertNull(page.next)
        assertEquals(5, page.items.count { it.known })
        assertFalse(page.items.last().known)
        assertEquals(3, page.items[0].count)
    }

    // ── writing ──

    @Test fun aPostGoesToTheReadersOwnPage() = runTest {
        community("""{"ownerId":"u1","postId":"p9","body":"Hi"}""").post("Hi", Song("A", "T", "L"))
        val request = asked.single()
        assertEquals("POST", request.method)
        assertEquals("/profile/posts", request.url.encodedPath)
        val body = sent(request)
        assertEquals("Hi", body.text("body"))
        assertEquals("T", (body["song"] as JsonObject).text("title"))
    }

    @Test fun aReplyNamesItsPostAndParent() = runTest {
        community("""{"postId":"p1","replyId":"r9","parentId":"r1"}""").reply("u 1", "p1", "r1", "Yes")
        val request = asked.single()
        assertEquals("/profiles/u%201/posts/p1/replies", request.url.encodedPath)
        assertEquals("r1", sent(request).text("parentId"))
    }

    @Test fun aBannerIsSentAsBytesWithItsType() = runTest {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val profile = community("""{"userId":"u1","hasBanner":true,"bannerUpdatedAt":5}""").setBanner(jpeg, "image/jpeg")
        assertTrue(profile.hasBanner)
        val request = asked.single()
        assertEquals("/profile/banner", request.url.encodedPath)
        assertEquals("image/jpeg", request.body!!.contentType().toString())
        assertArrayEquals(jpeg, bytes(request))
    }

    @Test fun theBannerAddressCarriesItsStamp() {
        val profile = WireJson.decodeFromString(PersonProfile.serializer(), fixture("profile-page"))
        assertEquals("https://api.rpmrpmrpm.com/profiles/u-ana/banner?v=1790000000456", bannerAddress(profile))
    }

    // ── the page's tabs ──

    @Test fun aProfileWithoutTheFavouritesFieldsKeepsThemOff() {
        val profile = WireJson.decodeFromString(PersonProfile.serializer(), fixture("profile-page"))
        assertFalse(profile.sharesFavorites)
        assertEquals(0L, profile.favoritesSince)
        val on = WireJson.decodeFromString(PersonProfile.serializer(), """{"userId":"u1","sharesFavorites":true,"favoritesSince":7}""")
        assertTrue(on.sharesFavorites)
        assertEquals(7L, on.favoritesSince)
    }

    @Test fun recommendationsReadAsPostsAndUnknownKindsAreLeftOut() = runTest {
        val page = community(fixture("profile-recommendations")).feed("u-ana", show = FeedShow.Recommendations)
        assertEquals("limit=20&show=recommendations", asked.single().url.query)
        // The playlist, the unknown kind and the station without a stream are dropped whole.
        assertEquals(3, page.items.size)
        assertEquals(1_790_000_120_000L, page.next)
        val posts = page.items.map { (it as FeedItem.OfPost).post }
        assertEquals(listOf(Recommend.SONG, Recommend.ALBUM, Recommend.STATION), posts.map { it.recommend?.kind })
        assertEquals("Crosseyed and Painless", posts[0].recommend?.song?.title)
        assertEquals("Play it loud.", posts[0].body)
        assertEquals(1980, posts[1].recommend?.album?.year)
        assertEquals("", posts[1].body)
        val station = posts[2].recommend?.station!!
        assertEquals("https://stream.example/rp", station.toStation().streamUrl)
        assertEquals("United States", station.country)
        // A recommendation keeps the post's key, so a vote or a delete finds it in every list.
        assertEquals("post:1790000500000-aa000001", page.items[0].key)
    }

    @Test fun theWholeFeedAsksForNoKind() = runTest {
        community(fixture("profile-feed")).feed("u-ana", show = FeedShow.All)
        assertEquals("limit=20", asked.single().url.query)
        community(fixture("profile-feed")).feed("u-ana", before = 9, show = FeedShow.Reviews)
        assertEquals("limit=20&before=9&show=reviews", asked.last().url.query)
    }

    @Test fun aPlainPostWithAnUnknownRecommendationStaysAPlainPost() = runTest {
        val json = """{"items":[{"kind":"post","createdAt":1,"post":{"postId":"p1","body":"Hi","recommend":{"kind":"video"}}}]}"""
        val post = (community(json).feed("u").items.single() as FeedItem.OfPost).post
        assertEquals("Hi", post.body)
        assertNull(post.recommend)
    }

    @Test fun aRecommendationIsAPostWithTheItemAndNoSong() = runTest {
        val song = Song("Can", "Halleluwah", "Tago Mago")
        community("""{"ownerId":"u1","postId":"p9","body":"","recommend":{"kind":"song","song":{"title":"Halleluwah"}}}""")
            .post("", song, check = true, recommend = Recommend.of(song))
        val body = sent(asked.single())
        assertEquals("", body.text("body"))
        assertNull(body["song"])
        val recommend = body["recommend"] as JsonObject
        assertEquals("song", recommend.text("kind"))
        assertEquals("Halleluwah", (recommend["song"] as JsonObject).text("title"))
        assertEquals("true", body.text("check"))
    }

    @Test fun aStationRecommendationCarriesTheWholeStation() = runTest {
        val station = com.rpm.player.core.radio.RadioStation("s-9", "FIP", "https://stream.example/fip", country = "France", tags = listOf("jazz"))
        community("""{"postId":"p9"}""").post("Lovely", null, recommend = Recommend.of(station))
        val sentStation = (sent(asked.single())["recommend"] as JsonObject)["station"] as JsonObject
        assertEquals("https://stream.example/fip", sentStation.text("streamUrl"))
        assertEquals("France", sentStation.text("country"))
    }

    @Test fun repliesByAPersonCarryTheirPostAndParent() = runTest {
        val page = community(fixture("profile-replies-by")).repliesBy("u-ana", before = 5)
        val request = asked.single()
        assertEquals("/profiles/u-ana/replies", request.url.encodedPath)
        assertEquals("limit=20&before=5", request.url.query)
        // The entry with no reply id is left out.
        assertEquals(2, page.items.size)
        assertEquals(1_790_000_550_000L, page.next)
        val first = page.items[0]
        assertEquals("u-ben", first.ownerId)
        assertEquals("New speakers today.", first.post.body)
        assertEquals("cas", first.parent?.authorName)
        assertEquals(1, first.reply.myVote)
        val second = page.items[1]
        assertNull(second.parent)
        assertEquals("Tago Mago", second.post.recommend?.album?.title)
    }

    @Test fun favouritesReadInSectionsAndLeaveOutWhatCannotBeDrawn() = runTest {
        val favorites = community(fixture("profile-favorites")).favorites("u-ana")
        assertEquals("/profiles/u-ana/favorites", asked.single().url.encodedPath)
        assertTrue(favorites.shown)
        assertEquals(listOf("Once in a Lifetime", "Halleluwah"), favorites.songs.items.map { it.title })
        assertEquals(1_790_000_600_000L, favorites.songs.next)
        assertEquals("a-tago", favorites.songs.items[1].albumId)
        assertEquals(1971, favorites.albums.items.single().year)
        assertNull(favorites.albums.next)
        // The station with no stream cannot play, so it is not shown.
        assertEquals(listOf("s-1"), favorites.stations.items.map { it.station?.uuid })
        assertFalse(favorites.isEmpty)
    }

    @Test fun hiddenFavouritesReadAsNotShown() = runTest {
        val favorites = community("""{"shown":false}""").favorites("u-ana")
        assertFalse(favorites.shown)
        assertTrue(favorites.isEmpty)
    }

    @Test fun showAllAsksForOneKindFromWhereThePageEnded() = runTest {
        val page = community("""{"items":[{"artist":"Can","title":"Tago Mago","year":1971,"addedAt":4}],"next":null}""").favoriteAlbums("u 1", before = 99)
        assertEquals("/profiles/u%201/favorites/albums", asked.single().url.encodedPath)
        assertEquals("limit=30&before=99", asked.single().url.query)
        assertEquals("Tago Mago", page.items.single().title)
    }

    @Test fun theFavouritesSwitchAndChangesGoToTheirRoutes() = runTest {
        val client = community("""{"userId":"u1","sharesFavorites":true,"favoritesSince":12}""")
        val own = client.setSharesFavorites(true)
        assertEquals(12L, own.favoritesSince)
        assertEquals("/profile/favorites-sharing", asked.last().url.encodedPath)
        assertEquals("PUT", asked.last().method)
        assertEquals("true", sent(asked.last()).text("sharesFavorites"))

        client.sendFavorites(listOf(FavoriteChange(FavoriteChange.SONG, on = true, changedAt = 5, addedAt = 4, artist = "Can", title = "Halleluwah", album = "Tago Mago")))
        val request = asked.last()
        assertEquals("/profile/favorites", request.url.encodedPath)
        val item = (sent(request)["items"] as kotlinx.serialization.json.JsonArray).single() as JsonObject
        assertEquals("song", item.text("kind"))
        assertEquals("true", item.text("on"))
        assertEquals("Tago Mago", item.text("album"))
        assertNull(item["year"])
    }

    // ── the online dot and the glow ──

    @Test fun aProfileWithoutThePresenceFieldsShowsNoDotAndKeepsTheGlow() {
        val profile = WireJson.decodeFromString(PersonProfile.serializer(), fixture("profile-page"))
        assertFalse(profile.sharesPresence)
        assertNull(profile.online)
        assertTrue(profile.glow)
        assertNull(Presence.dot(profile, isOwn = false))
    }

    @Test fun someoneElsesDotIsWhatTheServerSays() {
        val on = WireJson.decodeFromString(PersonProfile.serializer(), """{"userId":"u1","online":true,"glow":false}""")
        assertEquals(true, on.online)
        assertFalse(on.glow)
        assertEquals(true, Presence.dot(on, isOwn = false))
        val off = WireJson.decodeFromString(PersonProfile.serializer(), """{"userId":"u1","online":false}""")
        assertEquals(false, Presence.dot(off, isOwn = false))
        val hidden = WireJson.decodeFromString(PersonProfile.serializer(), """{"userId":"u1","online":null}""")
        assertNull(Presence.dot(hidden, isOwn = false))
    }

    @Test fun theOwnDotFollowsTheOwnSwitchAndNotTheServer() {
        val on = WireJson.decodeFromString(PersonProfile.serializer(), """{"userId":"u1","sharesPresence":true,"online":false}""")
        assertTrue(on.sharesPresence)
        assertEquals(true, Presence.dot(on, isOwn = true))
        val off = WireJson.decodeFromString(PersonProfile.serializer(), """{"userId":"u1","sharesPresence":false,"online":true}""")
        assertNull(Presence.dot(off, isOwn = true))
    }

    @Test fun thePresenceSwitchHeartbeatAndGlowGoToTheirRoutes() = runTest {
        val client = community("""{"userId":"u1","sharesPresence":true}""")
        client.setSharesPresence(true)
        assertEquals("PUT", asked.last().method)
        assertEquals("/profile/presence-sharing", asked.last().url.encodedPath)
        assertEquals("true", sent(asked.last()).text("sharesPresence"))

        client.setSharesPresence(false)
        assertEquals("false", sent(asked.last()).text("sharesPresence"))

        client.stampPresence()
        assertEquals("PUT", asked.last().method)
        assertEquals("/profile/presence", asked.last().url.encodedPath)
        assertEquals(0L, asked.last().body!!.contentLength())

        client.clearPresence()
        assertEquals("DELETE", asked.last().method)
        assertEquals("/profile/presence", asked.last().url.encodedPath)

        client.setGlow(false)
        assertEquals("PUT", asked.last().method)
        assertEquals("/profile/glow", asked.last().url.encodedPath)
        assertEquals("false", sent(asked.last()).text("glow"))
    }

    @Test fun theHeartbeatStampsAtOnceThenEveryTwoMinutesAndShrugsOffFailures() = runTest {
        var stamps = 0
        val beat = launch {
            Presence.beat {
                stamps++
                if (stamps == 2) error("offline")
            }
        }
        runCurrent()
        assertEquals(1, stamps)
        advanceTimeBy(Presence.EVERY_MS - 1)
        runCurrent()
        assertEquals(1, stamps)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(2, stamps)
        // The failed stamp is not tried again before the next tick.
        advanceTimeBy(Presence.EVERY_MS)
        runCurrent()
        assertEquals(3, stamps)
        beat.cancel()
        advanceTimeBy(Presence.EVERY_MS * 3)
        runCurrent()
        assertEquals(3, stamps)
    }

    // ── one post ──

    /** A notification names a post by its ids, and the post is read from its own route. */
    @Test fun onePostIsReadByItsIds() = runTest {
        val post = community(fixture("profile-post")).post("u-ana", "1790000300000-0a1b2c3d")
        assertEquals("GET", asked.single().method)
        assertEquals("/profiles/u-ana/posts/1790000300000-0a1b2c3d", asked.single().url.encodedPath)
        assertEquals("1790000300000-0a1b2c3d", post?.postId)
        assertEquals(1, post?.myVote)
    }

    /** A post that is gone (deleted, or hidden by a block) is null, not a failure. */
    @Test fun aMissingPostIsNull() = runTest {
        assertNull(community(code = 404).post("u-ana", "p1"))
    }

    /** A failure is thrown, so a caller never reads it as a post that is gone. */
    @Test fun aFailureThrows() = runTest {
        val thrown = runCatching { community(code = 500).post("u-ana", "p1") }.exceptionOrNull()
        assertTrue(thrown is ApiException.Status)
    }
}
