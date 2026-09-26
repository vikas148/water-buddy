package com.waterbuddy.core.data.domain

import com.waterbuddy.core.data.repository.DrinkRepository
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.data.sync.SyncScheduler
import com.waterbuddy.core.model.DrinkLog
import com.waterbuddy.core.model.LogSource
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
}

/** The one path for changing water logs: save locally, move the next reminder, queue a sync. */
class LogDrink @Inject constructor(
    private val drinks: DrinkRepository,
    private val settings: SettingsRepository,
    private val rescheduler: ReminderRescheduler,
    private val sync: SyncScheduler,
) {
    suspend operator fun invoke(amountMl: Int, source: LogSource): DrinkLog {
        val log = drinks.add(amountMl, source)
        settings.setSnoozeCount(0)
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
