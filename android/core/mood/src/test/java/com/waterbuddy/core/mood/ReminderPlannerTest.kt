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

    /**
     * Tomorrow 7 AM's reminder, set at 10:15 PM without exact alarms. Android may deliver each alarm
     * anywhere up to 3/4 of its wait late; whatever it does, every step on the way comes before the
     * reminder and the reminder is never more than about 11 minutes late (instead of up to 6.5 hours).
     */
    @Test
    fun stepsBringAnInexactMorningReminderInOnTime() {
        val minute = 60_000L
        val reminder = 8 * 60 * minute + 45 * minute // 8 h 45 min after "now" (0)
        for (lateness in listOf(0.0, 0.3, 0.75)) {
            var now = 0L
            var steps = 0
            while (true) {
                val at = ReminderPlanner.approachStep(now, reminder)
                val firesAt = at + ((at - now) * lateness).toLong()
                steps++
                if (at == reminder) {
                    assertTrue("lateness $lateness: ${(firesAt - reminder) / minute} min late", firesAt - reminder <= 12 * minute)
                    break
                }
                assertTrue("a step on the way must come before the reminder", firesAt < reminder)
                now = firesAt
            }
            assertTrue("$steps steps", steps in 2..20)
        }
        // Close by, it's the reminder itself.
        assertTrue(ReminderPlanner.approachStep(0, 10 * minute) == 10 * minute)
    }
}
