package com.waterbuddy.core.mood

import com.waterbuddy.core.model.DayTotal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class StreaksTest {
    private val today = LocalDate.of(2026, 9, 26)
    private fun day(daysAgo: Long, met: Boolean) = DayTotal(today.minusDays(daysAgo), if (met) 2000 else 500, 2000)

    @Test
    fun countsBackFromTodayWhenTodayIsMet() {
        val days = listOf(day(0, true), day(1, true), day(2, true), day(3, false), day(4, true))
        assertEquals(3, Streaks.current(days, today))
    }

    @Test
    fun anUnfinishedTodayDoesNotBreakTheStreak() {
        val days = listOf(day(0, false), day(1, true), day(2, true))
        assertEquals(2, Streaks.current(days, today))
    }

    @Test
    fun aMissedYesterdayEndsIt() {
        assertEquals(0, Streaks.current(listOf(day(0, false), day(1, false), day(2, true)), today))
    }

    @Test
    fun bestFindsTheLongestRunIncludingGaps() {
        val days = listOf(day(9, true), day(8, true), day(7, true), day(6, true), day(5, false), day(3, true), day(2, true))
        assertEquals(4, Streaks.best(days))
    }
}
