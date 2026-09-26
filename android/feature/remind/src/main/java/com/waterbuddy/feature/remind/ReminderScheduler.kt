package com.waterbuddy.feature.remind

/** Schedules the next 1-2 reminders with AlarmManager.setExactAndAllowWhileIdle (inexact fallback if exact alarms are denied). Reschedule after every log, snooze or boot. */
class ReminderScheduler
