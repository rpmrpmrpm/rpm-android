package com.rpm.player.core.playback

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.rpm.player.core.R
import com.rpm.player.core.cloud.LinkedProvider
import com.rpm.player.core.cloud.LinkedRefusal
import java.io.IOException

/**
 * Why the player is standing still when somebody wanted it to play, as the iPhone's `PlaybackFailure` (RPMAudio). The
 * playback service holds it and publishes it in the session's extras ([EXTRA]), so the screens can say it.
 *
 * Only the failures this player can tell apart are named. The iPhone's others (a file the decoder rejects, a track the
 * store refuses) are shown by the screens as the player's error, in one sentence.
 *
 * @property said the sentence for it, the iPhone's `said`; null for [None], which is never shown.
 * @property namesProvider whether [said] has a place for the linked storage provider's name ([EXTRA_PROVIDER]).
 */
enum class PlaybackFailure(@StringRes val said: Int?, val namesProvider: Boolean) {
    /** Nothing to say. */
    None(null, namesProvider = false),

    /** The phone has no network, and what was asked for is not on the phone. */
    Offline(R.string.Rpm_Playback_Offline, namesProvider = false),

    /** The connection broke, and the record is being opened again ([RecordRecovery]). */
    Dropped(R.string.Rpm_Playback_Dropped, namesProvider = false),

    /** The server failed while the internet works, and the record is tried again. */
    ServerFault(R.string.Rpm_Playback_Unreachable, namesProvider = false),

    /** The player tried the record for a while and stopped trying. Play tries again. */
    StoppedTrying(R.string.Rpm_Playback_TryLater, namesProvider = false),

    /** A linked file that is no longer at its provider, or whose linked storage was unlinked. */
    LinkedGone(R.string.Linked_PlayMissing, namesProvider = true),

    /** The provider of a linked file refused rpm's sign-in. Signing in to the provider again, in rpm on a computer or on
     * the web, fixes it; this app does not link storage. */
    LinkedNeedsSignin(R.string.Linked_PlayNeedsSigninElsewhere, namesProvider = true),

    /** A linked file in a format this device does not decode. A linked file has no copy made by rpm to play instead. */
    LinkedNotHere(R.string.Linked_PlayNotHere, namesProvider = false),
    ;

    /** Whether the queue moves on to the next track when it reaches this failure by itself. Each of these is about one
     * linked file or its account: the next track is not affected, and asking again gives the same answer. A track the
     * listener chose stops with its sentence instead. */
    val passesOver: Boolean get() = this == LinkedGone || this == LinkedNeedsSignin || this == LinkedNotHere

    companion object {
        /** The session extra that carries the failure's name. Absent, as on the TV, means [None]. */
        const val EXTRA = "rpm.playback.failure"

        /** The session extra that carries the linked storage provider of the track that failed ("dropbox"), for a
         * failure that [namesProvider]. */
        const val EXTRA_PROVIDER = "rpm.playback.failure.provider"

        /** The failure an extra names; [None] for anything this build does not know. */
        fun of(name: String?): PlaybackFailure = entries.firstOrNull { it.name == name } ?: None

        /** The failure for a linked track the cloud would not sign. */
        fun linked(refusal: LinkedRefusal): PlaybackFailure = when (refusal) {
            LinkedRefusal.Missing, LinkedRefusal.Unlinked -> LinkedGone
            LinkedRefusal.NeedsSignin -> LinkedNeedsSignin
        }
    }
}

/** The sentence for [failure], with the provider named where the sentence has a place for it; null for [PlaybackFailure.None]. */
@Composable
fun saidOf(failure: PlaybackFailure, provider: String?): String? {
    val said = failure.said ?: return null
    return if (failure.namesProvider) stringResource(said, LinkedProvider.name(provider)) else stringResource(said)
}

/**
 * A linked track that does not play here, thrown from the open of its item ([TrackSources]). It names the item
 * ([mediaId]) because Media3 can report the error of the next item while the item before it is still the current one.
 * [provider] is the track's linked storage, or null when the library row is not loaded.
 */
class LinkedNotPlayed(val mediaId: String, val failure: PlaybackFailure, val provider: String?) :
    IOException("$mediaId does not play here: $failure")
