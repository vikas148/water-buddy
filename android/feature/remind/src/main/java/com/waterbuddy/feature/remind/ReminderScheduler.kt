package com.waterbuddy.feature.remind

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.waterbuddy.core.data.domain.ObserveTodayStatus
import com.waterbuddy.core.data.domain.ReminderRescheduler
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.mood.DayWindow
import com.waterbuddy.core.mood.ReminderPlanner
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps exactly one pending reminder alarm. Reminders are computed on the device only:
 * spaced evenly over the rest of the awake window, paused at night, moved after every log.
 * The chosen time is saved so the home screen can show "Next reminder at ...".
 */
@Singleton
class ReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val todayStatus: ObserveTodayStatus,
    private val settings: SettingsRepository,
    private val clock: Clock,
) : ReminderRescheduler {

    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    override suspend fun reschedule() = planFrom(LocalDateTime.now(clock))

    override suspend fun snoozeFor(minutes: Long) = scheduleAt(LocalDateTime.now(clock).plusMinutes(minutes))

    override suspend fun skipNext() {
        val now = LocalDateTime.now(clock)
        val next = settings.nextReminderAt.first()
            ?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), clock.zone) }
            ?.takeIf { it.isAfter(now) }
            ?: now
        planFrom(next.plusMinutes(1))
    }

    /** Next reminder after [from], using today's intake. */
    private suspend fun planFrom(from: LocalDateTime) {
        val status = todayStatus.now() ?: return cancel()
        val s = status.settings
        val window = status.window
        val remaining = status.goalMl - status.totalMl
        val tomorrowWake = DayWindow.of(window.wakeAt.toLocalDate().plusDays(1), s.wakeTime, s.sleepTime).wakeAt

        val next = when {
            from.isBefore(window.wakeAt) -> window.wakeAt // morning "tired" reminder
            !window.isAwake(from) || remaining <= 0 -> tomorrowWake
            else -> ReminderPlanner.nextReminders(from, window.sleepAt, remaining, s.glassMl, count = 1)
                .firstOrNull() ?: tomorrowWake
        }
        scheduleAt(next)
    }

    suspend fun cancel() {
        alarmManager.cancel(alarmIntent())
        alarmManager.cancel(stepIntent())
        settings.setNextReminderAt(null)
    }

    /**
     * An alarm went off. True when the reminder is due now (the caller shows it, then reschedules).
     * False for a step on the way to it (the next step is set here), or when another alarm already
     * handled this reminder.
     */
    suspend fun claimDue(): Boolean = mutex.withLock {
        val reminderAt = settings.nextReminderAt.first() ?: return@withLock true
        val now = clock.millis()
        if (now < reminderAt - EARLY_MS) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ReminderPlanner.approachStep(now, reminderAt), stepIntent())
            return@withLock false
        }
        if (settings.handledReminderAt.first() == reminderAt) return@withLock false
        settings.setHandledReminderAt(reminderAt)
        true
    }

    override suspend fun repair() {
        val reminderAt = settings.nextReminderAt.first() ?: return reschedule()
        val overdue = reminderAt < clock.millis() - OVERDUE_MS && settings.handledReminderAt.first() != reminderAt
        // Due long ago and never handled: the alarm was lost. Go off now (it's skipped at night).
        if (overdue) scheduleAt(LocalDateTime.now(clock).plusSeconds(1))
    }

    /** Exact alarms can be denied on Android 12+ (and are off by default from Android 14); see [scheduleAt]. */
    val canScheduleExact: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    private suspend fun scheduleAt(time: LocalDateTime) {
        val triggerAt = time.atZone(clock.zone).toInstant().toEpochMilli()
        // Saved first: an alarm going off compares the time with it.
        settings.setNextReminderAt(triggerAt)
        if (canScheduleExact) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, alarmIntent())
            alarmManager.cancel(stepIntent())
        } else {
            // A plain inexact alarm may come up to 3/4 of its wait late: hours, for tomorrow morning's.
            // A 10-minute window keeps it on time while the phone is in use (and right on unlock), and
            // steps on the way, which also go off while the phone sleeps, bring it within minutes.
            alarmManager.setWindow(AlarmManager.RTC_WAKEUP, triggerAt, WINDOW_MS, alarmIntent())
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ReminderPlanner.approachStep(clock.millis(), triggerAt), stepIntent())
        }
    }

    private fun alarmIntent(): PendingIntent = intent(REQUEST_ALARM)

    /** A step on the way to the reminder, when exact alarms aren't allowed. */
    private fun stepIntent(): PendingIntent = intent(REQUEST_STEP)

    private fun intent(request: Int): PendingIntent = PendingIntent.getBroadcast(
        context,
        request,
        Intent(context, ReminderAlarmReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private val mutex = Mutex()

    private companion object {
        const val REQUEST_ALARM = 1001
        const val REQUEST_STEP = 1002
        /** An alarm this close before the reminder counts as the reminder. */
        const val EARLY_MS = 60_000L
        /** The shortest window Android allows (API 31+). */
        const val WINDOW_MS = 10 * 60_000L
        const val OVERDUE_MS = 20 * 60_000L
    }
}
