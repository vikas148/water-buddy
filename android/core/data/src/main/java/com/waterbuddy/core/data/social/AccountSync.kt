package com.waterbuddy.core.data.social

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.mood.GoalCalculator
import com.waterbuddy.core.network.ApiConfig
import com.waterbuddy.core.network.AuthSession
import com.waterbuddy.core.network.DeviceDto
import com.waterbuddy.core.network.ProfileDto
import com.waterbuddy.core.network.WaterBuddyApi
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import retrofit2.HttpException

/** Implemented by the app with Firebase Cloud Messaging; null when push isn't available. */
interface PushTokenProvider {
    suspend fun token(): String?
}

/**
 * Keeps the server's copy of the profile (name, goal, day times, time zone) and this phone's
 * push token up to date. Friends' progress, quiet hours for nudges and the Droplet goal bonus
 * all depend on them. Only sends what changed since last time.
 */
@Singleton
class AccountSync @Inject constructor(
    private val api: WaterBuddyApi,
    private val settings: SettingsRepository,
    private val config: ConfigRepository,
    private val apiConfig: ApiConfig,
    private val push: PushTokenProvider,
    private val session: AuthSession,
) {
    private val json = Json { encodeDefaults = false }

    suspend fun syncProfile() {
        val s = settings.current() ?: return
        val profile = ProfileDto(
            name = settings.displayName.first(),
            tz = ZoneId.systemDefault().id,
            goalMl = GoalCalculator.dailyGoalMl(s, config.config.value.goal),
            wakeTime = s.wakeTime.toString(),
            sleepTime = s.sleepTime.toString(),
            weightKg = s.weightKg,
            activity = s.activity.name,
            overlayMode = s.overlayMode.name,
        )
        val encoded = json.encodeToString(ProfileDto.serializer(), profile)
        if (settings.sentProfile.first() == encoded) return
        api.updateProfile(profile)
        settings.setSentProfile(encoded)
    }

    /**
     * Sent again when the token, the app version or the account changes (a new anonymous account after
     * a sign-out has no phone on the server yet), and once a week in case the server forgot this phone.
     */
    suspend fun syncPushToken() {
        val token = push.token() ?: return
        val week = LocalDate.now().toEpochDay() / 7
        val key = "${session.uid}|$token|${apiConfig.appVersion}|$week"
        if (settings.sentPushToken.first() == key) return
        api.registerDevice(DeviceDto(token, apiConfig.appVersion.toString(), "Android ${Build.VERSION.RELEASE}"))
        settings.setSentPushToken(key)
    }
}

/** Runs at app start, daily, and after settings change. */
@HiltWorker
class AccountSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val account: AccountSync,
    private val collection: CollectionRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        account.syncProfile()
        account.syncPushToken()
        // Keeps the active buddy and Droplets fresh for every screen.
        collection.refresh()
        Result.success()
    } catch (e: IOException) {
        Log.w("AccountSyncWorker", "Will retry: ${e.message}")
        if (runAttemptCount < 5) Result.retry() else Result.failure()
    } catch (e: HttpException) {
        Log.w("AccountSyncWorker", "HTTP ${e.code()}")
        if (e.code() >= 500 && runAttemptCount < 5) Result.retry() else Result.failure()
    }
}
