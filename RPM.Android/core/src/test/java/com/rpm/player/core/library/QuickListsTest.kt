package com.rpm.player.core.library

import com.rpm.player.core.cloud.CloudTrack
import com.rpm.player.core.cloud.Shelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Quick selection's lists on the person's own shelf: the lists started last on any device, then the first generated. */
class QuickListsTest {

    private fun mood(kind: String, genre: String? = null, decade: Int = 0) = TrackList(
        id = "mood/$kind|${genre.orEmpty()}|$decade",
        storeId = "$kind|${genre.orEmpty()}|$decade",
        name = ListName.Mood(kind, kind),
        tracks = emptyList(),
        missing = 0,
        folder = emptyList(),
        generated = true,
        kind = kind,
        plainMood = genre == null && decade == 0,
        genre = genre,
        decade = decade,
        blurb = null,
    )

    private fun own(id: String) = TrackList(
        id = "own/$id",
        storeId = id,
        name = ListName.Text(id),
        tracks = emptyList(),
        missing = 0,
        folder = emptyList(),
        generated = false,
        kind = null,
        plainMood = false,
        genre = null,
        decade = 0,
        blurb = null,
    )

    private val moods = listOf("RightNow", "OnRepeat", "Calm", "Energetic", "Danceable", "Focus", "Sleep", "Happy", "Angry", "Zen").map { mood(it) }
    private val made = listOf(own("p1"), own("p2"))
    private val all = made.take(1) + moods + made.drop(1)

    private fun ids(lists: List<TrackList>) = lists.map { it.id }

    @Test fun withNothingPlayedTheFirstGeneratedListsAreDealtInOrder() {
        assertEquals(ids(moods.take(HomeShelf.QUICK_LISTS)), ids(HomeShelf.quickLists(all, emptyMap())))
    }

    @Test fun theListsPlayedLastLeadNewestFirstAndMadeListsQualify() {
        val plays = mapOf(
            "generated:Zen||0" to ListPlay(1, 100),
            "playlist:p2" to ListPlay(9, 300),
            "generated:Calm||0" to ListPlay(2, 200),
        )
        val quick = HomeShelf.quickLists(all, plays)
        assertEquals(listOf("own/p2", "mood/Calm||0", "mood/Zen||0"), ids(quick).take(3))
        // Then the first generated lists, Calm not again.
        assertEquals(listOf("mood/RightNow||0", "mood/OnRepeat||0", "mood/Energetic||0", "mood/Danceable||0", "mood/Focus||0"), ids(quick).drop(3))
        assertEquals(HomeShelf.QUICK_LISTS, quick.size)
        assertEquals(quick.size, quick.distinctBy { it.id }.size)
    }

    @Test fun moreThanEightPlayedKeepsTheEightNewest() {
        val plays = moods.mapIndexed { i, list -> ListPlays.keyOf(list)!! to ListPlay(1, i.toLong() + 1) }.toMap()
        assertEquals(ids(moods.reversed().take(HomeShelf.QUICK_LISTS)), ids(HomeShelf.quickLists(all, plays)))
    }

    @Test fun aGenreCutAndADecadeAreTheirOwnLists() {
        val cut = mood("Calm", genre = "Rock")
        val decade = mood("Decade", decade = 1980)
        val plays = mapOf("generated:Calm|Rock|0" to ListPlay(1, 500), "generated:Decade||1980" to ListPlay(1, 400))
        val quick = HomeShelf.quickLists(moods + cut + decade, plays)
        assertEquals(listOf(cut.id, decade.id), ids(quick).take(2))
        assertTrue("mood/Calm||0" in ids(quick))
    }

    @Test fun playsOfListsNotInTheCollectionAreLeftOut() {
        val plays = mapOf("playlist:gone" to ListPlay(3, 900), "generated:Sleep||0" to ListPlay(1, 100))
        assertEquals("mood/Sleep||0", HomeShelf.quickLists(all, plays).first().id)
    }

    @Test fun homeDealsTheListPlayedLastIntoQuickSelection() {
        val tracks = (1..30).map { CloudTrack(rpmId = "t$it", title = "t$it", artist = "A$it", album = "R$it", relativePath = "A$it/R$it/t$it.flac") }
        val lists = all
        val c = Collection.of(Shelf.Own, AlbumWall.group(tracks), tracks.associateBy { it.rpmId }, emptyMap(), lists, CoverIndex.Unknown)

        val before = HomeShelf.build(c, Random(1)).quick.filterIsInstance<QuickPick.OfList>().map { it.list.id }
        assertEquals("mood/RightNow||0", before.first())

        val after = HomeShelf.build(c, Random(1), listPlays = mapOf("playlist:p2" to ListPlay(1, 100)))
            .quick.filterIsInstance<QuickPick.OfList>().map { it.list.id }
        assertEquals("own/p2", after.first())
    }
}
