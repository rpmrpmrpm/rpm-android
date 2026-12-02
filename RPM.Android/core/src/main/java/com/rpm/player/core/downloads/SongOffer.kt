package com.rpm.player.core.downloads

import com.rpm.player.core.downloads.AlbumDownloads.Standing

/**
 * The download item in a song's long-press menu: what pressing it will do to the song on this phone. The iPhone's
 * `SongOffer` (RPMLibrary/SongOffer.swift).
 *
 * A song is downloaded on its own as an album of one track ([DownloadBook.songKey]), through the same machinery, rate
 * and network rules as a record.
 *
 * **A song that a downloaded record or playlist holds has no item.** The app knows a record or a playlist as a whole: it
 * is on the phone when every one of its tracks has a file, and a track it holds that has no file is fetched again. So
 * one song cannot be taken out of a downloaded record and leave the record partly downloaded; the downloader would
 * bring the file straight back. The record's or the list's own key removes it. This also holds while the song has its
 * own download as well: removing that would leave the file where it is, and the item would seem to do nothing.
 */
enum class SongOffer {
    /** "Download song": not on the phone yet, or its own download is stuck and this tries again. */
    Download,

    /** "Stop download": its own download is under way. */
    Stop,

    /** "Remove download": it is on the phone through its own download alone. */
    Remove;

    companion object {
        /**
         * What the menu offers for one song, or null for no item.
         *
         * @param own where the song's own download stands ([DownloadBook.songKey]), or null when it was not asked for
         * on its own.
         * @param bundled whether a downloaded record or playlist asks for the song ([AlbumDownloads.bundled]).
         */
        fun of(own: Standing?, bundled: Boolean): SongOffer? = when {
            bundled -> null
            own == null || own is Standing.Stuck -> Download
            own is Standing.Downloading -> Stop
            else -> Remove
        }
    }
}
