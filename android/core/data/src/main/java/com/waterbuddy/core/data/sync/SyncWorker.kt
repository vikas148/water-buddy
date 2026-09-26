package com.waterbuddy.core.data.sync

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.waterbuddy.core.data.db.DrinkLogDao
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.network.SessionRequest
import com.waterbuddy.core.network.WaterBuddyApi
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.IOException
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import retrofit2.HttpException

@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val dao: DrinkLogDao,
    private val syncer: LogSyncer,
    private val api: WaterBuddyApi,
    private val settings: SettingsRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // Nothing queued: don't sign in or wake the radio just to send an empty batch.
        if (dao.unsyncedCount() == 0) return Result.success()
        return try {
            registerTimeZone()
            syncer.syncAll()
            Result.success()
        } catch (e: IOException) {
            Log.w(TAG, "Sync failed (attempt ${runAttemptCount + 1}), will retry: ${e.message}")
            retryOrGiveUp()
        } catch (e: HttpException) {
            Log.w(TAG, "Sync got HTTP ${e.code()}")
            if (e.code() == 401 || e.code() == 408 || e.code() == 429 || e.code() >= 500) retryOrGiveUp() else Result.failure()
        }
    }

    /** The server closes days and schedules campaigns per time zone; tell it when ours changes. */
    private suspend fun registerTimeZone() {
        val tz = ZoneId.systemDefault().id
        if (settings.registeredTimeZone.first() == tz) return
        api.createSession(SessionRequest(tz))
        settings.setRegisteredTimeZone(tz)
    }

    // Giving up is safe: rows stay queued and the next log or app start enqueues a new sync.
    private fun retryOrGiveUp() = if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()

    private companion object {
        const val MAX_ATTEMPTS = 8
        const val TAG = "SyncWorker"
    }
}
