package com.waterbuddy.core.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.waterbuddy.core.data.art.ArtSyncWorker
import com.waterbuddy.core.data.config.ConfigSyncWorker
import com.waterbuddy.core.data.social.AccountSyncWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/**
 * Drinks are saved locally first and uploaded in batches. Every trigger shares one unique
 * job, so a burst of logs (or an app start right after a log) becomes a single upload.
 */
@Singleton
class SyncScheduler @Inject constructor(@ApplicationContext private val context: Context) {
    private val workManager get() = WorkManager.getInstance(context)
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun requestSync(delay: Duration = AFTER_LOG_DELAY) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(online)
            .setInitialDelay(delay)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofSeconds(30))
            .build()
        workManager.enqueueUniqueWork(ONE_TIME, ExistingWorkPolicy.KEEP, request)
    }

    /** Profile and push token to the server; a short delay batches several settings changes. */
    fun requestAccountSync(delay: Duration = Duration.ofSeconds(5)) {
        workManager.enqueueUniqueWork(
            ACCOUNT,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<AccountSyncWorker>()
                .setConstraints(online)
                .setInitialDelay(delay)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofSeconds(30))
                .build(),
        )
    }

    /** Random 0-5 min delay spreads the morning rush; the periodic jobs are a backstop. */
    fun onAppStart() {
        requestAccountSync(Duration.ofSeconds(Random.nextLong(0, 30)))
        workManager.enqueueUniquePeriodicWork(
            ACCOUNT_PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<AccountSyncWorker>(Duration.ofHours(24)).setConstraints(online).build(),
        )
        requestSync(Duration.ofSeconds(Random.nextLong(0, MAX_START_JITTER_S)))
        workManager.enqueueUniquePeriodicWork(
            PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(Duration.ofHours(3)).setConstraints(online).build(),
        )
        // Flags, messages and settings from the admin panel: at every app start and every few hours.
        workManager.enqueueUniqueWork(
            CONFIG,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ConfigSyncWorker>()
                .setConstraints(online)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofSeconds(30))
                .build(),
        )
        workManager.enqueueUniquePeriodicWork(
            CONFIG_PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ConfigSyncWorker>(Duration.ofHours(4)).setConstraints(online).build(),
        )
        // New art from the admin panel: check at every app start and twice a day.
        workManager.enqueueUniqueWork(
            ART,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<ArtSyncWorker>()
                .setConstraints(online)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofSeconds(30))
                .build(),
        )
        workManager.enqueueUniquePeriodicWork(
            ART_PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ArtSyncWorker>(Duration.ofHours(12)).setConstraints(online).build(),
        )
        // Reminders that a battery saver cleared come back without opening the app. No network needed.
        workManager.enqueueUniquePeriodicWork(
            REMINDER_CHECK,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ReminderCheckWorker>(Duration.ofHours(1)).build(),
        )
    }

    private companion object {
        const val ONE_TIME = "log-sync"
        const val PERIODIC = "log-sync-periodic"
        const val ART = "art-sync"
        const val CONFIG = "config-sync"
        const val ACCOUNT = "account-sync"
        const val ACCOUNT_PERIODIC = "account-sync-periodic"
        const val CONFIG_PERIODIC = "config-sync-periodic"
        const val ART_PERIODIC = "art-sync-periodic"
        const val REMINDER_CHECK = "reminder-check"
        val AFTER_LOG_DELAY: Duration = Duration.ofMinutes(2)
        const val MAX_START_JITTER_S = 300L
    }
}
