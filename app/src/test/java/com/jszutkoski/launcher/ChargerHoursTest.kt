package com.jszutkoski.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargerHoursTest {
    @Test
    fun theNightGoesPastMidnight() {
        val night = DayHours.NIGHT
        assertTrue(20 * 60 in night)
        assertTrue(0 in night)
        assertTrue(8 * 60 - 1 in night)
        assertFalse(8 * 60 in night)
        assertFalse(20 * 60 - 1 in night)
    }

    @Test
    fun hoursWithinOneDay() {
        val nap = DayHours(13 * 60, 15 * 60)
        assertTrue(13 * 60 in nap)
        assertFalse(15 * 60 in nap)
        assertFalse(0 in nap)
    }

    @Test
    fun theSameStartAndEndIsTheWholeDay() {
        assertTrue((0 until 24 * 60).all { it in DayHours(600, 600) && it in DayHours.ALL_DAY })
    }
}
