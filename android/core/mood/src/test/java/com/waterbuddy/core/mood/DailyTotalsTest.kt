package com.waterbuddy.core.mood

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyTotalsTest {
    private val today = LocalDate.of(2026, 10, 17)
    private fun drink(daysAgo: Long, ml: Int, goal: Int, hour: Int = 10) =
        today.minusDays(daysAgo).let { LoggedDrink(it, it.atTime(hour, 0), ml, goal) }

    @Test
    fun aPastDayKeepsTheGoalItHad() {
        // Reached 2 L when the goal was 2 L; the goal is 3 L now.
        val days = DailyTotals.of(listOf(drink(1, 1000, 2000), drink(1, 1000, 2000, hour = 15)), today.minusDays(2), today, currentGoal = 3000)
        assertEquals(3, days.size)
        val yesterday = days[1]
        assertEquals(2000, yesterday.goalMl)
        assertTrue(yesterday.met)
        assertEquals(1, Streaks.current(days, today))
    }

    @Test
    fun theLastDrinkOfTheDaySetsItsGoal() {
        val days = DailyTotals.of(listOf(drink(1, 1500, 2500, hour = 9), drink(1, 500, 2000, hour = 20)), today.minusDays(1), today, currentGoal = 2500)
        assertEquals(2000, days[0].goalMl)
        assertTrue(days[0].met)
    }

    @Test
    fun todayAndUnknownGoalsUseTheCurrentGoal() {
        val days = DailyTotals.of(listOf(drink(1, 2000, 0), drink(0, 2000, 1500)), today.minusDays(1), today, currentGoal = 2500)
        assertEquals(2500, days[0].goalMl) // logged before goals were remembered
        assertFalse(days[0].met)
        assertEquals(2500, days[1].goalMl) // today follows the goal as it is now
        assertFalse(days[1].met)
    }

    @Test
    fun daysWithoutDrinksAreThereButNotMet() {
        val days = DailyTotals.of(emptyList(), today.minusDays(6), today, currentGoal = 2000)
        assertEquals(7, days.size)
        assertEquals(today, days.last().date)
        assertTrue(days.none { it.met })
    }
}
