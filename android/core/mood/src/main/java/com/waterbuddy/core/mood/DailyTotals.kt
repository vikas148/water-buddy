package com.waterbuddy.core.mood

import com.waterbuddy.core.model.DayTotal
import java.time.LocalDate
import java.time.LocalDateTime

/** One logged drink: its hydration [day], when it was drunk, and the daily goal at the time (0: unknown). */
data class LoggedDrink(val day: LocalDate, val at: LocalDateTime, val ml: Int, val goalMl: Int = 0)

object DailyTotals {
    /**
     * One [DayTotal] per day from [first] to [today], oldest first. A past day keeps the goal it had (its
     * last drink's), so raising the goal later doesn't undo days already reached. Today, days without
     * drinks, and drinks from before goals were remembered use [currentGoal].
     */
    fun of(drinks: List<LoggedDrink>, first: LocalDate, today: LocalDate, currentGoal: Int): List<DayTotal> {
        val totals = HashMap<LocalDate, Int>()
        val goals = HashMap<LocalDate, Int>()
        for (d in drinks.sortedBy { it.at }) {
            totals[d.day] = (totals[d.day] ?: 0) + d.ml
            if (d.goalMl > 0) goals[d.day] = d.goalMl
        }
        val out = ArrayList<DayTotal>()
        var day = first
        while (!day.isAfter(today)) {
            val goal = if (day == today) currentGoal else goals[day] ?: currentGoal
            out += DayTotal(day, totals[day] ?: 0, goal)
            day = day.plusDays(1)
        }
        return out
    }
}
