package com.rpm.player.phone.coach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The welcome's steps ([WelcomeSteps]): the support step only while the account is asked, the song step only with a
 * song, and the page shown when the one asked for has dropped out. */
class WelcomeStepsTest {
    private fun made(asks: Boolean, hasSong: Boolean, offersMusic: Boolean = false, songComing: Boolean = false) =
        WelcomeSteps(asks, offersMusic, WelcomeSteps.song(hasSong, songComing))

    @Test fun theMusicStepFollowsTheLanguage() {
        val steps = made(asks = false, hasSong = true, offersMusic = true)
        assertEquals(listOf(WelcomePage.LANGUAGE, WelcomePage.MUSIC, WelcomePage.LOOK, WelcomePage.LAYOUT, WelcomePage.SPIN), steps.steps)
        assertEquals(WelcomePage.LOOK, made(asks = false, hasSong = true).shown(WelcomePage.MUSIC))
    }

    @Test fun theSongStepWaitsForASongOnItsWay() {
        assertEquals(WelcomeSteps.SongStep.WAITING, WelcomeSteps.song(hasSong = false, songComing = true))
        assertEquals(WelcomeSteps.SongStep.READY, WelcomeSteps.song(hasSong = true, songComing = true))
        assertEquals(WelcomePage.SPIN, made(asks = false, hasSong = false, songComing = true).after(WelcomePage.LAYOUT))
    }

    @Test fun anAccountThatIsAskedWithASongHasFiveStepsTheSupportStepFourth() {
        val steps = made(asks = true, hasSong = true)
        assertEquals(listOf(WelcomePage.LANGUAGE, WelcomePage.LOOK, WelcomePage.LAYOUT, WelcomePage.SUPPORT, WelcomePage.SPIN), steps.steps)
        assertEquals(4, steps.number(WelcomePage.SUPPORT))
        assertEquals(5, steps.number(WelcomePage.SPIN))
    }

    @Test fun aSupporterIsNotAskedAndTheLayoutStepLeadsToTheSong() {
        val steps = made(asks = false, hasSong = true)
        assertEquals(listOf(WelcomePage.LANGUAGE, WelcomePage.LOOK, WelcomePage.LAYOUT, WelcomePage.SPIN), steps.steps)
        assertEquals(WelcomePage.SPIN, steps.after(WelcomePage.LAYOUT))
    }

    @Test fun withNoSongTheSupportStepIsTheLast() {
        val steps = made(asks = true, hasSong = false)
        assertEquals(WelcomePage.SUPPORT, steps.after(WelcomePage.LAYOUT))
        assertNull(steps.after(WelcomePage.SUPPORT))
    }

    @Test fun afterAPurchaseOnTheSupportStepTheSongShows() {
        assertEquals(WelcomePage.SPIN, made(asks = false, hasSong = true).shown(WelcomePage.SUPPORT))
    }

    @Test fun afterAPurchaseOnTheSupportStepWithNoSongNothingIsLeft() {
        assertNull(made(asks = false, hasSong = false).shown(WelcomePage.SUPPORT))
    }

    @Test fun backFromTheSongGoesToTheSupportStepWhileItIsThere() {
        assertEquals(WelcomePage.SUPPORT, made(asks = true, hasSong = true).before(WelcomePage.SPIN))
        assertEquals(WelcomePage.LAYOUT, made(asks = false, hasSong = true).before(WelcomePage.SPIN))
        assertEquals(WelcomePage.HELLO, made(asks = true, hasSong = true).before(WelcomePage.LANGUAGE))
    }
}
