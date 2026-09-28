package com.waterbuddy.feature.today.stats

import com.waterbuddy.core.model.DayTotal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/** Premium insights, worked out from daily totals (oldest first, ending today). */
data class Insights(
    /** Days the goal was reached in the last 30. */
    val goalDays30: Int,
    /** Weekday with the highest average over the last 12 weeks; null without enough data. */
    val bestWeekday: DayOfWeek?,
    val bestWeekdayMl: Int,
    /** Average of the last 30 days against the 30 before, in percent; null without data for both. */
    val monthChangePercent: Int?,
    val biggestDay: DayTotal?,
) {
    companion object {
        fun from(days: List<DayTotal>): Insights {
            val last30 = days.takeLast(30)
            val weekdays = days.takeLast(84).filter { it.totalMl > 0 }
                .groupBy { it.date.dayOfWeek }
                .filterValues { it.size >= 2 } // one lucky day isn't a pattern
                .mapValues { (_, list) -> list.map { it.totalMl }.average().toInt() }
            val best = weekdays.maxByOrNull { it.value }
            val now = average(last30)
            val before = average(days.dropLast(30).takeLast(30))
            return Insights(
                goalDays30 = last30.count { it.met },
                bestWeekday = best?.key,
                bestWeekdayMl = best?.value ?: 0,
                monthChangePercent = if (now > 0 && before > 0) ((now - before) * 100 / before) else null,
                biggestDay = days.filter { it.totalMl > 0 }.maxByOrNull { it.totalMl },
            )
        }

        /** Average over the days something was logged, like the Daily average card. */
        private fun average(days: List<DayTotal>): Int = days.filter { it.totalMl > 0 }.map { it.totalMl }.average().let { if (it.isNaN()) 0 else it.toInt() }
    }
}

/**
 * One bar per month for the last 12 months (oldest first): the average of the days something was
 * logged. The date is the first of the month.
 */
fun monthlyAverages(days: List<DayTotal>, today: LocalDate, goalMl: Int): List<DayTotal> {
    val byMonth = days.filter { it.totalMl > 0 }.groupBy { YearMonth.from(it.date) }
    val thisMonth = YearMonth.from(today)
    return (11 downTo 0).map { back ->
        val month = thisMonth.minusMonths(back.toLong())
        val avg = byMonth[month]?.map { it.totalMl }?.average()?.toInt() ?: 0
        DayTotal(month.atDay(1), avg, goalMl)
    }
}
