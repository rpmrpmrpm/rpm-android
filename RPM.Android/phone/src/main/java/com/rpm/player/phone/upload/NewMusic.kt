package com.rpm.player.phone.upload

import com.rpm.player.core.R
import com.rpm.player.core.upload.ExplicitMark
import com.rpm.player.core.upload.Holdings
import com.rpm.player.core.upload.UploadStore
import com.rpm.player.phone.settings.bytes
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Music that arrived on the phone since rpm last asked about it: a song bought, downloaded or copied from a computer.
 * rpm asks whether to upload it.
 *
 * The songs rpm has asked about are kept per account in `<folder>/uploads/<account>.seen`, one id a line.
 */
class NewMusic(folder: File, account: String) {
    private val file = UploadStore.fileOf(folder, account, ".seen")

    /** The songs that rpm has not asked about and that the account does not hold already. A song is held when [holdings]
     * has the same song, or when [held] has its album with its title, the rule the picker uses for "Already in your
     * collection". The second rule also covers copies in the cloud that have no length to compare. */
    fun fresh(items: List<LibraryItem>, holdings: Holdings, held: HeldMusic): List<LibraryItem> {
        val seen = read()
        return items.filter { item ->
            val facts = item.facts
            item.id !in seen && !held.holds(item) &&
                holdings.sameSong(ExplicitMark.split(item.title).first, facts.artist, facts.album, facts.duration, facts.trackNumber, facts.discNumber) == null
        }
    }

    /** Whether rpm has asked about the phone's music in this account at all. */
    val hasAsked: Boolean get() = file.exists()

    /** Called for "Not now" and for every upload, so these songs are not offered again. */
    @Synchronized
    fun noteSeen(items: List<LibraryItem>) {
        if (items.isEmpty()) return
        val all = read() + items.map { it.id }
        val partial = File(file.path + ".part")
        try {
            file.parentFile?.mkdirs()
            partial.writeText(all.sorted().joinToString("\n"))
            Files.move(partial.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (_: IOException) {
            // Not kept: the same songs are offered again next time, which loses nothing.
        }
    }

    private fun read(): Set<Long> = try {
        file.readLines().mapNotNullTo(HashSet()) { it.toLongOrNull() }
    } catch (_: IOException) {
        emptySet()
    }
}

/** The card that offers music that arrived on the phone ([NewMusic]). */
object NewMusicCard {
    enum class Offer {
        None,
        Card,

        /** The person turned on "Upload new music without asking". */
        UploadNow,
    }

    /**
     * @property title "12 new tracks on this phone".
     * @property line "Discovery, Daft Punk, and 2 more albums (96 MB)".
     * @property covers a song of each of up to three albums, whose covers are shown.
     */
    data class Text(val title: String, val line: String, val covers: List<Long>)

    /**
     * What the new-music check reads. The check runs again whenever these change, so the card does not depend on which
     * of them arrives last: a read of the phone's library, the own collection read onto the wall, or the end of the
     * welcome.
     *
     * "Upload new music without asking" is left out on purpose. Turning it on from the card must not upload the card's
     * songs at once; the next check uses it.
     *
     * @property listing raised by each read of the phone's library that answered.
     * @property listingRead whether the own collection is on the wall and read.
     * @property ownTracks the number of tracks in the own collection. The songs the account holds come from it.
     */
    data class Facts(val account: String?, val mayRead: Boolean, val listing: Int, val listingRead: Boolean, val welcomeOpen: Boolean, val ownTracks: Int)

    /** Whether to offer [fresh] new songs. Nothing is offered while the own collection has not been read, because every
     * song would look new, nor while the welcome is open, which asks itself. */
    fun offer(fresh: Int, listingRead: Boolean, welcomeOpen: Boolean, withoutAsking: Boolean): Offer = when {
        fresh <= 0 || !listingRead || welcomeOpen -> Offer.None
        withoutAsking -> Offer.UploadNow
        else -> Offer.Card
    }

    fun text(fresh: List<LibraryItem>, words: Words): Text {
        val albums = fresh.distinctBy { it.albumId }
        val size = bytes(LibraryCount.of(fresh).bytes)
        val title = words.count(fresh.size, R.string.Upload_NewTracksOne, R.string.Upload_NewTracks)
        val first = albums.firstOrNull() ?: return Text(title, size, emptyList())
        val album = first.album
        val artist = first.owner
        val line = when (val more = albums.size - 1) {
            0 -> words.of(R.string.Upload_NewOneAlbum, album, artist, size)
            1 -> words.of(R.string.Upload_NewMoreAlbumsOne, album, artist, size)
            else -> words.of(R.string.Upload_NewMoreAlbums, album, artist, number(more), size)
        }
        return Text(title, line, albums.take(3).map { it.id })
    }
}
