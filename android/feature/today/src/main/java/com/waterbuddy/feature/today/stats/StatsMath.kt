package com.waterbuddy.feature.today.stats

import com.waterbuddy.core.model.DayTotal
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

enum class Range(val label: String) { DAY("Day"), WEEK("Week"), MONTH("Month"), YEAR("Year") }

/** Free users look back this many days (today included); Premium sees the whole year the app keeps. */
const val FREE_HISTORY_DAYS = 30L
const val PREMIUM_HISTORY_DAYS = 366L

/** The days one page of the Stats screen covers: a day, a calendar week or month, or the last 12 months. */
data class Period(val range: Range, val start: LocalDate, val end: LocalDate) {
    val length: Int get() = ChronoUnit.DAYS.between(start, end).toInt() + 1
    operator fun contains(date: LocalDate) = !date.isBefore(start) && !date.isAfter(end)

    companion object {
        fun containing(range: Range, date: LocalDate, locale: Locale = Locale.getDefault()): Period = when (range) {
            Range.DAY -> Period(range, date, date)
            Range.WEEK -> {
                val start = date.with(TemporalAdjusters.previousOrSame(WeekFields.of(locale).firstDayOfWeek))
                Period(range, start, start.plusDays(6))
            }
            Range.MONTH -> Period(range, date.withDayOfMonth(1), date.withDayOfMonth(date.lengthOfMonth()))
            Range.YEAR -> YearMonth.from(date).let { Period(range, it.minusMonths(11).atDay(1), it.atEndOfMonth()) }
        }
    }

    /** The page before: shifted by one day, week, month or year, keeping the same kind of page. */
    fun previous(): Period = shift(-1)
    fun next(): Period = shift(1)

    private fun shift(by: Long): Period = when (range) {
        Range.DAY -> Period(range, start.plusDays(by), end.plusDays(by))
        Range.WEEK -> Period(range, start.plusWeeks(by), end.plusWeeks(by))
        Range.MONTH -> start.plusMonths(by).let { Period(range, it, it.withDayOfMonth(it.lengthOfMonth())) }
        Range.YEAR -> Period(range, start.plusYears(by), YearMonth.from(end).plusYears(by).atEndOfMonth())
    }
}

/** Whether the page before [period] can be shown, or is only for Premium. */
enum class Back { OPEN, PREMIUM, NONE }

fun backFrom(period: Period, today: LocalDate, firstDay: LocalDate?, premium: Boolean): Back {
    if (period.range == Range.YEAR) return Back.NONE
    val previous = period.previous()
    // Nothing logged before this page: nothing to see further back.
    if (previous.end.isBefore(firstDay ?: today)) return Back.NONE
    val limit = today.minusDays((if (premium) PREMIUM_HISTORY_DAYS else FREE_HISTORY_DAYS) - 1)
    return when {
        !previous.end.isBefore(limit) -> Back.OPEN
        premium -> Back.NONE
        else -> Back.PREMIUM
    }
}

fun canGoForward(period: Period, today: LocalDate) = period.range != Range.YEAR && period.end.isBefore(today)

/** Totals for the days of a page that have happened (future days of this week or month don't count). */
data class PeriodSummary(
    val totalMl: Int,
    /** Average over the days something was logged. */
    val averageMl: Int,
    val goalDays: Int,
    /** Days of the page up to today. */
    val days: Int,
    val bestDay: DayTotal?,
) {
    companion object {
        fun of(days: List<DayTotal>): PeriodSummary {
            val logged = days.filter { it.totalMl > 0 }
            return PeriodSummary(
                totalMl = days.sumOf { it.totalMl },
                averageMl = if (logged.isEmpty()) 0 else logged.sumOf { it.totalMl } / logged.size,
                goalDays = days.count { it.met },
                days = days.size,
                bestDay = logged.maxByOrNull { it.totalMl },
            )
        }
    }
}

/** The streak and what today needs to keep it going. */
data class StreakStatus(val current: Int, val best: Int, val todayMl: Int, val todayGoalMl: Int) {
    val todayMet: Boolean get() = todayGoalMl > 0 && todayMl >= todayGoalMl
    val toGoMl: Int get() = (todayGoalMl - todayMl).coerceAtLeast(0)

    /** Says why the number is what it is: a streak counts days the goal was reached, in a row. */
    val message: String
        get() = when {
            todayMet && current > 1 -> "Goal reached today. That's $current days in a row!"
            todayMet -> "Goal reached today. Your streak has started!"
            current > 0 -> "${liters(toGoMl)} more today makes it ${current + 1} days in a row."
            else -> "Reach your goal of ${liters(todayGoalMl)} today to start a streak."
        }
}

/** "2 L", "1.8 L", "250 ml". */
internal fun liters(ml: Int): String = when {
    ml < 1000 -> "$ml ml"
    ml % 1000 == 0 -> "${ml / 1000} L"
    else -> String.format(Locale.getDefault(), "%.1f L", ml / 1000.0)
}
