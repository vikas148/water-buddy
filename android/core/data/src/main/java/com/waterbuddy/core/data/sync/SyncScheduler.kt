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

    /** Random 0-5 min delay spreads the morning rush; the periodic job is a backstop. */
    fun onAppStart() {
        requestSync(Duration.ofSeconds(Random.nextLong(0, MAX_START_JITTER_S)))
        workManager.enqueueUniquePeriodicWork(
            PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(Duration.ofHours(3)).setConstraints(online).build(),
        )
    }

    private companion object {
        const val ONE_TIME = "log-sync"
        const val PERIODIC = "log-sync-periodic"
        val AFTER_LOG_DELAY: Duration = Duration.ofMinutes(2)
        const val MAX_START_JITTER_S = 300L
    }
}
