package com.waterbuddy.core.data.domain

import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.repository.DrinkRepository
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.data.sync.SyncScheduler
import com.waterbuddy.core.model.DrinkLog
import com.waterbuddy.core.model.LogSource
import com.waterbuddy.core.mood.GoalCalculator
import javax.inject.Inject

/**
 * Implemented by the reminder feature. Lives here so any module that logs a drink can
 * trigger a reschedule without depending on feature:remind.
 */
interface ReminderRescheduler {
    suspend fun reschedule()

    /** Move the next reminder to [minutes] from now. */
    suspend fun snoozeFor(minutes: Long)

    /** Drop the upcoming reminder and schedule the one after it. */
    suspend fun skipNext()

    /**
     * Puts back a reminder alarm that went missing (a battery saver cleared it, say), and sets off
     * one that is long overdue. Run regularly in the background as a safety net.
     */
    suspend fun repair()
}

/** Implemented by the reminder feature: the reminder notification currently showing, if any. */
interface ReminderAlerts {
    fun dismiss()
}

/**
 * The one path for changing water logs: save locally, move the next reminder, queue a sync.
 * A drink logged anywhere answers the reminder that's showing, so its notification goes.
 */
class LogDrink @Inject constructor(
    private val drinks: DrinkRepository,
    private val settings: SettingsRepository,
    private val config: ConfigRepository,
    private val rescheduler: ReminderRescheduler,
    private val alerts: ReminderAlerts,
    private val sync: SyncScheduler,
) {
    suspend operator fun invoke(amountMl: Int, source: LogSource): DrinkLog {
        // Today's goal goes with the drink, so the day keeps it even if the goal changes later.
        val goal = settings.current()?.let { GoalCalculator.dailyGoalMl(it, config.config.value.goal) } ?: 0
        val log = drinks.add(amountMl, source, goal)
        settings.setSnoozeCount(0)
        alerts.dismiss()
        afterChange()
        return log
    }

    suspend fun remove(log: DrinkLog) {
        drinks.delete(log.id)
        afterChange()
    }

    suspend fun restore(log: DrinkLog) {
        drinks.restore(log)
        afterChange()
    }

    private suspend fun afterChange() {
        rescheduler.reschedule()
        sync.requestSync()
    }
}
