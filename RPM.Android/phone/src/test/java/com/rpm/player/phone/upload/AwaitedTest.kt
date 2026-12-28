package com.rpm.player.phone.upload

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A background job can start the process, and asks for the upload before the stored queue is read. */
class AwaitedTest {
    @Test
    fun aJobThatAsksBeforeTheQueueIsReadGetsTheUpload() = runBlocking {
        val upload = Awaited<String>()
        val job = async(start = CoroutineStart.UNDISPATCHED) { upload.within(LONG) }

        yield()
        assertFalse("the job does not take 'not read yet' for 'there is none'", job.isCompleted)
        upload.known("the upload")

        assertEquals("the upload", job.await())
    }

    @Test
    fun aJobThatAsksLaterGetsTheUploadAtOnce() = runBlocking {
        val upload = Awaited<String>()
        upload.known("the upload")

        assertEquals("the upload", upload.within(LONG))
    }

    @Test
    fun withNoAccountTheJobGetsNothingAndDoesNotWait() = runBlocking {
        val upload = Awaited<String>()
        val job = async(start = CoroutineStart.UNDISPATCHED) { upload.within(LONG) }
        upload.known(null)

        assertNull(job.await())
    }

    @Test
    fun whileAnotherAccountIsReadTheJobWaitsForIt() = runBlocking {
        val upload = Awaited<String>()
        upload.known("the first account's upload")
        upload.reading()
        val job = async(start = CoroutineStart.UNDISPATCHED) { upload.within(LONG) }

        yield()
        assertFalse(job.isCompleted)
        upload.known("the second account's upload")

        assertEquals("the second account's upload", job.await())
    }

    @Test
    fun theWaitEndsWhenNothingIsEverRead() = runBlocking {
        assertNull(Awaited<String>().within(20))
    }

    @Test
    fun aJobThatIsStoppedWhileItWaitsStopsWaiting() = runBlocking {
        val upload = Awaited<String>()
        var got = false
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            upload.within(LONG)
            got = true
        }
        job.cancel()
        upload.known("the upload")
        job.join()

        assertTrue(job.isCancelled)
        assertFalse(got)
    }

    private companion object {
        const val LONG = 10_000L
    }
}
