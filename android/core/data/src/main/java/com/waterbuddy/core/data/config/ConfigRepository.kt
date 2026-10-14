package com.waterbuddy.core.data.config

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.waterbuddy.core.data.country.CountryGuess
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.network.ApiConfig
import com.waterbuddy.core.network.WaterBuddyApi
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.HttpException

/**
 * Feature flags, message packs and settings from the admin panel (GET /v1/config).
 * [config] starts with the last fetched copy (or built-in values) and updates after a
 * refresh, which runs at app start and every few hours.
 */
@Singleton
class ConfigRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val api: WaterBuddyApi,
    private val apiConfig: ApiConfig,
    private val settings: SettingsRepository,
    private val countryGuess: CountryGuess,
) {
    private val store = ConfigStore(File(context.filesDir, "remote_config.json"))
    private val mutex = Mutex()
    private val _config = MutableStateFlow(store.current())
    val config: StateFlow<RemoteConfig> = _config

    fun isOn(flag: Flag): Boolean = _config.value.isOn(flag)

    /** Throws IOException / HttpException so the worker can retry. */
    suspend fun refresh() = mutex.withLock {
        withContext(Dispatchers.IO) {
            val response = api.config(
                etag = store.etag,
                appVersion = apiConfig.appVersion,
                // The country they picked; the server prefers that (and the time zone's) over this anyway.
                country = settings.country.first() ?: countryGuess.guess(),
                language = Locale.getDefault().toLanguageTag(),
            )
            if (response.code() == 304) return@withContext
            if (!response.isSuccessful) throw HttpException(response)
            val body = response.body() ?: throw IOException("Empty config")
            _config.value = store.save(response.headers()["ETag"], body)
        }
    }

    /** After the account is deleted: start again from the built-in values. */
    fun clear() {
        store.clear()
        _config.value = RemoteConfig.DEFAULT
    }
}

@HiltWorker
class ConfigSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: ConfigRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        repository.refresh()
        Result.success()
    } catch (e: IOException) {
        Log.w("ConfigSyncWorker", "Config fetch failed, will retry: ${e.message}")
        if (runAttemptCount < 5) Result.retry() else Result.failure()
    } catch (e: HttpException) {
        Log.w("ConfigSyncWorker", "Config fetch got HTTP ${e.code()}")
        if (e.code() >= 500 && runAttemptCount < 5) Result.retry() else Result.failure()
    }
}
