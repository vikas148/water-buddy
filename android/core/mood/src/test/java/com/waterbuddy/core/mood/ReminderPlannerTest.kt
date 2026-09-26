package com.waterbuddy.core.mood

import java.time.Duration
import java.time.LocalDateTime
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderPlannerTest {
    @Test
    fun remindersAreAtLeast45MinutesApart() {
        val now = LocalDateTime.of(2026, 1, 1, 9, 0)
        val times = ReminderPlanner.nextReminders(now, now.plusHours(2), remainingMl = 2000, glassMl = 250)
        assertTrue(times.zipWithNext().all { (a, b) -> Duration.between(a, b) >= ReminderPlanner.MIN_GAP })
    }
}
