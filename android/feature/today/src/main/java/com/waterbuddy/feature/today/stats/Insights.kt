package com.waterbuddy.feature.today.stats

import com.waterbuddy.core.model.DayTotal
import com.waterbuddy.core.mood.LoggedDrink
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import kotlin.math.roundToInt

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

enum class PartOfDay(val label: String) { MORNING("Morning"), AFTERNOON("Afternoon"), EVENING("Evening"), NIGHT("Night") }

fun partOfDay(time: LocalTime): PartOfDay = when (time.hour) {
    in 5..11 -> PartOfDay.MORNING
    in 12..16 -> PartOfDay.AFTERNOON
    in 17..21 -> PartOfDay.EVENING
    else -> PartOfDay.NIGHT
}

/** Premium: when in the day the water goes in, and the all-time totals. */
data class Patterns(
    /** Share of the last 30 days' water by part of the day, in percent; empty without drinks. */
    val shares: Map<PartOfDay, Int>,
    /** The usual (median) time of the day's first and last drink over the last 30 days; null under 3 days. */
    val firstGlass: LocalTime?,
    val lastGlass: LocalTime?,
    /** Everything the app keeps (up to a year). */
    val lifetimeMl: Long,
    val drinks: Int,
    val daysTracked: Int,
) {
    companion object {
        fun from(drinks: List<LoggedDrink>, today: LocalDate): Patterns {
            val recent = drinks.filter { !it.day.isBefore(today.minusDays(29)) && !it.day.isAfter(today) }
            val total = recent.sumOf { it.ml }
            val shares = if (total == 0) emptyMap() else recent.groupBy { partOfDay(it.at.toLocalTime()) }
                .mapValues { (_, list) -> (list.sumOf { it.ml } * 100.0 / total).roundToInt() }
            val byDay = recent.groupBy { it.day }.values.map { list -> list.minBy { it.at } to list.maxBy { it.at } }
            return Patterns(
                shares = shares,
                firstGlass = usualTime(byDay.map { it.first.at.toLocalTime() }),
                lastGlass = usualTime(byDay.map { it.second.at.toLocalTime() }),
                lifetimeMl = drinks.sumOf { it.ml.toLong() },
                drinks = drinks.size,
                daysTracked = drinks.map { it.day }.distinct().size,
            )
        }

        /**
         * The median time, counting the day from 4 AM so a 00:30 glass is late, not early.
         * Null with fewer than three days: no habit to speak of yet.
         */
        private fun usualTime(times: List<LocalTime>): LocalTime? {
            if (times.size < 3) return null
            val shifted = times.map { (it.toSecondOfDay() / 60 - DAY_STARTS_AT + MINUTES_A_DAY) % MINUTES_A_DAY }.sorted()
            val median = shifted[shifted.size / 2]
            return LocalTime.of(0, 0).plusMinutes(((median + DAY_STARTS_AT) % MINUTES_A_DAY).toLong())
        }

        private const val DAY_STARTS_AT = 4 * 60
        private const val MINUTES_A_DAY = 24 * 60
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
