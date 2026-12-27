package com.rpm.player.core.upload

import com.rpm.player.core.cloud.ByteRange
import com.rpm.player.core.cloud.CloudTrack
import com.rpm.player.core.cloud.CloudTrackTags
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The filing, sidecar, record, id and tag rules of an upload: the cases of the iPhone app and of the web. */
class UploadRulesTest {
    private fun text(value: String) = TagValue.Text(value)
    private fun whole(value: Int) = TagValue.Whole(value)

    private val android = TrackTags(
        TagField.Artist to text("Radiohead"), TagField.Album to text("OK Computer"),
        TagField.Title to text("Paranoid Android"), TagField.TrackNumber to whole(2),
    )

    // ── filing ──

    @Test fun filesByArtistAndAlbum() {
        assertEquals("Radiohead/OK Computer/02 - Paranoid Android.flac", Filing.relativePath(android, "x.flac", ".flac"))
        val various = android.with(TagField.Artist to text("Snap!"), TagField.AlbumArtist to text("Various"))
        assertEquals("Various/OK Computer/02 - Paranoid Android.mp3", Filing.relativePath(various, "x.mp3", ".mp3"))
    }

    @Test fun whatIsMissingLeavesThePath() {
        assertEquals("Radiohead/02 - Paranoid Android.mp3", Filing.relativePath(android.with(TagField.Album to text("")), "x.mp3", ".mp3"))
        assertEquals("Radiohead/OK Computer/Paranoid Android.mp3", Filing.relativePath(android.with(TagField.TrackNumber to whole(0)), "x.mp3", ".mp3"))
        assertEquals("Unknown Artist/My Song.flac", Filing.relativePath(TrackTags(), "My Song.flac", ".flac"))
    }

    @Test fun aTrackWithNoTitleTagIsListedUnderItsFileName() {
        assertEquals("Paranoid Android", Filing.listedTitle(android, "02 x.flac"))
        assertEquals("09 - Winner", Filing.listedTitle(TrackTags(), "09 - Winner.mp3"))
        assertEquals("Mr.T", Filing.listedTitle(android.with(TagField.Title to text("  ")), "Mr.T.mp3"))
        assertNull(Filing.listedTitle(TrackTags(), ".mp3"))
    }

    @Test fun aSegmentIsCleaned() {
        assertEquals("AC DC Back InBlack", Filing.sanitizeSegment("AC/DC: Back?  In*Black."))
        assertEquals("CON_", Filing.sanitizeSegment("CON"))
        assertEquals("Unknown", Filing.sanitizeSegment("   "))
        assertEquals(120, Filing.sanitizeSegment("x".repeat(200)).length)
        assertEquals("x".repeat(119), Filing.sanitizeSegment("x".repeat(119) + "\uD83D\uDE00" + "tail"))
    }

    // ── the record a copy is on ──

    @Test fun theDiscDecorationIsTakenOffAnAlbumName() {
        assertEquals("Corpus", Release.normalizedAlbumName("Corpus (Disc 2)"))
        assertEquals("Album", Release.normalizedAlbumName("Album - CD1"))
        assertEquals("Disc 2", Release.normalizedAlbumName("Disc 2"))
        assertNull(Release.of("RPM", "RPM", "  "))
        assertEquals("tags:rpm|corpus", Release.of(" ", "RPM", "Corpus (Disc 1)"))
    }

    @Test fun anUnknownNumberAgreesWithAnyOther() {
        val a = StoredCopy("a", "tags:rpm|corpus", 0, 1)
        val b = StoredCopy("b", "tags:rpm|corpus", 7, 1)
        assertTrue(Release.same(a, b))
        assertFalse(Release.same(a, b.copy(disc = 2)))
        assertFalse(Release.same(StoredCopy("d", null, 7, 1), b))
    }

    @Test fun theTracksOwnEarlierUploadIsPreferred() {
        val earlier = StoredCopy("first", "tags:rpm|corpus", 3, 1)
        val own = StoredCopy("0F8FAD5B-own", "tags:other|compilation", 9, 1)
        val track = StoredCopy("", "tags:rpm|corpus", 3, 1)
        assertEquals("0F8FAD5B-own", Release.sameReleaseCopy(listOf(earlier, own), track, "0f8fad5b-own"))
        assertEquals("first", Release.sameReleaseCopy(listOf(earlier, own), track, null))
        assertNull(Release.sameReleaseCopy(listOf(own), track, null))
    }

    // ── ids and the explicit mark ──

    @Test fun aGuidInTheFileIsKeptInLowerCase() {
        assertEquals("0f8fad5b-d9cb-469f-a165-70867728950e", TrackIds.idFor("0F8FAD5B-D9CB-469F-A165-70867728950E") { "minted" })
        assertEquals("minted", TrackIds.idFor("not-a-guid") { "minted" })
        assertEquals("minted", TrackIds.idFor(null) { "minted" })
    }

    @Test fun rpmIdsAreTakenOutOfTheMusicBrainzFieldsOnly() {
        val mb = "b1a9c0e9-d987-4042-ae91-78d6a3267d69"
        val tags = TrackTags(
            TagField.Title to text("rpm-1"), TagField.MusicBrainzReleaseId to text("rpm-0f3c"),
            TagField.MusicBrainzRecordingId to text(mb), TagField.MusicBrainzReleaseGroupId to text("RPM-77"),
        )
        assertEquals(TrackTags(TagField.Title to text("rpm-1"), TagField.MusicBrainzRecordingId to text(mb)), TrackIds.withoutRpmIds(tags))
    }

    @Test fun theMarkIsTakenOffATitleThatEndsWithItAfterASpace() {
        val mark = "\uD83C\uDD74"
        assertEquals("Killah" to true, ExplicitMark.split("Killah $mark"))
        assertEquals("Manchild" to true, ExplicitMark.split("Manchild $mark  "))
        for (title in listOf("Killah", mark, "Killah$mark", "A $mark B", "")) assertEquals(title to false, ExplicitMark.split(title))
        assertEquals(null to false, ExplicitMark.split(null))
    }

    @Test fun aNumberThatIsNotFiniteReadsAsNotSet() {
        val tags = TrackTags(TagField.DurationSeconds to TagValue.Real(Double.NaN), TagField.Bpm to TagValue.Real(Double.NEGATIVE_INFINITY))
        assertEquals(0.0, tags.real(TagField.DurationSeconds), 0.0)
        assertEquals(0.0, tags.real(TagField.Bpm), 0.0)
        assertEquals(50, TagField.entries.size)
    }

    // ── what goes to the store ──

    private fun sidecar(tags: TrackTags, art: Picture? = null): JsonObject =
        Json.parseToJsonElement(Sidecar.json(tags, "id-1", "A/T.flac", ".flac", art)).jsonObject

    private fun JsonObject.said(name: String): String? = this[name]?.jsonPrimitive?.content

    @Test fun theSidecarHasTheDesktopsNamesAndLeavesEmptyFieldsOut() {
        val tags = TrackTags(
            TagField.Title to text("T"), TagField.Genre to text(""), TagField.Year to whole(0), TagField.TrackNumber to whole(3),
            TagField.DurationSeconds to TagValue.Real(Double.NaN), TagField.RpmId to text("from-the-file"),
        )
        val said = sidecar(tags, Picture(byteArrayOf(1, 2), "image/png"))
        assertEquals("5", said.said("Version"))
        assertEquals("A/T.flac", said.said("RelativePath"))
        assertEquals("T", said.said("Title"))
        assertEquals("3", said.said("TrackNumber"))
        assertEquals("id-1", said.said("RpmId"))
        assertEquals("AQI=", said.said("Art"))
        assertEquals("image/png", said.said("ArtMime"))
        for (absent in listOf("Genre", "Year", "DurationSeconds")) assertNull(said[absent])
        assertNull(sidecar(tags)["Art"])
    }

    @Test fun aChallengeIsAnsweredOverTheNonceAndTheExactBytes() {
        val file = File.createTempFile("challenge", null).apply { deleteOnExit(); writeBytes(byteArrayOf(0, 1, 2, 3, 4, 5)) }
        // SHA-256 of 09 09 02 03 04.
        assertEquals(
            listOf("9598bc8565684e22d907a7543bf198a2a3ecf4d67dbbfd7ae0e4684da5aed748"),
            Challenge.answers(file, byteArrayOf(9, 9), listOf(ByteRange(2, 3))),
        )
        for (range in listOf(ByteRange(3, 4), ByteRange(-1, 2), ByteRange(0, 0))) {
            assertThrows(Challenge.OutsideFile::class.java) { Challenge.answers(file, byteArrayOf(0), listOf(range)) }
        }
    }

    @Test fun aFailureTheSameBytesWouldMeetAgainIsPermanent() {
        assertEquals(FailReason.Cloud_FailUnreadable to true, Failure.classify("Invalid data found when processing input"))
        assertEquals(FailReason.Cloud_FailChannels to true, Failure.classify("Rematrix is needed"))
        assertEquals(FailReason.Cloud_FailTranscode to true, Failure.classify("could not write header"))
        assertEquals(FailReason.Cloud_FailUnknown to false, Failure.classify("The upload was interrupted."))
    }

    // ── tags read from a file ──

    private fun read(vararg entries: Pair<String, String>) = FileTagReader.tags(FileTags(entries.toList()))

    @Test fun aSeparateTotalTakesThePlaceOfTheCountAfterTheSlash() {
        val tags = read("track" to "3/10", "TRACKTOTAL" to "12", "disc" to "1/2", "TOTALDISCS" to "3")
        assertEquals(listOf(3, 12, 1, 3), listOf(TagField.TrackNumber, TagField.TrackCount, TagField.DiscNumber, TagField.DiscCount).map(tags::whole))
    }

    @Test fun numbersAreReadAsParseIntReadsThem() {
        val tags = read("track" to " 07 of 9", "disc" to "B/2", "TBPM" to "120.7")
        assertEquals(listOf(7, 0, 0, 2), listOf(TagField.TrackNumber, TagField.TrackCount, TagField.DiscNumber, TagField.DiscCount).map(tags::whole))
        assertEquals(120.0, tags.real(TagField.Bpm), 0.0)
    }

    @Test fun aYearIsTheFirstFourCharactersOfTheDate() {
        assertEquals(2019, read("date" to "2019-05-01").whole(TagField.Year))
        assertEquals(0, read("date" to "May 2019").whole(TagField.Year))
        assertEquals(2019, read("date" to "May 2019", "year" to "2019").whole(TagField.Year))
    }

    @Test fun theOddKeysAreFound() {
        assertEquals("Satie; Debussy", read("composer" to "Satie", "COMPOSER" to "Debussy").text(TagField.Composers))
        assertEquals("abc", read("RPM_ID" to "abc").text(TagField.RpmId))
        assertEquals("abc", read("TXXX:rpm_id" to "abc").text(TagField.RpmId))
        assertNull(read("NOT_RPM_ID" to "abc").text(TagField.RpmId))
        assertEquals("La la", read("lyrics-eng" to "La la").text(TagField.Lyrics))
        assertNull(read("PERFORMER" to "Glenn Gould").text(TagField.Conductor))
        assertEquals("Herbert von Karajan", read("performer" to "Herbert von Karajan").text(TagField.Conductor))
        val marked = read("title" to "Killah \uD83C\uDD74")
        assertEquals("Killah", marked.text(TagField.Title))
        assertEquals(1, marked.whole(TagField.Advisory))
    }

    @Test fun theLibraryFillsOnlyWhatTheFileLacks() {
        val facts = LibraryFacts(title = "A", albumArtist = "B", trackNumber = 4, duration = 199.0)
        val tags = TrackTags(TagField.Title to text("X"), TagField.TrackNumber to whole(9), TagField.DurationSeconds to TagValue.Real(200.0)).filledFrom(facts)
        assertEquals("X", tags.text(TagField.Title))
        assertEquals("B", tags.text(TagField.AlbumArtist))
        assertEquals(9, tags.whole(TagField.TrackNumber))
        assertEquals(200.0, tags.real(TagField.DurationSeconds), 0.0)
        val filled = TrackTags().filledFrom(facts.copy(title = "Killah \uD83C\uDD74"))
        assertEquals("Killah", filled.text(TagField.Title))
        assertEquals(1, filled.whole(TagField.Advisory))
        assertEquals(199.0, filled.real(TagField.DurationSeconds), 0.0)
    }

    // ── the play counter in a file's tags ──

    private fun id3(version: Int, vararg frames: Pair<String, ByteArray>): ByteArray {
        val body = ByteArrayOutputStream()
        for ((id, bytes) in frames) {
            body.write(id.toByteArray())
            body.write(byteArrayOf(0, 0, 0, bytes.size.toByte(), 0, 0))
            body.write(bytes)
        }
        val size = body.size()
        return "ID3".toByteArray() + byteArrayOf(version.toByte(), 0, 0, 0, 0, (size shr 7).toByte(), (size and 0x7F).toByte()) + body.toByteArray()
    }

    @Test fun theLargestCounterIsRead() {
        val rating = "a@b".toByteArray() + byteArrayOf(0, 5, 0, 0, 1, 2)
        assertEquals(258, PlayCounter.read(id3(3, "TIT2" to byteArrayOf(0, 65), "PCNT" to byteArrayOf(0, 0, 0, 12), "POPM" to rating).inputStream()))
        assertEquals(12, PlayCounter.read(id3(4, "PCNT" to byteArrayOf(0, 0, 0, 12)).inputStream()))
        assertEquals(0, PlayCounter.read(id3(3, "POPM" to "a@b".toByteArray() + byteArrayOf(0, 5)).inputStream()))
        assertEquals(0, PlayCounter.read("fLaC and more bytes".toByteArray().inputStream()))
        assertEquals(0, PlayCounter.read(ByteArray(3).inputStream()))
    }

    // ── what the account holds ──

    private fun held(id: String, sha: String, album: String? = "Homogenic", seconds: Double = 305.0) =
        CloudTrack(id, sha, title = "Jóga", artist = "Björk", album = album, tags = CloudTrackTags(durationSeconds = seconds, trackNumber = 3))

    @Test fun copiesAreIndexedByHash() {
        val holdings = Holdings(listOf(held("a", "s1"), held("b", "s1", album = "Greatest Hits"), held("c", "s2")))
        assertEquals(listOf("a", "b"), holdings.copies("s1").map { it.rpmId })
        assertEquals(StoredCopy("a", "tags:björk|homogenic", 3, 0), holdings.copies("s1").first())
        assertTrue(holdings.copies("s3").isEmpty())
    }

    @Test fun findsTheSameSongWithinOneSecond() {
        val holdings = Holdings(listOf(held("a", "s1"), held("b", "s2", album = "", seconds = 200.0)))
        assertEquals("a", holdings.sameSong(" Jóga", "björk", "HOMOGENIC", 306.0, 0, 0))
        assertNull(holdings.sameSong("Jóga", "Björk", "Homogenic", 306.5, 0, 0))
        assertNull(holdings.sameSong("Jóga", "Björk", "", 200.0, 0, 0))
        assertNull(holdings.sameSong("Jóga", "Björk", "Homogenic", 0.0, 0, 0))
        assertNull(holdings.sameSong("Jóga", "Björk", "Homogenic", 305.0, 4, 0))
        assertEquals("a", holdings.sameSong("Jóga", "Björk", "Homogenic", 305.0, 3, 0))
        assertNull(Holdings(listOf(held("a", "s1", seconds = 0.0))).sameSong("Jóga", "Björk", "Homogenic", 0.5, 0, 0))
    }

    @Test fun whatTheRunCompletedIsFound() {
        val holdings = Holdings()
        val copy = StoredCopy("new", "tags:björk|homogenic", 3, 0)
        holdings.add("s9", copy, SongKey("Jóga", "Björk", "Homogenic", 305.0))
        assertEquals(listOf(copy), holdings.copies("s9"))
        assertEquals("new", holdings.sameSong("jóga ", "BJÖRK", "homogenic", 305.4, 0, 0))
    }
}
