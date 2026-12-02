package com.rpm.player.phone.profile

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.rpm.player.core.R
import com.rpm.player.core.cloud.ApiException
import com.rpm.player.phone.design.Glyph
import kotlinx.coroutines.CancellationException
import java.io.IOException

/**
 * The tabs of a person's page, in their order: everything they posted, their album reviews, the songs, albums and
 * stations they heart, the replies they wrote, and what they recommend. It is the iPhone's `ProfileTab`.
 */
enum class ProfileTab(@StringRes val label: Int, val mark: String) {
    All(R.string.Rpm_Profile_TabAll, Glyph.feed),
    Reviews(R.string.Rpm_Profile_TabReviews, Glyph.star),
    Favorites(R.string.Rpm_Profile_TabFavorites, Glyph.heart),
    Replies(R.string.Rpm_Profile_TabReplies, Glyph.reply),
    Recommendations(R.string.Rpm_Profile_TabRecommendations, Glyph.bullhorn),
}

/** A page of one tab's list, and the `before` of the next page; null at the end. */
class TabPage<T>(val items: List<T>, val next: Long?)

/**
 * A server that has not got the part of the page a tab shows: it answered with an error (404 or 401 for a route it does
 * not have), or with something that is not what was asked for (a feed that ignored `show=`).
 */
class NotReady : Exception("not ready")

/**
 * One tab's list on a person's page: read the first time the tab is picked, kept while the page is open, and read
 * again when the page is. Paged as the feed is ([PersonPage.more]).
 *
 * **The newest read wins**, as on the page: each read takes a number, and its answer is used only while no newer read
 * has started. Every call runs on the main thread.
 *
 * @param key what tells two items apart, so a page that overlaps the one before adds nothing twice.
 */
class TabList<T>(private val key: (T) -> String, private val read: suspend (before: Long?) -> TabPage<T>) {
    var items by mutableStateOf<List<T>>(emptyList())
        private set
    var next by mutableStateOf<Long?>(null)
        private set

    /** Whether the list has been read. False while it is read the first time and after a failed read. */
    var answered by mutableStateOf(false)
        private set

    /** Why the list could not be read: [R.string.Rpm_Profile_TabNotReady] or [R.string.Rpm_Profile_Offline]. */
    @get:StringRes
    var trouble by mutableStateOf<Int?>(null)
        private set

    /** Whether a read is due: nothing was read yet, or the page was read again since. The screen reads it then. */
    var due by mutableStateOf(true)
        private set

    private var ticket = 0
    private var readingMore = false

    suspend fun first() {
        val mine = ++ticket
        due = false
        try {
            val page = read(null)
            if (mine != ticket) return
            items = page.items
            next = page.next
            answered = true
            trouble = null
        } catch (stop: CancellationException) {
            // Read again the next time the tab shows.
            if (mine == ticket) due = true
            throw stop
        } catch (failed: Exception) {
            if (mine == ticket) trouble = troubleOf(failed)
        }
    }

    suspend fun more() {
        val before = next ?: return
        if (readingMore) return
        readingMore = true
        try {
            val mine = ticket
            val page = try {
                read(before)
            } catch (stop: CancellationException) {
                throw stop
            } catch (_: Exception) {
                return
            }
            if (mine != ticket) return
            val known = items.mapTo(HashSet(), key)
            items = items + page.items.filter { key(it) !in known }
            next = page.next
        } finally {
            readingMore = false
        }
    }

    /** Asks for a new read the next time the tab shows. What is shown stays until it answers. */
    fun stale() {
        ticket++
        readingMore = false
        due = true
    }

    /** Changes the items shown: a vote, a delete, a new item at the top. */
    fun change(transform: (List<T>) -> List<T>) {
        items = transform(items)
    }
}

/** What a tab shows in place of its list when it could not be read. */
@StringRes
internal fun troubleOf(failed: Exception): Int = when (failed) {
    // No answer at all: the network.
    is ApiException -> R.string.Rpm_Profile_TabNotReady
    is IOException -> R.string.Rpm_Profile_Offline
    // An answer that was not what was asked for (a route the server has not got, a body that did not read).
    else -> R.string.Rpm_Profile_TabNotReady
}
