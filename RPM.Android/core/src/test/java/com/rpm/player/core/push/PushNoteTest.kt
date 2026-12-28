package com.rpm.player.core.push

import com.rpm.player.core.cloud.Notice
import com.rpm.player.core.cloud.NoticeTarget
import com.rpm.player.core.cloud.target
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** The `rpm` value of a push, read as the notification it is about. The first two are the iPhone's fixtures. */
class PushNoteTest {

    @Test fun aReplyPushOpensItsPost() {
        val note = PushNote.read(
            """{"id":"1790000300000#r1","kind":"reply","to":"u-me","from":"u-ben","owner":"u-ana","post":"p1","reply":"r1"}""",
            name = "Ben",
        )!!
        assertEquals("u-me", note.to)
        assertEquals("1790000300000#r1", note.notice.id)
        assertEquals(Notice.REPLY, note.notice.kind)
        assertEquals("Ben", note.notice.fromName)
        assertEquals("r1", note.notice.replyId)
        assertEquals(NoticeTarget.OfPost("u-ana", "p1", "u-ben"), note.notice.target("u-me"))
        assertEquals(1, note.notice.count)
        assertFalse(note.notice.read)
    }

    @Test fun aBadgePushOpensTheEditPage() {
        val note = PushNote.read("""{"id":"1790000400000#b","kind":"badge","to":"u-me","from":"u-me","badge":"first-post"}""", name = "")!!
        assertEquals("first-post", note.notice.badgeId)
        assertEquals(NoticeTarget.EditPage, note.notice.target("u-me"))
    }

    @Test fun aReviewPushNamesItsAlbum() {
        val note = PushNote.read("""{"id":"1","kind":"friendReview","to":"u-me","from":"u-ben","album":"Aja"}""", name = "Ben")!!
        assertEquals("Aja", note.notice.albumTitle)
        assertEquals(NoticeTarget.Person("u-ben"), note.notice.target("u-me"))
    }

    /** A push from a newer server with a kind this build does not know. */
    @Test fun aPushOfAnUnknownKindIsNotKnownAndOpensNothing() {
        val note = PushNote.read("""{"id":"1","kind":"later","to":"u-me","from":"u-ben"}""", name = "Ben")!!
        assertFalse(note.notice.known)
        assertEquals(NoticeTarget.Nothing, note.notice.target("u-me"))
    }

    @Test fun whatIsNotAPushOfRpmIsNull() {
        assertNull(PushNote.read(null, name = ""))
        assertNull(PushNote.read("not json", name = ""))
        assertNull(PushNote.read("""{"kind":"reply","from":"u-ben"}""", name = ""))
    }
}
