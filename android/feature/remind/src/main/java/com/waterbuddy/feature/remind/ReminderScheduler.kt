package com.waterbuddy.feature.remind

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.waterbuddy.core.data.domain.ObserveTodayStatus
import com.waterbuddy.core.data.domain.ReminderRescheduler
import com.waterbuddy.core.mood.DayWindow
import com.waterbuddy.core.mood.ReminderPlanner
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Clock
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps exactly one pending reminder alarm. Reminders are computed on the device only:
 * spaced evenly over the rest of the awake window, paused at night, moved after every log.
 */
@Singleton
class ReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val todayStatus: ObserveTodayStatus,
    private val clock: Clock,
) : ReminderRescheduler {

    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    override suspend fun reschedule() {
        val status = todayStatus.now() ?: return cancel()
        val now = LocalDateTime.now(clock)
        val s = status.settings
        val window = status.window
        val remaining = status.goalMl - status.totalMl

        val tomorrowWake = DayWindow.of(window.wakeAt.toLocalDate().plusDays(1), s.wakeTime, s.sleepTime).wakeAt

        val next = when {
            now.isBefore(window.wakeAt) -> window.wakeAt // morning "tired" reminder
            !window.isAwake(now) || remaining <= 0 -> tomorrowWake
            else -> ReminderPlanner.nextReminders(now, window.sleepAt, remaining, s.glassMl, count = 1)
                .firstOrNull() ?: tomorrowWake
        }
        scheduleAt(next)
    }

    fun snooze() = scheduleAt(LocalDateTime.now(clock).plusMinutes(SNOOZE_MINUTES))

    fun cancel() = alarmManager.cancel(alarmIntent())

    /** Exact alarms can be denied on Android 12+; fall back to inexact rather than failing. */
    val canScheduleExact: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    private fun scheduleAt(time: LocalDateTime) {
        val triggerAt = time.atZone(clock.zone).toInstant().toEpochMilli()
        val pi = alarmIntent()
        if (canScheduleExact) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }

    private fun alarmIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_ALARM,
        Intent(context, ReminderAlarmReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val SNOOZE_MINUTES = 20L
        private const val REQUEST_ALARM = 1001
    }
}
