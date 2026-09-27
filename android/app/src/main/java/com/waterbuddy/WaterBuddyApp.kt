package com.waterbuddy

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.data.sync.SyncScheduler
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import com.waterbuddy.feature.pet.initRive
import com.waterbuddy.feature.remind.ReminderNotifier
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class WaterBuddyApp : Application(), Configuration.Provider {
    @Inject lateinit var notifier: ReminderNotifier
    @Inject lateinit var syncScheduler: SyncScheduler
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var settings: SettingsRepository

    // WorkManager's default initializer is removed in the manifest so workers get Hilt injection.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        initRive(this)
        notifier.ensureChannel()
        syncScheduler.onAppStart()
        // Friends see the name and goal, and nudges respect sleep times: send changes along.
        ProcessLifecycleOwner.get().lifecycleScope.launch {
            settings.settings.drop(1).collect { syncScheduler.requestAccountSync() }
        }
    }
}
