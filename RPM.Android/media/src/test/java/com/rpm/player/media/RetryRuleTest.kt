package com.rpm.player.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The desktop's CanonicalAudio tries a refused MP4-family copy again with the generic MP4 muxer. */
class RetryRuleTest {
    @Test
    fun mp4FamilyRetriesOnTheMuxersTwoRefusals() {
        assertTrue(needsMp4Retry("m4a", "Could not find tag for codec eac3 in stream #0"))
        assertTrue(needsMp4Retry("M4B", "could not write header"))
    }

    @Test
    fun otherExtensionsAndOtherErrorsDoNotRetry() {
        assertFalse(needsMp4Retry("mp3", "Could not write header"))
        assertFalse(needsMp4Retry("m4a", "Invalid data found when processing input"))
    }
}
