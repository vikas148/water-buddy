package com.waterbuddy.core.mood

import com.waterbuddy.core.model.TimeOfDay
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The awake window for one "hydration day". A sleep time at or before the wake time
 * (e.g. wake 07:00, sleep 00:30) means sleep falls on the next calendar day.
 */
data class DayWindow(val wakeAt: LocalDateTime, val sleepAt: LocalDateTime) {

    val awake: Duration get() = Duration.between(wakeAt, sleepAt)
    private val halfNight: Duration get() = Duration.ofDays(1).minus(awake).dividedBy(2)

    /** Drinks logged in [dayStart, dayEnd) count toward this day. */
    val dayStart: LocalDateTime get() = wakeAt.minus(halfNight)
    val dayEnd: LocalDateTime get() = sleepAt.plus(halfNight)

    fun isAwake(now: LocalDateTime): Boolean = !now.isBefore(wakeAt) && now.isBefore(sleepAt)

    /** Fraction of the awake window already passed, clamped to 0..1. */
    fun elapsedFraction(now: LocalDateTime): Double = when {
        now.isBefore(wakeAt) -> 0.0
        !now.isBefore(sleepAt) -> 1.0
        else -> Duration.between(wakeAt, now).toMinutes().toDouble() / awake.toMinutes().coerceAtLeast(1)
    }

    fun timeOfDay(now: LocalDateTime): TimeOfDay {
        if (!isAwake(now)) return TimeOfDay.NIGHT
        val sinceWake = Duration.between(wakeAt, now)
        val clock = now.toLocalTime()
        return when {
            sinceWake < Duration.ofMinutes(90) -> TimeOfDay.WAKE_UP
            clock.isBefore(LocalTime.of(12, 30)) -> TimeOfDay.MORNING
            clock.isBefore(LocalTime.of(15, 0)) -> TimeOfDay.AFTER_LUNCH
            clock.isBefore(LocalTime.of(18, 0)) -> TimeOfDay.AFTERNOON
            else -> TimeOfDay.EVENING
        }
    }

    companion object {
        fun of(date: LocalDate, wake: LocalTime, sleep: LocalTime): DayWindow {
            val wakeAt = date.atTime(wake)
            val sleepDate = if (sleep.isAfter(wake)) date else date.plusDays(1)
            return DayWindow(wakeAt, sleepDate.atTime(sleep))
        }

        /**
         * The hydration day [now] belongs to. Days switch in the middle of the night, so a
         * 6 AM glass counts toward today and an 11:30 PM glass toward the day you are still in.
         */
        fun containing(now: LocalDateTime, wake: LocalTime, sleep: LocalTime): DayWindow {
            val date = now.toLocalDate()
            return listOf(date.minusDays(1), date, date.plusDays(1))
                .map { of(it, wake, sleep) }
                .first { !now.isBefore(it.dayStart) && now.isBefore(it.dayEnd) }
        }

        /** The next wake-up at or after [now]. */
        fun nextWake(now: LocalDateTime, wake: LocalTime): LocalDateTime {
            val today = now.toLocalDate().atTime(wake)
            return if (today.isAfter(now)) today else today.plusDays(1)
        }
    }
}

object Hydration {
    /** Behind if intake trails the evenly paced target by more than one glass. */
    fun isBehindSchedule(window: DayWindow, now: LocalDateTime, totalMl: Int, goalMl: Int, glassMl: Int): Boolean {
        val expected = goalMl * window.elapsedFraction(now)
        return totalMl + glassMl < expected
    }

    fun percent(totalMl: Int, goalMl: Int): Int =
        if (goalMl <= 0) 0 else (totalMl * 100 / goalMl)
}
