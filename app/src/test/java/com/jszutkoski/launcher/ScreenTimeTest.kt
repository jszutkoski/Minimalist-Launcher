package com.jszutkoski.launcher

import com.jszutkoski.launcher.ScreenTime.Change
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenTimeTest {
    private val midnight = 1_000_000L
    private val now = midnight + 10_000

    private fun on(activity: String, time: Long) = Change(activity, true, time)
    private fun off(activity: String, time: Long) = Change(activity, false, time)

    @Test
    fun addsSeparateStretches() {
        val changes = listOf(on("a", midnight + 100), off("a", midnight + 300), on("b", midnight + 500), off("b", midnight + 600))
        assertEquals(300L, ScreenTime.foreground(changes, midnight, now))
    }

    @Test
    fun anAppOpenBeforeMidnightCountsFromMidnight() {
        val changes = listOf(on("a", midnight - 5_000), off("a", midnight + 200))
        assertEquals(200L, ScreenTime.foreground(changes, midnight, now))
    }

    @Test
    fun twoAppsSharingTheScreenCountOnce() {
        val changes = listOf(on("a", midnight + 100), on("b", midnight + 200), off("a", midnight + 300), off("b", midnight + 400))
        assertEquals(300L, ScreenTime.foreground(changes, midnight, now))
    }

    @Test
    fun pausedThenStoppedCountsOnce() {
        val changes = listOf(on("a", midnight + 100), off("a", midnight + 200), off("a", midnight + 250))
        assertEquals(100L, ScreenTime.foreground(changes, midnight, now))
    }

    @Test
    fun homeComingBackClosesWhateverWasLeftOpen() {
        val changes = listOf(on("a", midnight + 100), Change("", false, midnight + 400, home = true))
        assertEquals(300L, ScreenTime.foreground(changes, midnight, now))
    }

    @Test
    fun stillOpenCountsUntilNow() {
        assertEquals(1_000L, ScreenTime.foreground(listOf(on("a", now - 1_000)), midnight, now))
    }

    @Test
    fun format() {
        assertEquals("2 h 14 min", ScreenTime.format(2 * 3_600_000L + 14 * 60_000L))
        assertEquals("14 min", ScreenTime.format(14 * 60_000L))
        assertEquals("0 min", ScreenTime.format(59_000L))
    }

    @Test
    fun eachVisitIsAnOpening() {
        val changes = listOf(on("a", midnight + 100), off("a", midnight + 200), on("a", midnight + 8_000), off("a", midnight + 9_000))
        assertEquals(2, ScreenTime.opens(changes, midnight))
    }

    @Test
    fun movingBetweenItsScreensIsOneOpening() {
        // Leaving one screen for the next: a moment with none in front.
        val changes = listOf(on("a", midnight + 100), off("a", midnight + 200), on("b", midnight + 250), off("b", midnight + 400))
        assertEquals(1, ScreenTime.opens(changes, midnight))
    }

    @Test
    fun homeInBetweenMakesANewOpeningHoweverSoon() {
        val changes = listOf(on("a", midnight + 100), off("a", midnight + 200), Change("", false, midnight + 300, home = true), on("a", midnight + 1_000))
        assertEquals(2, ScreenTime.opens(changes, midnight))
    }

    @Test
    fun openedBeforeMidnightIsYesterdays() {
        val changes = listOf(on("a", midnight - 5_000), off("a", midnight + 100), on("a", midnight + 6_000))
        assertEquals(1, ScreenTime.opens(changes, midnight))
    }

    @Test
    fun limitsReadAsTheyAreSaid() {
        assertEquals("30 min", DailyLimit.format(30))
        assertEquals("1 h", DailyLimit.format(60))
        assertEquals("1 h 30 min", DailyLimit.format(90))
        assertEquals("2 h", DailyLimit.format(120))
    }

    @Test
    fun theLimitIsPastAtItsMinute() {
        assertFalse(DailyLimit.isPast(ScreenTime.AppDay(29 * 60_000L, 3), 30))
        assertTrue(DailyLimit.isPast(ScreenTime.AppDay(30 * 60_000L, 3), 30))
    }

    private fun stop(activity: String, time: Long) = Change(activity, false, time, stopped = true)

    /** A product opened from another: the first screen's stop comes after the second is in front. */
    private val sameScreenTwice = listOf(
        on("a", midnight + 100), off("a", midnight + 200), on("a", midnight + 250), stop("a", midnight + 300),
    )

    @Test
    fun aScreenOpeningAnotherOfItsKindKeepsCounting() {
        val changes = sameScreenTwice + off("a", midnight + 9_250) + stop("a", midnight + 9_300)
        assertEquals(9_100L, ScreenTime.foreground(changes, midnight, now))
    }

    @Test
    fun aScreenOpeningAnotherOfItsKindIsOneOpening() {
        val changes = sameScreenTwice + off("a", midnight + 8_000) + on("b", midnight + 8_050)
        assertEquals(1, ScreenTime.opens(changes, midnight))
    }

    @Test
    fun aCrashStopsWithNoPauseAndStillCloses() {
        val changes = listOf(on("a", midnight + 100), stop("a", midnight + 400))
        assertEquals(300L, ScreenTime.foreground(changes, midnight, now))
    }

    @Test
    fun aDialogOnTopDoesNotHideALaterCrash() {
        // Paused under a dialog and back, with no stop; a minute later it crashes.
        val changes = listOf(
            on("a", midnight + 100), off("a", midnight + 200), on("a", midnight + 300), stop("a", midnight + 60_300),
        )
        assertEquals(60_100L, ScreenTime.foreground(changes, midnight, midnight + 100_000))
    }
}
