package com.waterbuddy.core.data.config

import android.content.Context
import android.telephony.TelephonyManager
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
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
    @ApplicationContext private val context: Context,
    private val api: WaterBuddyApi,
    private val apiConfig: ApiConfig,
) {
    private val store = ConfigStore(File(context.filesDir, "remote_config.json"))
    private val mutex = Mutex()
    private val _config = MutableStateFlow(store.current())
    val config: StateFlow<RemoteConfig> = _config

    fun isOn(flag: Flag): Boolean = _config.value.isOn(flag)

    /** Throws IOException / HttpException so the worker can retry. */
    suspend fun refresh() = mutex.withLock {
        withContext(Dispatchers.IO) {
            val locale = Locale.getDefault()
            val response = api.config(
                etag = store.etag,
                appVersion = apiConfig.appVersion,
                country = country(locale),
                language = locale.toLanguageTag(),
            )
            if (response.code() == 304) return@withContext
            if (!response.isSuccessful) throw HttpException(response)
            val body = response.body() ?: throw IOException("Empty config")
            _config.value = store.save(response.headers()["ETag"], body)
        }
    }

    /**
     * Where the person is: the SIM's country, else the mobile network's. The language setting is
     * only a last resort, since "English (United States)" is the default on many phones far from the US.
     */
    private fun country(locale: Locale): String? {
        val phone = context.getSystemService(TelephonyManager::class.java)
        return listOfNotNull(
            runCatching { phone?.simCountryIso }.getOrNull(),
            runCatching { phone?.networkCountryIso }.getOrNull(),
            locale.country,
        ).map { it.trim().uppercase(Locale.ROOT) }.firstOrNull { it.length == 2 && it.all { c -> c in 'A'..'Z' } }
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
