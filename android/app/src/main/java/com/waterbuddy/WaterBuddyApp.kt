package com.waterbuddy

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.waterbuddy.core.data.sync.SyncScheduler
import com.waterbuddy.feature.pet.initRive
import com.waterbuddy.feature.remind.ReminderNotifier
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class WaterBuddyApp : Application(), Configuration.Provider {
    @Inject lateinit var notifier: ReminderNotifier
    @Inject lateinit var syncScheduler: SyncScheduler
    @Inject lateinit var workerFactory: HiltWorkerFactory

    // WorkManager's default initializer is removed in the manifest so workers get Hilt injection.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        initRive(this)
        notifier.ensureChannel()
        syncScheduler.onAppStart()
    }
}
