package com.waterbuddy.feature.today.stats

import com.waterbuddy.core.model.DayTotal
import com.waterbuddy.core.mood.LoggedDrink
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsMathTest {
    private val today = LocalDate.of(2026, 10, 17) // a Saturday

    @Test
    fun `weeks follow the locale's first day and months are calendar months`() {
        val us = Period.containing(Range.WEEK, today, Locale.US)
        assertEquals(LocalDate.of(2026, 10, 11), us.start) // Sunday
        assertEquals(LocalDate.of(2026, 10, 17), us.end)
        val uk = Period.containing(Range.WEEK, today, Locale.UK)
        assertEquals(LocalDate.of(2026, 10, 12), uk.start) // Monday
        assertEquals(7, uk.length)

        val month = Period.containing(Range.MONTH, today)
        assertEquals(LocalDate.of(2026, 10, 1), month.start)
        assertEquals(LocalDate.of(2026, 10, 31), month.end)
        assertEquals(LocalDate.of(2026, 9, 1), month.previous().start)

        val year = Period.containing(Range.YEAR, today)
        assertEquals(LocalDate.of(2025, 11, 1), year.start)
        assertEquals(LocalDate.of(2026, 10, 31), year.end)
    }

    @Test
    fun `free users look back 30 days, Premium a year, nobody before the first drink`() {
        val firstDay = today.minusDays(200)
        val thisWeek = Period.containing(Range.WEEK, today, Locale.UK)
        assertEquals(Back.OPEN, backFrom(thisWeek, today, firstDay, premium = false))

        // Six weeks back is past the free 30 days.
        var old = thisWeek
        repeat(5) { old = old.previous() }
        assertEquals(LocalDate.of(2026, 9, 7), old.start)
        assertEquals(Back.PREMIUM, backFrom(old, today, firstDay, premium = false))
        assertEquals(Back.OPEN, backFrom(old, today, firstDay, premium = true))

        // Nothing logged before this week: no way back.
        assertEquals(Back.NONE, backFrom(thisWeek, today, firstDay = today.minusDays(1), premium = true))
        assertEquals(Back.NONE, backFrom(Period.containing(Range.YEAR, today), today, firstDay, premium = true))

        assertTrue(canGoForward(Period.containing(Range.DAY, today.minusDays(1)), today))
        assertTrue(!canGoForward(Period.containing(Range.DAY, today), today))
    }

    @Test
    fun `page totals count only days that happened`() {
        val days = listOf(DayTotal(today.minusDays(2), 2000, 2000), DayTotal(today.minusDays(1), 0, 2000), DayTotal(today, 1000, 2000))
        val s = PeriodSummary.of(days)
        assertEquals(3000, s.totalMl)
        assertEquals(1500, s.averageMl) // the empty day doesn't drag it down
        assertEquals(1, s.goalDays)
        assertEquals(3, s.days)
        assertEquals(today.minusDays(2), s.bestDay?.date)
        assertNull(PeriodSummary.of(listOf(DayTotal(today, 0, 2000))).bestDay)
    }

    @Test
    fun `the streak says what today needs`() {
        assertEquals("Reach your goal of 2.5 L today to start a streak.", StreakStatus(0, 3, 400, 2500).message)
        assertEquals("750 ml more today makes it 4 days in a row.", StreakStatus(3, 3, 1750, 2500).message)
        assertEquals("Goal reached today. Your streak has started!", StreakStatus(1, 3, 2500, 2500).message)
        assertEquals("Goal reached today. That's 4 days in a row!", StreakStatus(4, 4, 2600, 2500).message)
    }

    @Test
    fun `patterns split the water by part of day and find the usual first and last glass`() {
        fun drink(daysAgo: Long, time: String, ml: Int) =
            today.minusDays(daysAgo).let { day ->
                val t = LocalTime.parse(time)
                // A glass after midnight belongs to the day before.
                LoggedDrink(day, (if (t.hour < 4) day.plusDays(1) else day).atTime(t), ml)
            }
        val drinks = (0L..3L).flatMap { d -> listOf(drink(d, "08:00", 500), drink(d, "14:00", 250), drink(d, "00:30", 250)) } +
            drink(60, "09:00", 1000) // older than 30 days: only in the all-time numbers
        val p = Patterns.from(drinks, today)
        assertEquals(50, p.shares[PartOfDay.MORNING])
        assertEquals(25, p.shares[PartOfDay.AFTERNOON])
        assertEquals(25, p.shares[PartOfDay.NIGHT])
        assertNull(p.shares[PartOfDay.EVENING])
        assertEquals(LocalTime.of(8, 0), p.firstGlass)
        assertEquals(LocalTime.of(0, 30), p.lastGlass) // late, not early
        assertEquals(5000L, p.lifetimeMl)
        assertEquals(13, p.drinks)
        assertEquals(5, p.daysTracked)

        assertNull(Patterns.from(drinks.take(6), today).firstGlass) // two days: no habit yet
    }
}
