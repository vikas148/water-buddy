package com.waterbuddy.core.data.domain

import com.waterbuddy.core.data.repository.DrinkRepository
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.model.DrinkLog
import com.waterbuddy.core.model.LogSource
import javax.inject.Inject

/**
 * Implemented by the reminder feature. Lives here so any module that logs a drink can
 * trigger a reschedule without depending on feature:remind.
 */
interface ReminderRescheduler {
    suspend fun reschedule()
}

/** The one path for logging water: save locally, reset snoozes, move the next reminder. */
class LogDrink @Inject constructor(
    private val drinks: DrinkRepository,
    private val settings: SettingsRepository,
    private val rescheduler: ReminderRescheduler,
) {
    suspend operator fun invoke(amountMl: Int, source: LogSource): DrinkLog {
        val log = drinks.add(amountMl, source)
        settings.setSnoozeCount(0)
        rescheduler.reschedule()
        return log
    }

    suspend fun remove(log: DrinkLog) {
        drinks.delete(log.id)
        rescheduler.reschedule()
    }

    suspend fun restore(log: DrinkLog) {
        drinks.restore(log)
        rescheduler.reschedule()
    }
}
