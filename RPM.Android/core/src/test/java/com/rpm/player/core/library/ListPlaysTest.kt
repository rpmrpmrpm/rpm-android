package com.rpm.player.core.library

import com.rpm.player.core.cloud.ListPlaysRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The list plays: the key every app counts a list under, this device's totals, and the other devices' rows. */
class ListPlaysTest {
    private fun file(): File = File(Files.createTempDirectory("rpm-list-plays").toFile(), "list-plays.json")

    private fun plays(file: File = file()) = ListPlays(file, CoroutineScope(Dispatchers.Unconfined))

    private fun list(
        id: String,
        generated: Boolean = true,
        kind: String? = "Calm",
        genre: String? = null,
        decade: Int = 0,
        storeId: String = id,
    ) = TrackList(
        id = id,
        storeId = storeId,
        name = ListName.Text(id),
        tracks = emptyList(),
        missing = 0,
        folder = emptyList(),
        generated = generated,
        kind = if (generated) kind else null,
        plainMood = generated && genre == null && decade == 0,
        genre = genre,
        decade = decade,
        blurb = null,
    )

    @Test fun aListIsCountedUnderTheKeyEveryAppUses() {
        assertEquals("generated:Calm||0", ListPlays.keyOf(list("mood/a")))
        assertEquals("generated:Calm|Rock|0", ListPlays.keyOf(list("mood/b", genre = "Rock")))
        assertEquals("generated:Decade||1980", ListPlays.keyOf(list("mood/c", kind = "Decade", decade = 1980)))
        assertEquals("generated:Calm||1970", ListPlays.keyOf(list("mood/d", decade = 1970)))
        assertEquals("playlist:p-17", ListPlays.keyOf(list("own/p-17", generated = false, storeId = "p-17")))
    }

    @Test fun aListWithNoKeyOrOneTooLongIsNotCounted() {
        assertNull(ListPlays.keyOf(list("mood/x", kind = null)))
        assertNull(ListPlays.keyOf(list("own/x", generated = false, storeId = " ")))
        assertNull(ListPlays.keyOf(list("own/x", generated = false, storeId = "p".repeat(ListPlays.MOST_KEY))))
        assertEquals(ListPlays.MOST_KEY, ListPlays.keyOf(list("own/x", generated = false, storeId = "p".repeat(ListPlays.MOST_KEY - 9)))!!.length)
    }

    @Test fun theTotalIsThisDevicesOwnPlusEveryOtherDevicesRow() {
        val plays = plays()
        plays.noteNow("u", "generated:Calm||0", 100)
        plays.noteNow("u", "generated:Calm||0", 300)
        plays.forSync {
            forDevice("u", "phone")
            apply(
                listOf(
                    ListPlaysRow("generated:Calm||0", "pc", 4, 500, 10),
                    ListPlaysRow("generated:Calm||0", "tv", 1, 50, 11),
                    // This device's own row as the store last had it: the local total stands in for it.
                    ListPlaysRow("generated:Calm||0", "phone", 1, 100, 12),
                    ListPlaysRow("playlist:p1", "pc", 2, 700, 13),
                ),
            )
        }
        val merged = plays.merged("u")
        assertEquals(ListPlay(7, 500), merged["generated:Calm||0"])
        assertEquals(ListPlay(2, 700), merged["playlist:p1"])
        assertEquals(700, plays.newestAt())
    }

    @Test fun anotherAccountStartsOver() {
        val plays = plays()
        plays.noteNow("u", "generated:Calm||0", 100)
        plays.forSync { apply(listOf(ListPlaysRow("playlist:p1", "pc", 2, 700, 13))) }
        assertTrue(plays.merged("other").isEmpty())

        plays.noteNow("other", "generated:Focus||0", 200)
        assertEquals(mapOf("generated:Focus||0" to ListPlay(1, 200)), plays.merged("other"))
        assertTrue(plays.merged("u").isEmpty())
    }

    @Test fun onlyWhatChangedSinceTheLastSendIsSent() {
        val plays = plays()
        plays.noteNow("u", "generated:Calm||0", 100)
        plays.noteNow("u", "playlist:p1", 200)
        val first = plays.forSync {
            forDevice("u", "phone")
            unsent("u", 200)
        }
        // The most recently played first.
        assertEquals(listOf("playlist:p1", "generated:Calm||0"), first.map { it.first })
        plays.forSync { noteSent(first) }
        assertTrue(plays.forSync { unsent("u", 200) }.isEmpty())
        assertTrue(plays.forSync { unsent("other", 200) }.isEmpty())

        plays.noteNow("u", "generated:Calm||0", 300)
        assertEquals(listOf("generated:Calm||0" to ListPlay(2, 300)), plays.forSync { unsent("u", 200) })
    }

    @Test fun theTotalsAreKeptOnDisk() {
        val file = file()
        val plays = plays(file)
        plays.noteNow("u", "generated:Calm||0", 100)
        plays.forSync {
            forDevice("u", "phone")
            apply(listOf(ListPlaysRow("playlist:p1", "pc", 2, 700, 13)))
            noteCursor(13)
        }

        val again = plays(file)
        assertEquals(mapOf("generated:Calm||0" to ListPlay(1, 100), "playlist:p1" to ListPlay(2, 700)), again.merged("u"))
        assertEquals(13, again.forSync { cursor })
    }

    @Test fun anOwnRowAheadOfTheLocalTotalIsTakenAndNotWrittenOver() {
        val plays = plays()
        plays.noteNow("u", "generated:Calm||0", 100)
        plays.forSync {
            forDevice("u", "phone")
            apply(listOf(ListPlaysRow("generated:Calm||0", "phone", 5, 900, 20)))
        }
        assertEquals(ListPlay(5, 900), plays.merged("u")["generated:Calm||0"])
        assertTrue(plays.forSync { unsent("u", 200) }.isEmpty())
    }

    @Test fun aNewDeviceIdKeepsWhatWasSentUnderTheOldOneAndCountsNothingTwice() {
        val plays = plays()
        plays.noteNow("u", "generated:Calm||0", 100)
        plays.noteNow("u", "generated:Calm||0", 200)
        plays.forSync {
            forDevice("u", "old")
            noteSent(unsent("u", 200))
        }
        plays.noteNow("u", "generated:Calm||0", 300)

        plays.forSync { forDevice("u", "new") }

        assertEquals(ListPlay(3, 300), plays.merged("u")["generated:Calm||0"])
        // Only the play never sent goes under the new id.
        assertEquals(listOf("generated:Calm||0" to ListPlay(1, 300)), plays.forSync { unsent("u", 200) })
        assertEquals(0, plays.forSync { cursor })
    }

    @Test fun aKeyTheStoreRefusesIsNotNoted() {
        val plays = plays()
        plays.noteNow("u", "mood/Calm", 100)
        plays.noteNow("u", "", 100)
        assertTrue(plays.merged("u").isEmpty())
    }
}
