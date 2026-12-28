package com.rpm.player.phone.push

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PushPromptTest {
    private class FakeScreen(override var refusedOnce: Boolean = false) : PushPrompt.Screen {
        var asked = 0
        override fun ask() {
            asked++
        }
    }

    @Test fun theQuestionWaitsForTheAnswer() = runBlocking {
        val prompt = PushPrompt()
        val screen = FakeScreen()
        prompt.opened(screen, restored = false)
        val asking = async(start = CoroutineStart.UNDISPATCHED) { prompt.ask() }

        yield()
        assertEquals(1, screen.asked)
        assertFalse(asking.isCompleted)
        prompt.answered()

        asking.await()
    }

    @Test fun withNoScreenThereIsNoQuestionToWaitFor() = runBlocking { PushPrompt().ask() }

    /** The system makes the screen again under the prompt, and gives the answer to the new one. */
    @Test fun aScreenMadeAgainUnderThePromptStillGetsTheAnswer() = runBlocking {
        val prompt = PushPrompt()
        val first = FakeScreen()
        prompt.opened(first, restored = false)
        val asking = async(start = CoroutineStart.UNDISPATCHED) { prompt.ask() }
        prompt.closed(first)
        prompt.opened(FakeScreen(), restored = true)

        yield()
        assertFalse(asking.isCompleted)
        prompt.answered()

        asking.await()
    }

    /** A new screen that is not the old one made again never gets the old one's answer. Without this the switch would
     *  stay on for ever. */
    @Test fun aNewScreenEndsTheWait() = runBlocking {
        val prompt = PushPrompt()
        val first = FakeScreen()
        prompt.opened(first, restored = false)
        val asking = async(start = CoroutineStart.UNDISPATCHED) { prompt.ask() }
        prompt.closed(first)
        prompt.opened(FakeScreen(), restored = false)

        asking.await()
    }

    /** Android can make the new screen before it takes the old one away. */
    @Test fun anOldScreenThatClosesLateLeavesTheNewOne() {
        val prompt = PushPrompt()
        val first = FakeScreen()
        val second = FakeScreen(refusedOnce = true)
        prompt.opened(first, restored = false)
        prompt.opened(second, restored = true)
        prompt.closed(first)

        assertTrue(prompt.refusedOnce)
        prompt.closed(second)
        assertFalse(prompt.refusedOnce)
    }
}
