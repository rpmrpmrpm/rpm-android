package com.rpm.player.core.upload

/** Why a track was not uploaded. The names are the strings keys, and are kept in the queue's file. */
enum class FailReason { Cloud_FailChannels, Cloud_FailUnreadable, Cloud_FailTranscode, Cloud_FailUnknown }

/**
 * Whether a failure is one the same bytes would meet again. The words are FFmpeg's, and the rule is the desktop's
 * CloudFailure.Classify, as the web has it.
 */
internal object Failure {
    private val CHANNELS = words("Rematrix is needed|not enough information to do it|Invalid channel layout|channel layout is not supported")
    private val UNREADABLE = words("Invalid data found|Error while decoding|could not find codec parameters|Decoder not found|Unknown decoder")
    private val TRANSCODE = words("Could not find tag for codec|Could not write header|Output file does not contain")

    /** The reason, and whether to give up on the track. Anything not recognised is not permanent: giving up wrongly
     * loses a track, retrying wrongly costs one try. */
    fun classify(said: String): Pair<FailReason, Boolean> = when {
        CHANNELS.containsMatchIn(said) -> FailReason.Cloud_FailChannels to true
        UNREADABLE.containsMatchIn(said) -> FailReason.Cloud_FailUnreadable to true
        TRANSCODE.containsMatchIn(said) -> FailReason.Cloud_FailTranscode to true
        else -> FailReason.Cloud_FailUnknown to false
    }

    private fun words(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)
}
