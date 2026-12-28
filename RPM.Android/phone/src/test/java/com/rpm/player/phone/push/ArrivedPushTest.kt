package com.rpm.player.phone.push

import com.rpm.player.core.cloud.Notice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The data of a push, as the server writes it: strings only, with the notification's fields as one JSON text. */
class ArrivedPushTest {
    private val rpm = """{"id":"n1","kind":"reply","to":"u-me","from":"u-ben","owner":"u-me","post":"p1","reply":"r1"}"""

    @Test fun aPushIsReadWithItsSenderAndItsGroup() {
        val push = ArrivedPush.read(mapOf("rpm" to rpm, "name" to "ben", "thread" to "post:u-me:p1"))!!

        assertEquals("u-me", push.note.to)
        assertEquals("n1", push.note.notice.id)
        assertEquals(Notice.REPLY, push.note.notice.kind)
        assertEquals("ben", push.note.notice.fromName)
        assertEquals("post:u-me:p1", push.thread)
        assertEquals(rpm, push.rpm)
    }

    /** A build shows only what it has words for. The server can learn a new kind before this phone does. */
    @Test fun aKindThisBuildDoesNotKnowIsLeftOut() {
        assertNull(ArrivedPush.read(mapOf("rpm" to """{"id":"n1","kind":"somethingNew","to":"u-me"}""", "name" to "ben")))
    }

    @Test fun aMessageWithoutANotificationIsLeftOut() {
        assertNull(ArrivedPush.read(emptyMap()))
        assertNull(ArrivedPush.read(mapOf("rpm" to "not json")))
    }

    @Test fun withoutAGroupItIsGroupedByItsKind() {
        assertEquals(Notice.REPLY, ArrivedPush.read(mapOf("rpm" to rpm))!!.thread)
    }
}
