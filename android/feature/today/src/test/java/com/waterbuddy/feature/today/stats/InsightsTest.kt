package com.waterbuddy.feature.today.stats

import com.waterbuddy.core.model.DayTotal
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InsightsTest {
    private val today = LocalDate.of(2026, 9, 28) // a Monday

    /** [n] days ending today, with [ml] giving each day's total. */
    private fun days(n: Int, goal: Int = 2000, ml: (LocalDate) -> Int) =
        (n - 1 downTo 0).map { back -> today.minusDays(back.toLong()).let { DayTotal(it, ml(it), goal) } }

    @Test
    fun `counts goal days in the last 30`() {
        val list = days(60) { if (it.dayOfMonth % 2 == 0) 2000 else 1000 }
        // Aug 30 .. Sep 28: 15 even dates.
        assertEquals(15, Insights.from(list).goalDays30)
    }

    @Test
    fun `best weekday needs at least two days`() {
        val list = days(84) { if (it.dayOfWeek == DayOfWeek.TUESDAY) 3000 else 1500 }
        val insights = Insights.from(list)
        assertEquals(DayOfWeek.TUESDAY, insights.bestWeekday)
        assertEquals(3000, insights.bestWeekdayMl)

        val single = days(84) { if (it == today) 5000 else 0 }
        assertNull(Insights.from(single).bestWeekday)
    }

    @Test
    fun `month change compares the last 30 days to the 30 before`() {
        val list = days(60) { if (it.isAfter(today.minusDays(30))) 2200 else 2000 }
        assertEquals(10, Insights.from(list).monthChangePercent)
        assertNull(Insights.from(days(30) { 2000 }).monthChangePercent)
    }

    @Test
    fun `biggest day`() {
        val list = days(40) { if (it == today.minusDays(3)) 4100 else 1800 }
        assertEquals(today.minusDays(3), Insights.from(list).biggestDay?.date)
    }

    @Test
    fun `monthly averages skip empty days and cover twelve months`() {
        val list = days(365) { if (it.monthValue == 9 && it.dayOfMonth <= 10) 2000 else if (it.monthValue == 9) 0 else 1000 }
        val months = monthlyAverages(list, today, 2000)
        assertEquals(12, months.size)
        assertEquals(LocalDate.of(2025, 10, 1), months.first().date)
        assertEquals(LocalDate.of(2026, 9, 1), months.last().date)
        assertEquals(2000, months.last().totalMl) // empty days in September don't drag it down
        assertEquals(1000, months[0].totalMl)
    }
}
