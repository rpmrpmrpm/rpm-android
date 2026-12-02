package com.rpm.player.core.playback

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which originals this device decodes, and the rate the cloud is asked for when it does not: the iPhone's `PlaysHereTests`
 * and `AudioLadder.asked` cases. The catalogue rows are the user's own: 137 ALAC and 662 E-AC-3 tracks in an `.m4a`.
 */
class OriginalDecodingTest {

    @Test
    fun `ALAC and Dolby originals decode only with the FFmpeg extension`() {
        for (codec in listOf("MPEG-4 Audio (alac)", "MPEG-4 Audio (ec-3)", "MPEG-4 Audio (ac-3)", "Apple Lossless", "Dolby Digital Plus", "E-AC-3")) {
            assertFalse(codec, TrackSources.decodesOriginal(".m4a", codec, extension = false))
            assertTrue(codec, TrackSources.decodesOriginal(".m4a", codec, extension = true))
        }
    }

    @Test
    fun `the formats Media3 decodes itself need no extension`() {
        assertTrue(TrackSources.decodesOriginal(".m4a", "MPEG-4 Audio (mp4a)", extension = false))
        assertTrue(TrackSources.decodesOriginal(".m4a", "MPEG-4 Audio (fLaC)", extension = false))
        assertTrue(TrackSources.decodesOriginal(".flac", "Flac Audio", extension = false))
        assertTrue(TrackSources.decodesOriginal(".mp3", null, extension = false))
    }

    @Test
    fun `the file type is read from a type with or without its dot, or from a path`() {
        assertTrue(TrackSources.decodesOriginal("m4a", null, extension = false))
        assertTrue(TrackSources.decodesOriginal(".FLAC", null, extension = false))
        assertTrue(TrackSources.decodesOriginal("Joji/Nectar/18 - Your Man.m4a", null, extension = false))
        assertFalse(TrackSources.decodesOriginal("Joji/Nectar/18 - Your Man.m4a", "MPEG-4 Audio (ec-3)", extension = false))
    }

    @Test
    fun `a container no extractor here reads never decodes, and neither does an unknown one`() {
        assertFalse(TrackSources.decodesOriginal(".wma", "Windows Media Audio", extension = true))
        assertFalse(TrackSources.decodesOriginal(".ape", null, extension = true))
        assertFalse(TrackSources.decodesOriginal(null, null, extension = true))
        assertFalse(TrackSources.decodesOriginal("", "MPEG-4 Audio (mp4a)", extension = true))
    }

    @Test
    fun `an original this device does not decode is asked for at the top AAC rung`() {
        assertEquals(320, AudioLadder.asked(AudioLadder.ORIGINAL, decodesOriginal = false))
        assertEquals(AudioLadder.ORIGINAL, AudioLadder.asked(AudioLadder.ORIGINAL, decodesOriginal = true))
    }

    @Test
    fun `a lossy setting is asked for as it is, whatever the original`() {
        assertEquals(192, AudioLadder.asked(192, decodesOriginal = false))
        assertEquals(AudioLadder.FREE_KILOBITS, AudioLadder.asked(AudioLadder.FREE_KILOBITS, decodesOriginal = false))
    }

    @Test
    fun `a decoder or an output refusing the format is told apart from the network failing`() {
        assertTrue(TrackSources.refusedHere(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED))
        assertTrue(TrackSources.refusedHere(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))
        assertTrue(TrackSources.refusedHere(PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertTrue(TrackSources.refusedHere(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED))
        assertTrue(TrackSources.refusedHere(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED))
        assertFalse(TrackSources.refusedHere(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertFalse(TrackSources.refusedHere(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertFalse(TrackSources.refusedHere(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))
        assertFalse(TrackSources.refusedHere(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED))
    }
}
