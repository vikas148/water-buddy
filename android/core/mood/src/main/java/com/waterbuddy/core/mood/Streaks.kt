package com.waterbuddy.core.mood

import com.waterbuddy.core.model.DayTotal
import java.time.LocalDate

object Streaks {
    /**
     * Consecutive days with the goal met, ending today, or yesterday if today isn't done yet
     * (so a streak doesn't look broken in the morning).
     */
    fun current(days: List<DayTotal>, today: LocalDate): Int {
        val met = days.filter { it.met }.map { it.date }.toSet()
        var day = if (today in met) today else today.minusDays(1)
        var count = 0
        while (day in met) {
            count++
            day = day.minusDays(1)
        }
        return count
    }

    fun best(days: List<DayTotal>): Int {
        var best = 0
        var run = 0
        var previous: LocalDate? = null
        for (d in days.sortedBy { it.date }) {
            run = if (d.met && previous != null && d.date == previous.plusDays(1) && run > 0) run + 1 else if (d.met) 1 else 0
            previous = d.date
            best = maxOf(best, run)
        }
        return best
    }
}
