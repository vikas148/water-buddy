package com.waterbuddy.core.mood

import com.waterbuddy.core.model.Mood
import com.waterbuddy.core.model.TimeOfDay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DayWindowTest {
    private val wake = LocalTime.of(7, 0)
    private val sleep = LocalTime.of(23, 0)
    private val day = LocalDate.of(2026, 9, 26)

    @Test
    fun timeOfDayFollowsTheDayArc() {
        val w = DayWindow.of(day, wake, sleep)
        assertEquals(TimeOfDay.WAKE_UP, w.timeOfDay(day.atTime(7, 30)))
        assertEquals(TimeOfDay.MORNING, w.timeOfDay(day.atTime(10, 0)))
        assertEquals(TimeOfDay.AFTER_LUNCH, w.timeOfDay(day.atTime(13, 30)))
        assertEquals(TimeOfDay.EVENING, w.timeOfDay(day.atTime(20, 0)))
        assertEquals(TimeOfDay.NIGHT, w.timeOfDay(day.atTime(23, 30)))
    }

    @Test
    fun sleepAfterMidnightBelongsToPreviousDay() {
        val lateSleep = LocalTime.of(0, 30)
        val w = DayWindow.containing(LocalDateTime.of(2026, 9, 27, 0, 15), wake, lateSleep)
        assertEquals(day.atTime(wake), w.wakeAt)
        assertEquals(LocalDateTime.of(2026, 9, 27, 0, 30), w.sleepAt)
    }

    @Test
    fun earlyMorningDrinkCountsTowardToday() {
        val w = DayWindow.containing(day.atTime(6, 0), wake, sleep)
        assertEquals(day.atTime(wake), w.wakeAt)
        assertEquals(day.atTime(3, 0), w.dayStart)
    }

    @Test
    fun behindScheduleNeedsMoreThanOneGlassGap() {
        val w = DayWindow.of(day, wake, sleep)
        val noon = day.atTime(15, 0) // halfway through a 16h window
        assertFalse(Hydration.isBehindSchedule(w, noon, totalMl = 800, goalMl = 2000, glassMl = 250))
        assertTrue(Hydration.isBehindSchedule(w, noon, totalMl = 500, goalMl = 2000, glassMl = 250))
    }

    @Test
    fun petNeverWorseThanSleepyAtNight() {
        val mood = MoodEngine.mood(TimeOfDay.NIGHT, hydrationPercent = 0, behindSchedule = true, streak = 0, minutesSinceLastNudge = null)
        assertEquals(Mood.SLEEPY, mood)
    }
}
