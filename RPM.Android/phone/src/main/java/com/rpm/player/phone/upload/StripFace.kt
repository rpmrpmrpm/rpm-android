package com.rpm.player.phone.upload

import com.rpm.player.core.R
import com.rpm.player.core.upload.UploadSnapshot
import com.rpm.player.core.upload.UploadSnapshot.Phase

/**
 * What the upload strip shows for a snapshot: the sleeve, the two lines, the key and the band. The ring that stands in
 * for the strip while music plays shows the same colour and fraction. The iPhone's `StripFace`.
 *
 * @property fraction how far the pick is, from 0 to 1. Failed tracks count as through, as in the notification.
 */
data class StripFace(val sleeve: Sleeve, val line1: String, val line2: String, val key: Key, val band: Band, val fraction: Double) {
    sealed interface Sleeve {
        data object Upload : Sleeve

        /** The cover of the track in progress. */
        data class Cover(val trackId: String) : Sleeve
        data object Pause : Sleeve
        data object Wifi : Sleeve
        data object Warning : Sleeve
        data object Check : Sleeve
    }

    enum class Key {
        Pause,
        Play,

        /** Opens the upload sheet. */
        Open,

        /** Closes the pick ([com.rpm.player.core.upload.UploadEngine.endPick]). */
        Dismiss,
    }

    enum class Band {
        None,

        /** Cyan, with its glow. */
        Cyan,

        /** White, faint, with no glow. */
        Paused,

        /** Cyan, faint, with no glow: the upload waits for something outside it. */
        Waiting,
        Red,

        /** Cyan, the whole width. */
        Full,
    }

    companion object {
        /** How long a strip that finished without problems stays before it leaves by itself. */
        const val LEAVE_AFTER_MS = 4_000L

        /** How long a cover stays on the sleeve at least. Tracks the account holds already pass in a moment, and their
         * covers would flash past. */
        const val COVER_HOLD_MS = 1_000L

        /** How long the sleeve waits before it shows the next cover, given when it showed the last one. */
        fun coverWait(shownAt: Long?, now: Long): Long = if (shownAt == null) 0 else (COVER_HOLD_MS - (now - shownAt)).coerceAtLeast(0)

        /** The strip of a snapshot, or null when the pick has no track and no strip shows. [last] is the last track in
         * progress ([StripTrack]), shown while the snapshot has none between two tracks. */
        fun of(s: UploadSnapshot, last: UploadSnapshot.Current?, words: Words): StripFace? {
            if (s.total <= 0) return null
            val counted = count(s, words)
            val (through, all) = s.units
            val fraction = if (all > 0) through.toDouble() / all else 0.0
            val shown = s.current ?: last
            val cover = shown?.let { Sleeve.Cover(it.trackId) } ?: Sleeve.Upload
            val playing = shown?.let(::nowLine) ?: source(s, words)
            return when (s.phase) {
                Phase.Idle, Phase.Checking ->
                    StripFace(Sleeve.Upload, words.of(R.string.CloudChip_SummaryPreparingUpload), source(s, words), Key.Pause, Band.None, fraction)
                // Paused by the system or waiting for the screen, the run goes on by itself once the app is on the
                // screen, so the strip shows where it is.
                Phase.Uploading, Phase.PausedBySystem, Phase.WaitingForeground ->
                    StripFace(cover, counted, playing, Key.Pause, Band.Cyan, fraction)
                Phase.PausedByPerson ->
                    StripFace(Sleeve.Pause, words.of(R.string.CloudChip_CountPaused, counted), words.of(R.string.Upload_TapToContinue), Key.Play, Band.Paused, fraction)
                Phase.WaitingWifi -> StripFace(Sleeve.Wifi, counted, words.of(R.string.Upload_WaitingWifi), Key.Pause, Band.Waiting, fraction)
                Phase.WaitingNetwork -> StripFace(Sleeve.Wifi, counted, words.of(R.string.Upload_WaitingNetwork), Key.Pause, Band.Waiting, fraction)
                Phase.WaitingListing, Phase.WaitingService ->
                    StripFace(Sleeve.Upload, counted, words.of(R.string.Upload_WaitingService), Key.Pause, Band.Waiting, fraction)
                Phase.StorageFull -> StripFace(Sleeve.Warning, words.of(R.string.Upload_StorageFullShort), counted, Key.Open, Band.Red, fraction)
                Phase.Finished -> {
                    val failed = s.failed.size
                    val line2 = if (failed == 0) words.of(R.string.CloudChip_StageDone) else words.count(failed, R.string.Upload_FailedTapOne, R.string.Upload_FailedTap)
                    StripFace(Sleeve.Check, counted, line2, Key.Dismiss, Band.Full, 1.0)
                }
            }
        }

        /** A strip that finished without problems leaves by itself after [LEAVE_AFTER_MS]. With problems it stays until
         * the person opens or dismisses it. */
        fun leavesBySelf(s: UploadSnapshot): Boolean = s.total > 0 && s.phase == Phase.Finished && s.failed.isEmpty()

        /** "412 of 1,284 tracks uploaded". */
        fun count(s: UploadSnapshot, words: Words): String = words.of(
            if (s.total == 1) R.string.CloudChip_CountUploadOne else R.string.CloudChip_CountUpload,
            number(s.uploaded + s.known),
            number(s.total),
        )

        /** "Music on this phone, 1,284 tracks". A pick from both sources is named by the music library. */
        private fun source(s: UploadSnapshot, words: Words): String {
            val name = words.of(if (s.source == UploadSnapshot.Source.Files) R.string.Upload_FilesTile else R.string.Upload_LibraryTile)
            return if (s.total == 1) words.of(R.string.Upload_NameCountOne, name) else words.of(R.string.Upload_NameCount, name, number(s.total))
        }

        /** "Dancing Queen, ABBA", or what of it is known. */
        internal fun nowLine(current: UploadSnapshot.Current): String =
            listOfNotNull(current.title, current.artist).filter { it.isNotEmpty() }.joinToString(", ")
    }
}

/**
 * The last track in progress that the strip shows. Between two tracks the snapshot has no track in progress for a
 * moment, and the strip keeps this one, so its cover does not change to the upload glyph and back. It is forgotten when
 * the upload settles, so the next pick does not start with a track of the last one.
 */
fun stripTrack(last: UploadSnapshot.Current?, s: UploadSnapshot): UploadSnapshot.Current? =
    s.current ?: last.takeUnless { s.total == 0 || s.phase.settled }

/** The welcome's last step while the person's first song is being uploaded: the iPhone's `WelcomeWait`. */
object WelcomeWait {
    /** The ring shows the track in progress, whichever it is: the first track may have failed, and the song is picked
     * when any track is in. Null while no track is in progress. */
    fun fraction(s: UploadSnapshot): Double? = s.current?.fraction

    /** A song of the person's is on its way, so the last step waits for it: a pick has tracks, and has not ended with
     * none of them in rpm cloud. A pick that ended with tracks in brings its song when the wall is read at its end. */
    fun songComing(s: UploadSnapshot): Boolean = s.total > 0 && !(s.phase == Phase.Finished && s.uploaded + s.known == 0)

    /** "Dancing Queen, ABBA" under the ring: the track in progress. Null while none is. */
    fun trackLine(s: UploadSnapshot): String? = s.current?.let(StripFace::nowLine)
}
