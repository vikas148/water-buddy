package com.waterbuddy.core.mood

import java.time.Duration
import java.time.LocalDateTime

/**
 * Spaces reminders evenly across the remaining awake time, at least [MIN_GAP] apart.
 * Pure function: the Android layer schedules the returned times with AlarmManager.
 */
object ReminderPlanner {
    val MIN_GAP: Duration = Duration.ofMinutes(45)

    fun nextReminders(
        now: LocalDateTime,
        sleepAt: LocalDateTime,
        remainingMl: Int,
        glassMl: Int,
        count: Int = 2,
    ): List<LocalDateTime> {
        if (remainingMl <= 0 || !now.isBefore(sleepAt)) return emptyList()
        val glassesLeft = (remainingMl + glassMl - 1) / glassMl
        val awake = Duration.between(now, sleepAt)
        val gap = maxOf(awake.dividedBy(glassesLeft.toLong() + 1), MIN_GAP)
        return generateSequence(now.plus(gap)) { it.plus(gap) }
            .takeWhile { it.isBefore(sleepAt) }
            .take(count)
            .toList()
    }
}
