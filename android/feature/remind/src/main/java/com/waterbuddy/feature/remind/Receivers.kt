package com.waterbuddy.feature.remind

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.waterbuddy.core.data.domain.LogDrink
import com.waterbuddy.core.data.domain.ObserveTodayStatus
import com.waterbuddy.core.data.domain.PeekController
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.model.LogSource
import dagger.hilt.android.AndroidEntryPoint
import java.time.Clock
import java.time.LocalDateTime
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Runs suspend work from a receiver while keeping the process alive until it finishes. */
private fun BroadcastReceiver.launchAsync(block: suspend () -> Unit) {
    val pending = goAsync()
    CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
        try {
            block()
        } finally {
            pending.finish()
        }
    }
}

/** Fires at reminder time: posts the notification with its sound, then schedules the next one. */
@AndroidEntryPoint
class ReminderAlarmReceiver : BroadcastReceiver() {
    @Inject lateinit var sound: ReminderSoundPlayer
    @Inject lateinit var todayStatus: ObserveTodayStatus
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var notifier: ReminderNotifier
    @Inject lateinit var scheduler: ReminderScheduler
    @Inject lateinit var peek: PeekController
    @Inject lateinit var clock: Clock

    override fun onReceive(context: Context, intent: Intent) = launchAsync {
        // Without exact alarms, most alarms are steps on the way to the reminder (see ReminderScheduler).
        if (!scheduler.claimDue()) return@launchAsync
        val status = todayStatus.now() ?: return@launchAsync
        coroutineScope {
            if (status.window.isAwake(LocalDateTime.now(clock)) && status.percent < 100) {
                if (notifier.show(status, settings.snoozeCount.first())) launch { sound.playForReminder() }
                peek.onReminderDue()
            }
            scheduler.reschedule()
        }
    }
}

/** Done / Snooze / Skip from the notification, handled without opening the app. */
@AndroidEntryPoint
class NotificationActionReceiver : BroadcastReceiver() {
    @Inject lateinit var logDrink: LogDrink
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var notifier: ReminderNotifier
    @Inject lateinit var scheduler: ReminderScheduler
    @Inject lateinit var peek: PeekController
    @Inject lateinit var config: ConfigRepository
    @Inject lateinit var nudges: NudgeNotifier

    override fun onReceive(context: Context, intent: Intent) = launchAsync {
        notifier.dismiss()
        nudges.dismiss()
        peek.onReminderHandled()
        when (intent.action) {
            ACTION_DONE -> {
                val glass = settings.current()?.glassMl ?: return@launchAsync
                logDrink(glass, LogSource.NOTIFICATION) // also resets snoozes and reschedules
            }
            ACTION_SNOOZE -> {
                settings.setSnoozeCount(settings.snoozeCount.first() + 1)
                scheduler.snoozeFor(config.config.value.snoozeMinutes.toLong())
            }
            ACTION_SKIP -> scheduler.reschedule()
        }
    }

    companion object {
        const val ACTION_DONE = "com.waterbuddy.remind.DONE"
        const val ACTION_SNOOZE = "com.waterbuddy.remind.SNOOZE"
        const val ACTION_SKIP = "com.waterbuddy.remind.SKIP"
    }
}

/**
 * Alarms are cleared on reboot, app update and clock changes; put the next one back.
 * Reboots and updates also stop the peeking pet, so bring it back if it's set to always show.
 */
@AndroidEntryPoint
class RescheduleReceiver : BroadcastReceiver() {
    @Inject lateinit var scheduler: ReminderScheduler
    @Inject lateinit var peek: PeekController

    override fun onReceive(context: Context, intent: Intent) = launchAsync {
        scheduler.reschedule()
        peek.refresh()
    }
}
