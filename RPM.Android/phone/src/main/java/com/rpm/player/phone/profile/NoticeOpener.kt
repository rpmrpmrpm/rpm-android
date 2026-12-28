package com.rpm.player.phone.profile

import com.rpm.player.core.cloud.Notice
import com.rpm.player.core.cloud.NoticeTarget
import com.rpm.player.core.cloud.Post
import com.rpm.player.core.cloud.PostOpening
import com.rpm.player.core.cloud.target
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Opens what a notification is about: the one path for a row in the bell and for a tapped push. It is the iPhone's
 * `RootView.openNotice`.
 *
 * A reply, a vote or a mention opens its post, read by its ids, on whoever's page it is. What opens after the read, also
 * when it fails, is decided by [PostOpening]. **Only the latest call opens anything**: each call takes a ticket, and an
 * answer opens its post only while its ticket is the newest. Every call is made on the main thread, and [scope] runs on
 * it.
 *
 * @param held the reader's own post with this id, when the part of their page that has been read holds it.
 */
class NoticeOpener(
    private val scope: CoroutineScope,
    private val readPost: suspend (ownerId: String, postId: String) -> Post?,
    private val held: (postId: String) -> Post?,
    private val onPost: (Post) -> Unit,
    private val onPerson: (userId: String) -> Unit,
    private val onEditPage: () -> Unit,
) {
    private var ticket = 0

    /** Opens what [note] is about, for the [reader] who is signed in. */
    fun open(note: Notice, reader: String) {
        val mine = ++ticket
        when (val target = note.target(reader)) {
            is NoticeTarget.OfPost -> scope.launch {
                val read = try {
                    Result.success(readPost(target.ownerId, target.postId))
                } catch (stopped: CancellationException) {
                    throw stopped
                } catch (failed: Exception) {
                    Result.failure(failed)
                }
                if (mine != ticket) return@launch
                when (val opening = PostOpening.of(read, target.ownerId, target.otherwise, reader, held(target.postId))) {
                    is PostOpening.Open -> onPost(opening.post)
                    is PostOpening.Person -> onPerson(opening.userId)
                    PostOpening.Nothing -> Unit
                }
            }
            NoticeTarget.EditPage -> onEditPage()
            is NoticeTarget.Person -> onPerson(target.userId)
            NoticeTarget.Nothing -> Unit
        }
    }

    /** What a post still being read would open over has changed: the list was opened again, the page was closed, or
     *  another account signed in. It opens nothing then. */
    fun drop() {
        ticket++
    }
}
