package com.rpm.player.phone.profile

import com.rpm.player.core.cloud.FeedItem
import com.rpm.player.core.cloud.Post
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Feed tab with less of some people ([thinned]): "Show less from this user". */
class FeedThinnedTest {
    private fun post(owner: String, id: String) = FeedItem.OfPost(Post(ownerId = owner, postId = id))

    private fun ids(items: List<FeedItem>) = items.map { (it as FeedItem.OfPost).post.postId }

    @Test fun nobodySeenLessLeavesTheFeedAlone() {
        val feed = listOf(post("a", "1"), post("b", "2"))
        assertEquals(feed, thinned(feed, emptySet()))
    }

    @Test fun onlyOneInFourOfAPersonSeenLessStays() {
        val feed = (1..9).map { post("ines", "i$it") } + post("mara", "m1")
        assertEquals(listOf("i1", "i5", "i9", "m1"), ids(thinned(feed, setOf("ines"))))
    }

    @Test fun theOthersKeepEveryPostInOrder() {
        val feed = listOf(post("ines", "i1"), post("mara", "m1"), post("ines", "i2"), post("jonas", "j1"), post("mara", "m2"))
        assertEquals(listOf("i1", "m1", "j1", "m2"), ids(thinned(feed, setOf("ines"))))
    }
}
