package com.waterbuddy

import android.app.Application
import com.waterbuddy.feature.remind.ReminderNotifier
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class WaterBuddyApp : Application() {
    @Inject lateinit var notifier: ReminderNotifier

    override fun onCreate() {
        super.onCreate()
        notifier.ensureChannel()
    }
}
