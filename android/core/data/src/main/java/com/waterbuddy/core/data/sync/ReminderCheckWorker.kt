package com.waterbuddy.core.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.waterbuddy.core.data.domain.ReminderRescheduler
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Every hour, a safety net for reminders: some battery savers clear an app's alarms, and then nothing
 * would go off until the app is opened again. Puts the alarm back, and sets off one that's overdue.
 */
@HiltWorker
class ReminderCheckWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val reminders: ReminderRescheduler,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        reminders.repair()
        return Result.success()
    }
}
