package com.waterbuddy.feature.remind

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Handles Done (250 ml) / Snooze / Skip: writes to Room, updates pet state and reschedules without opening the app. */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // TODO
    }
}
