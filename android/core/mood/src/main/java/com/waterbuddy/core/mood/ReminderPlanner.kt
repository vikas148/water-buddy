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

    /** A step this close to the reminder goes off at the reminder itself. */
    val NEAR: Duration = Duration.ofMinutes(15)

    /**
     * Without exact alarms, Android may deliver an alarm up to 3/4 of its wait late: hours, for
     * tomorrow morning's reminder. So a step on the way wakes up halfway there, then halfway again.
     * Even 3/4 late, a halfway step comes before the reminder (1/2 x 1.75 < 1), and the last step,
     * at most [NEAR] away, lands within about 11 minutes of it.
     */
    fun approachStep(nowMs: Long, reminderMs: Long): Long {
        val wait = reminderMs - nowMs
        return if (wait <= NEAR.toMillis()) reminderMs else nowMs + wait / 2
    }
}
