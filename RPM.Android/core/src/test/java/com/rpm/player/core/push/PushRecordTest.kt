package com.rpm.player.core.push

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PushRecordTest {
    @get:Rule val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "push.json") }

    @Test fun nothingIsKeptAtFirst() {
        val record = PushRecord(file)
        assertNull(record.switchOnFor)
        assertNull(record.sent)
        assertFalse(record.prompted)
        assertFalse(file.exists())
    }

    @Test fun theNextStartReadsWhatWasKept() {
        PushRecord(file).apply {
            switchOnFor = "u-me"
            sent = "t1"
            prompted = true
        }

        val next = PushRecord(file)
        assertEquals("u-me", next.switchOnFor)
        assertEquals("t1", next.sent)
        assertTrue(next.prompted)
    }

    @Test fun aValueIsForgotten() {
        PushRecord(file).apply {
            switchOnFor = "u-me"
            sent = "t1"
            switchOnFor = null
        }

        assertNull(PushRecord(file).switchOnFor)
        assertEquals("t1", PushRecord(file).sent)
    }

    @Test fun aDamagedFileIsAnEmptyRecordThatCanBeWritten() {
        file.writeText("{\"switchOnFor\":")

        val record = PushRecord(file)
        assertNull(record.switchOnFor)
        record.switchOnFor = "u-me"
        assertEquals("u-me", PushRecord(file).switchOnFor)
    }
}
