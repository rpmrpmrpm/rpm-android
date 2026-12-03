package com.rpm.player.core.library

import com.rpm.player.core.cloud.Shelf
import com.rpm.player.core.cloud.CloudMoodList
import com.rpm.player.core.cloud.CloudMoodLists
import com.rpm.player.core.cloud.CloudPlaylist
import com.rpm.player.core.cloud.CloudTrack
import com.rpm.player.core.cloud.TrackPlaysRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class HomeShelfTest {

    private fun track(id: String, album: String, added: Long = 0) =
        CloudTrack(rpmId = id, title = id, artist = "Artist $album", album = album, relativePath = "Artist $album/$album/$id.flac", addedAt = added)

    private fun collection(tracks: List<CloudTrack>, plays: List<TrackPlaysRow> = emptyList(), lists: List<TrackList> = emptyList()) =
        Collection.of(Shelf.Own, AlbumWall.group(tracks), tracks.associateBy { it.rpmId }, Lists.plays(plays), lists, CoverIndex.Unknown)

    @Test fun playsFromEveryDeviceAreAddedAndTheLatestPlayWins() {
        val plays = Lists.plays(
            listOf(
                TrackPlaysRow("a", deviceId = "pc", plays = 3, lastPlayedAt = 100),
                TrackPlaysRow("a", deviceId = "phone", plays = 2, lastPlayedAt = 300),
            ),
        )
        assertEquals(Plays(5, 300), plays["a"])
    }

    @Test fun rowsAreOrderedByTheirOwnFact() {
        val tracks = listOf(track("a1", "A", added = 10), track("b1", "B", added = 30), track("c1", "C", added = 20))
        val home = HomeShelf.build(
            collection(
                tracks,
                plays = listOf(
                    TrackPlaysRow("a1", plays = 9, lastPlayedAt = 50),
                    TrackPlaysRow("c1", plays = 1, lastPlayedAt = 90),
                ),
            ),
            Random(1),
        )
        assertEquals(listOf("B", "C", "A"), home.added.map { it.album })
        assertEquals(listOf("A", "C"), home.played.map { it.album })
        assertEquals(listOf("C", "A"), home.listened.map { it.album })
    }

    @Test fun quickSelectionIsWhatWasPlayedLastNewestFirst() {
        val tracks = listOf(track("old", "Old"), track("new", "New"), track("newer", "Newer"))
        val home = HomeShelf.build(
            collection(
                tracks,
                plays = listOf(
                    // Played most of all, but longest ago.
                    TrackPlaysRow("old", plays = 500, lastPlayedAt = 100),
                    TrackPlaysRow("new", plays = 3, lastPlayedAt = 900),
                    TrackPlaysRow("newer", plays = 7, lastPlayedAt = 500),
                ),
            ),
            Random(1),
        )
        val songs = home.quick.filterIsInstance<QuickPick.Song>().map { it.track.rpmId }
        val albums = home.quick.filterIsInstance<QuickPick.OfAlbum>().map { it.album.album }
        // The radios go on the two played last; their records are not shown again, so the song is the one played
        // longest ago, and its record is taken by it too.
        assertEquals(listOf("new", "newer"), home.quick.filterIsInstance<QuickPick.Radio>().map { it.track.rpmId })
        assertEquals(listOf("old"), songs)
        assertEquals(emptyList<String>(), albums)
        // The Most played row stays most played.
        assertEquals(listOf("Old", "Newer", "New"), home.played.map { it.album })
    }

    @Test fun quickSelectionShowsEachRecordOnce() {
        val tracks = listOf(track("a1", "A"), track("a2", "A"), track("b1", "B"), track("c1", "C"), track("d1", "D"))
        val plays = listOf(
            TrackPlaysRow("a1", plays = 1, lastPlayedAt = 900),
            TrackPlaysRow("a2", plays = 1, lastPlayedAt = 800),
            TrackPlaysRow("b1", plays = 1, lastPlayedAt = 700),
            TrackPlaysRow("c1", plays = 1, lastPlayedAt = 600),
            TrackPlaysRow("d1", plays = 1, lastPlayedAt = 500),
        )
        val home = HomeShelf.build(collection(tracks, plays), Random(1))
        // Radios on a1 and b1: their records A and B are not shown again, as a song or as a record.
        assertEquals(listOf("a1", "b1"), home.quick.filterIsInstance<QuickPick.Radio>().map { it.track.rpmId })
        assertEquals(listOf("c1"), home.quick.filterIsInstance<QuickPick.Song>().map { it.track.rpmId })
        assertEquals(listOf("D"), home.quick.filterIsInstance<QuickPick.OfAlbum>().map { it.album.album })
    }

    @Test fun quickSelectionKnowsOneRecordFiledInTwoFolders() {
        // The same album in two folders, its name once in quotes: one record as far as the selection goes.
        val riot = CloudTrack(rpmId = "riot", title = "Riot", artist = "Childish Gambino", album = "\"Awaken, My Love!\"", relativePath = "Childish Gambino/Awaken (copy)/05 Riot.m4a")
        val redbone = CloudTrack(rpmId = "redbone", title = "Redbone", artist = "Childish Gambino", album = "Awaken, My Love!", relativePath = "Childish Gambino/Awaken, My Love!/06 Redbone.m4a")
        val others = listOf(track("x1", "X"), track("y1", "Y"))
        val plays = listOf(
            TrackPlaysRow("x1", plays = 1, lastPlayedAt = 900),
            TrackPlaysRow("y1", plays = 1, lastPlayedAt = 800),
            TrackPlaysRow("redbone", plays = 1, lastPlayedAt = 700),
            TrackPlaysRow("riot", plays = 1, lastPlayedAt = 600),
        )
        val home = HomeShelf.build(collection(others + riot + redbone, plays), Random(1))
        val shown = home.quick.filterIsInstance<QuickPick.Song>().map { it.track.rpmId } +
            home.quick.filterIsInstance<QuickPick.OfAlbum>().map { it.album.album }
        // Redbone's record comes first; Riot, from the same album in the other folder, does not follow it.
        assertTrue("redbone" in shown)
        assertTrue("riot" !in shown)
    }

    @Test fun theBannerNeverShowsARecordTwice() {
        val tracks = (1..12).map { track("t$it", "Album $it", added = it.toLong()) }
        val plays = (1..12).map { TrackPlaysRow("t$it", plays = it, lastPlayedAt = it.toLong()) }
        val home = HomeShelf.build(collection(tracks, plays), Random(7))
        val keys = home.banner.filterIsInstance<BannerCard.OfAlbum>().map { it.album.key }
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(home.banner.size <= HomeShelf.BANNER_CARDS)
        assertEquals(Kicker.CONTINUE, (home.banner.first() as BannerCard.OfAlbum).kicker)
    }

    @Test fun madeForYouHoldsThePlainListsTheComputerSentInTheHomeOrder() {
        val tracks = (1..12).map { track("t$it", "A") }
        val byId = tracks.associateBy { it.rpmId }
        val ids = tracks.map { it.rpmId }
        val lists = Lists.generated(
            CloudMoodLists(
                lists = listOf(
                    CloudMoodList(kind = "Calm", trackIds = ids),
                    CloudMoodList(kind = "RightNow", trackIds = ids),
                    CloudMoodList(kind = "Energetic", trackIds = ids.take(5)),
                    CloudMoodList(kind = "FavoriteTracks", trackIds = ids.take(1)),
                    CloudMoodList(kind = "Calm", genre = "Jazz", trackIds = ids),
                ),
            ),
            byId,
            Shelf.Own,
        )
        val home = HomeShelf.build(collection(tracks, lists = lists), Random(1))
        // The computer floors each list before it sends it, so a one-song Favourite tracks is shown.
        assertEquals(listOf("RightNow", "FavoriteTracks", "Calm", "Energetic"), home.madeForYou.map { it.kind })
    }

    /** The mood lists of [kinds] (kind to genre), twelve songs each, and Your mix. */
    private fun moodLists(tracks: List<CloudTrack>, vararg kinds: Pair<String, String?>, shelf: Shelf = Shelf.Own): List<TrackList> {
        val ids = tracks.map { it.rpmId }
        val sent = kinds.map { (kind, genre) -> CloudMoodList(kind = kind, genre = genre, trackIds = ids) } + CloudMoodList(kind = "RightNow", trackIds = ids)
        return Lists.generated(CloudMoodLists(lists = sent), tracks.associateBy { it.rpmId }, shelf)
    }

    private fun Home.bannerLists() = banner.filterIsInstance<BannerCard.OfList>().map { it.list.id }

    @Test fun theBannersListIsTheMoodTheHourAsksForCutToWhatIsPlayedThen() {
        val tracks = (1..12).map { track("t$it", "A") }
        val lists = moodLists(tracks, "Calm" to null, "Calm" to "Jazz", "Sleep" to null, "Focus" to null)
        val c = collection(tracks, lists = lists)
        // Late at night: Sleep. Has no cut, so the whole collection's Sleep list, whatever is played then.
        assertEquals(listOf("mood/Sleep||0"), HomeShelf.build(c, Random(1), HomeMoment(hour = 23, dayOfYear = 3, genres = listOf("Jazz"))).bannerLists())
        // Early morning: Calm, cut to the jazz played in the morning.
        assertEquals(listOf("mood/Calm|Jazz|0"), HomeShelf.build(c, Random(1), HomeMoment(hour = 8, dayOfYear = 3, genres = listOf("Jazz"))).bannerLists())
        // The same hour with nothing played then: the whole collection's Calm list.
        assertEquals(listOf("mood/Calm||0"), HomeShelf.build(c, Random(1), HomeMoment(hour = 8, dayOfYear = 3, genres = emptyList())).bannerLists())
        // The working day: Focus.
        assertEquals(listOf("mood/Focus||0"), HomeShelf.build(c, Random(1), HomeMoment(hour = 14, dayOfYear = 3, genres = emptyList())).bannerLists())
        // The one day in seven: the next of Calm's group.
        assertEquals(listOf("mood/Calm||0"), HomeShelf.build(c, Random(1), HomeMoment(hour = 8, dayOfYear = 7, genres = listOf("Jazz"))).bannerLists())
    }

    @Test fun madeForYouOpensTheCutsPlayedAtThisHourAndNotTheBannersList() {
        val tracks = (1..12).map { track("t$it", "A") }
        val lists = moodLists(tracks, "Calm" to null, "Calm" to "Jazz", "Calm" to "Rock", "Focus" to null, "Focus" to "Jazz", "Sleep" to null, "Melancholy" to null, "Melancholy" to "Rock")
        val c = collection(tracks, lists = lists)
        val home = HomeShelf.build(c, Random(1), HomeMoment(hour = 8, dayOfYear = 3, genres = listOf("Jazz", "Rock")))
        // The banner holds up the quiet jazz, so the row's Calm opens the next cut; Focus opens its jazz; Sleep has no cut;
        // Melancholy has no jazz cut, so it opens the rock.
        assertEquals(listOf("mood/Calm|Jazz|0"), home.bannerLists())
        assertEquals(
            listOf("mood/RightNow||0", "mood/Calm|Rock|0", "mood/Focus|Jazz|0", "mood/Sleep||0", "mood/Melancholy|Rock|0"),
            home.madeForYou.map { it.id },
        )
        // With no clock the row keeps the plain moods.
        assertEquals(listOf("RightNow", "Calm", "Focus", "Sleep", "Melancholy"), HomeShelf.build(c, Random(1)).madeForYou.map { it.kind })
        assertTrue(HomeShelf.build(c, Random(1)).madeForYou.all { it.plainMood })
    }

    @Test fun withNoMoodListTheBannerShowsTheFirstOfMadeForYou() {
        val tracks = (1..12).map { track("t$it", "A") }
        val home = HomeShelf.build(collection(tracks, lists = moodLists(tracks)), Random(1), HomeMoment(hour = 23, dayOfYear = 3, genres = emptyList()))
        assertEquals(listOf("mood/RightNow||0"), home.bannerLists())
    }

    @Test fun aSharedCollectionsBannerDoesNotReadTheClock() {
        val tracks = (1..12).map { track("t$it", "A") }
        val lists = moodLists(tracks, "Sleep" to null, shelf = Shelf.Borrowed("owner"))
        val home = HomeShelf.build(shared(tracks, lists), Random(1), HomeMoment(hour = 23, dayOfYear = 3, genres = emptyList()))
        assertEquals(home.madeForYou.first().id, home.bannerLists().first())
    }

    @Test fun aListenOnThisDeviceIsLaidOverThePlaysRead() {
        val plays = mapOf("a" to Plays(3, 100), "b" to Plays(1, 50))
        val laid = Lists.withListens(plays, listOf("a" to 400L, "b" to 150L, "c" to 120L), readAt = 200)
        // After the read: one more play, and the latest.
        assertEquals(Plays(4, 400), laid["a"])
        // Before the read: already in its count, but its time is kept.
        assertEquals(Plays(1, 150), laid["b"])
        // A track the read had no plays of has been played once.
        assertEquals(Plays(1, 120), laid["c"])
    }

    @Test fun whatWasPlayedTodayIsWhatContinues() {
        val tracks = listOf(track("a1", "A"), track("b1", "B"))
        val c = collection(tracks, plays = listOf(TrackPlaysRow("a1", plays = 5, lastPlayedAt = 100)))
        val heard = Lists.withListens(c.plays, listOf("b1" to 500L), readAt = 200)
        val home = HomeShelf.build(c, Random(1), heard = heard)
        val first = home.banner.first() as BannerCard.OfAlbum
        assertEquals(Kicker.CONTINUE, first.kicker)
        assertEquals("B", first.album.album)
        assertEquals(listOf("B", "A"), home.listened.map { it.album })
    }

    @Test fun aGeneratedListShowsItsFirstWindow() {
        assertEquals(listOf("a", "b"), Lists.window(listOf("a", "b", "c", "d"), shows = 2))
        assertEquals(listOf("a", "b", "c"), Lists.window(listOf("a", "b", "c"), shows = 0))
    }

    @Test fun ownPlaylistsKeepTheirOrderAndDropWhatTheCatalogueLacks() {
        val tracks = listOf(track("x", "A"), track("y", "A"))
        val own = Lists.own(listOf(CloudPlaylist("p", "Mine", listOf("y", "missing", "x"))), tracks.associateBy { it.rpmId })
        assertEquals(listOf("y", "x"), own.single().tracks.map { it.rpmId })
    }

    @Test fun aDecadeAndAGenreCutAreNamedByWhatTheyAre() {
        assertEquals(ListName.Decade(1990), Lists.name("Decade", null, 1990, null))
        // A genre's list of a decade is named for both, in the phone's language, whatever title the computer sent.
        assertEquals(ListName.Decade(1990, "Rock"), Lists.name("Decade", "Rock", 1990, "Décennie de Rock"))
        // Any other list narrowed to a decade is named by the decade's number.
        assertEquals(ListName.Decade(1970, numbered = true), Lists.name("Calm", null, 1970, null))
        assertEquals("DecadeArticle_1990_HipHopRap", DecadeArticle.key(1990, "Hip-Hop / Rap"))
        assertEquals("DecadeArticle_1960", DecadeArticle.key(1960, null))
        assertEquals("RB", DecadeArticle.slug("R&B"))
        assertEquals(ListName.Text("Jazz"), Lists.name("Calm", "Jazz", 0, null))
        assertEquals(ListName.Mood("Calm", "Calm"), Lists.name("Calm", null, 0, null))
    }

    private fun shared(tracks: List<CloudTrack>, lists: List<TrackList> = emptyList()) =
        Collection.of(Shelf.Borrowed("owner"), AlbumWall.group(tracks), tracks.associateBy { it.rpmId }, emptyMap(), lists, CoverIndex.Unknown)

    @Test fun aSharedCollectionFillsQuickSelectionWithNothingPlayed() {
        val tracks = (1..40).flatMap { a -> (1..3).map { t -> track("a${a}t$t", "Album $a", added = a.toLong()) } }
        val home = HomeShelf.build(shared(tracks), Random(3))
        assertEquals(HomeShelf.QUICK_PICKS, home.quick.size)
        assertTrue(home.quick.any { it is QuickPick.Song })
        assertTrue(home.quick.any { it is QuickPick.OfAlbum })
        // Recommended for you is seeded from what was added last, as the desktop does on a borrowed shelf.
        assertTrue(home.suggested.isNotEmpty())
    }

    @Test fun aSharedCollectionsMoodListsOpenOnDifferentMoodsAndChangeEachLaunch() {
        val tracks = (1..12).map { track("t$it", "A") }
        val ids = tracks.map { it.rpmId }
        val moods = listOf("Calm", "Energetic", "Danceable", "Focus", "Sleep")
        val cut = CloudMoodLists(lists = moods.flatMap { kind -> listOf(null, "Jazz", "Rock", "Pop").map { genre -> CloudMoodList(kind = kind, genre = genre, trackIds = ids) } })
        val lists = Lists.generated(cut, tracks.associateBy { it.rpmId }, Shelf.Borrowed("owner"))
        val rows = (1..8).map { seed -> HomeShelf.build(shared(tracks, lists), Random(seed)).madeForYou }
        rows.forEach { row ->
            assertEquals(HomeShelf.ROW_LENGTH, row.size)
            assertEquals(moods.toSet(), row.take(moods.size).map { it.kind }.toSet())
        }
        assertTrue(rows.map { row -> row.map { it.id } }.toSet().size > 1)
    }
}
