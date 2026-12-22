package com.rpm.player.media

import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The phone's media module must give the same bytes and fingerprints as the desktop app: the hash of the
 * canonical copy is the key of the blob in rpm cloud, and the rpm database matches on the fingerprints.
 * assets/fixtures/expected.json holds what the desktop app's own ffmpeg and fpcalc make of each fixture.
 * scripts/make_media_fixtures.py in the rpm repo writes it, and rpm/scripts/sync_media.py copies it here.
 */
@RunWith(AndroidJUnit4::class)
class MediaModuleTest {
    companion object {
        private lateinit var folder: File
        private lateinit var files: JSONObject
        private lateinit var loudness: JSONObject

        /** The fixtures are assets of the test APK, and the module reads paths, so they are copied out once. */
        @BeforeClass
        @JvmStatic
        fun copyFixtures() {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val assets = instrumentation.context.assets
            folder = File(instrumentation.targetContext.cacheDir, "fixtures")
            folder.deleteRecursively()
            folder.mkdirs()
            for (name in assets.list("fixtures").orEmpty()) {
                assets.open("fixtures/$name").use { input ->
                    File(folder, name).outputStream().use { input.copyTo(it) }
                }
            }
            val expected = JSONObject(File(folder, "expected.json").readText())
            files = expected.getJSONObject("files")
            loudness = expected.getJSONObject("loudness")
        }
    }

    private val media = MediaModule.shared

    @Test
    fun moduleIsInThisBuild() = assertTrue("librpmmedia.so did not load", MediaModule.isAvailable)

    // The canonical copy

    @Test
    fun canonicalEqualsDesktop() = forEach(canonicalCases) { name ->
        val copy = media.canonical(fixture(name), temp(name))
        assertEquals(file(name).getString("canonical_sha256"), copy.sha256)
        assertEquals(file(name).getLong("canonical_size"), copy.size)
    }

    /** Paths reach C as UTF-8. JNI's own string conversion writes characters outside the BMP differently. */
    @Test
    fun canonicalOfNonAsciiPath() = test {
        val named = temp("Björk – Jóga 日本 🎵.mp3")
        fixture("cbr.mp3").copyTo(named)
        val copy = media.canonical(named, temp("Björk – Jóga 日本 🎵 copy.mp3"))
        assertEquals(file("cbr.mp3").getString("canonical_sha256"), copy.sha256)
    }

    /** The MP4 muxer that .m4a chooses refuses E-AC-3; the desktop then writes the generic MP4 muxer. */
    @Test
    fun canonicalRetriesWithGenericMp4() = test {
        val copy = media.canonical(fixture("eac3.m4a"), temp("eac3.m4a"))
        assertEquals(file("eac3.m4a").getString("canonical_sha256"), copy.sha256)
    }

    @Test
    fun canonicalOfRefusedFileThrows() = forEach(refusedCases) { name ->
        val output = temp(name)
        val error = refused { media.canonical(fixture(name), output) }
        assertTrue(error.message.orEmpty().isNotEmpty())
        assertFalse(output.exists())
    }

    /** The module keeps its last error in one global buffer, so two calls at once must not mix their answers. */
    @Test
    fun twoCallsAtOnceKeepTheirOwnAnswers() = test {
        repeat(4) {
            val good = async(Dispatchers.Default) { media.canonical(fixture("cbr.mp3"), temp("cbr.mp3")) }
            val bad = async(Dispatchers.Default) {
                runCatching { media.canonical(fixture("notaudio.mp3"), temp("notaudio.mp3")) }
            }
            assertEquals(file("cbr.mp3").getString("canonical_sha256"), good.await().sha256)
            val error = bad.await().exceptionOrNull()
            assertTrue("notaudio.mp3 gave a canonical copy", error is MediaException)
            assertTrue(error?.message.orEmpty().isNotEmpty())
        }
    }

    // Fingerprints

    @Test
    fun fingerprintEqualsFpcalc() = forEach(names { !it.isNull("fingerprint") }) { name ->
        val want = file(name).getJSONObject("fingerprint")
        val raw = want.getJSONArray("raw").let { array -> IntArray(array.length()) { array.getInt(it) } }
        val print = media.fingerprint(fixture(name))
        assertArrayEquals(raw, print.raw)
        assertEquals(want.getString("text"), print.text)
        assertEquals(want.getDouble("seconds"), print.seconds, 0.005)
    }

    @Test
    fun fingerprintOfRefusedFileThrows() = forEach(refusedCases) { name ->
        assertTrue(refused { media.fingerprint(fixture(name)) }.message.orEmpty().isNotEmpty())
    }

    // Decoding and renditions

    /**
     * Each fixture was made with an exact length. The decoder removes the encoder's padding, so it returns
     * exactly that many frames: tracks of an album join without a gap.
     */
    @Test
    fun decodesExactlyTheTracksSamples() = forEach(names { !it.isNull("frames_44100") }) { name ->
        assertEquals(file(name).getLong("frames_44100"), media.decodedFrames(fixture(name), 44100))
    }

    @Test
    fun decodingARefusedFileThrows() = forEach(refusedCases) { name ->
        assertTrue(refused { media.decodedFrames(fixture(name), 44100) }.message.orEmpty().isNotEmpty())
    }

    /** The head clip rpm cloud plays first: AAC at 128 kbps, the first 3 seconds. Read back by Android itself. */
    @Test
    fun renditionIsPlayableAac() = test {
        val output = temp("head.m4a")
        media.rendition(fixture("aac.m4a"), output, kilobits = 128, seconds = 3.0)
        val format = audioFormat(output)
        assertEquals(MediaFormat.MIMETYPE_AUDIO_AAC, format.getString(MediaFormat.KEY_MIME))
        assertEquals(3.0, format.getLong(MediaFormat.KEY_DURATION) / 1e6, 0.05)
    }

    @Test
    fun wholeTrackRendition() = test {
        val output = temp("whole.m4a")
        media.rendition(fixture("plain.flac"), output, kilobits = 128, seconds = 0.0)
        assertEquals(6.0, audioFormat(output).getLong(MediaFormat.KEY_DURATION) / 1e6, 0.05)
    }

    // Loudness

    /**
     * By ITU-R BS.1770 a 1 kHz sine whose peak is at -23 dBFS on both channels measures -23 LUFS, and its
     * true peak is that amplitude.
     */
    @Test
    fun loudnessOfASine() = forEach(listOf("sine-23.flac", "sine-33.flac")) { name ->
        val want = loudness.getJSONObject(name)
        val measured = media.loudness(fixture(name)) ?: throw AssertionError("no signal measured")
        assertEquals(want.getDouble("lufs"), measured.lufs, 0.1)
        assertEquals(want.getDouble("true_peak"), measured.truePeak, 0.001)
    }

    @Test
    fun loudnessOfARefusedFileThrows() = forEach(refusedCases) { name ->
        assertTrue(refused { media.loudness(fixture(name)) }.message.orEmpty().isNotEmpty())
    }

    // Tags

    @Test
    fun tagsMatchTheFile() = forEach(names { (it.optJSONObject("tags")?.length() ?: 0) > 0 }) { name ->
        val tags = media.tags(fixture(name))
        val want = file(name).getJSONObject("tags")
        for (key in want.keys()) assertEquals("$key in $name", want.getString(key), tags.first(key))
    }

    @Test
    fun keysCompareWithoutCase() = test {
        val tags = media.tags(fixture("plain.flac"))
        assertEquals("Parity", tags.first("TITLE"))
        assertEquals("Parity", tags.first("Title"))
    }

    @Test
    fun pictureIsTheCover() = forEach(names { !it.isNull("picture_mime") }) { name ->
        val picture = media.tags(fixture(name)).picture ?: throw AssertionError("no picture")
        assertEquals(file(name).getString("picture_mime"), picture.mime)
        val cover = if (picture.mime == "image/webp") "cover.webp" else "cover.png"
        assertArrayEquals(fixture(cover).readBytes(), picture.bytes)
    }

    @Test
    fun noPictureIsNull() = test {
        assertNull(media.tags(fixture("plain.flac")).picture)
    }

    @Test
    fun durationIsTheTracks() = test {
        assertEquals(6.0, media.tags(fixture("plain.flac")).duration, 0.01)
    }

    @Test
    fun tagsOfARefusedFileThrow() = forEach(refusedCases) { name ->
        assertTrue(refused { media.tags(fixture(name)) }.message.orEmpty().isNotEmpty())
    }

    // Helpers

    private fun fixture(name: String) = File(folder, name)

    /** A path in a folder of its own, so calls that run at the same time never share an output. */
    private fun temp(name: String): File {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val own = File(cache, "out/${UUID.randomUUID()}")
        own.mkdirs()
        return File(own, name)
    }

    private fun file(name: String): JSONObject = files.getJSONObject(name)

    private fun names(filter: (JSONObject) -> Boolean): List<String> =
        files.keys().asSequence().filter { filter(file(it)) }.sorted().toList()

    /** Every fixture the desktop makes a canonical copy of. */
    private val canonicalCases get() = names { !it.isNull("canonical_sha256") }

    /** The fixtures the desktop's ffmpeg refuses. */
    private val refusedCases get() = names { it.isNull("canonical_sha256") }

    private fun test(block: suspend CoroutineScope.() -> Unit): Unit = runBlocking(block = block)

    /** Checks every name and fails once at the end with every name that failed, so one run shows them all. */
    private fun forEach(names: List<String>, check: suspend (String) -> Unit): Unit = runBlocking {
        assertTrue("expected.json has no cases for this test", names.isNotEmpty())
        val failures = names.mapNotNull { name ->
            try {
                check(name)
                null
            } catch (e: Throwable) {
                "$name: $e"
            }
        }
        if (failures.isNotEmpty()) fail(failures.joinToString("\n"))
    }

    private suspend fun refused(call: suspend () -> Unit): MediaException {
        try {
            call()
        } catch (e: MediaException) {
            return e
        }
        throw AssertionError("the call did not throw MediaException")
    }

    private fun audioFormat(file: File): MediaFormat {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            assertEquals(1, extractor.trackCount)
            return extractor.getTrackFormat(0)
        } finally {
            extractor.release()
        }
    }
}
