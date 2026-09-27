package com.waterbuddy.core.data.art

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.config.Flag
import com.waterbuddy.core.network.ApiConfig
import com.waterbuddy.core.network.ArtApi
import com.waterbuddy.core.network.PUBLIC
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.HttpException

/**
 * Artwork published from the admin panel. [art] starts with whatever was downloaded before
 * (works offline) and switches to a new set only once every file of it is downloaded and
 * verified. Anything missing falls back to the art built into the app.
 */
@Singleton
class ArtRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val api: ArtApi,
    @Named(PUBLIC) private val http: OkHttpClient,
    private val config: ApiConfig,
) {
    private val store = ArtStore(File(context.filesDir, "art"))
    private val mutex = Mutex()
    private val _art = MutableStateFlow(store.localArt())
    val art: StateFlow<LocalArt> = _art

    /** Returns true if the art changed. Throws IOException / HttpException so callers can retry. */
    suspend fun sync(): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            val current = store.load()
            val response = api.manifest(current.etag)
            if (response.code() == 304) return@withContext false
            if (!response.isSuccessful) throw HttpException(response)
            val manifest = response.body() ?: throw IOException("Empty art manifest")

            val wanted = manifest.assets.filter { (slot, a) -> slot in ArtSlots.ALL && a.size in 1..MAX_BYTES }
            val next = wanted.mapValues { (_, a) -> StoredAsset(a.sha256.lowercase(), extFor(a.contentType)) }
            for ((slot, dto) in wanted) {
                val asset = next.getValue(slot)
                if (store.has(asset)) continue
                val url = resolve(dto.url)
                http.newCall(Request.Builder().url(url).build()).execute().use { res ->
                    if (!res.isSuccessful) throw IOException("HTTP ${res.code} for $slot")
                    val body = res.body ?: throw IOException("Empty body for $slot")
                    body.byteStream().use { store.save(asset, it, dto.size) }
                }
            }
            val state = StoredArt(response.headers()["ETag"], manifest.version, next)
            store.commit(state)
            _art.value = store.localArt(state)
            Log.i(TAG, "Art ${manifest.version}: ${next.keys.sorted()}")
            true
        }
    }

    /** The API returns relative URLs unless a CDN is configured. */
    private fun resolve(url: String): String =
        if (url.startsWith("http://") || url.startsWith("https://")) url else config.baseUrl.toHttpUrl().resolve(url)!!.toString()

    private fun extFor(contentType: String) = when (contentType) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        else -> "riv"
    }

    private companion object {
        const val TAG = "ArtRepository"
        const val MAX_BYTES = 8L * 1024 * 1024
    }
}

@HiltWorker
class ArtSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: ArtRepository,
    private val config: ConfigRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        // Paused from the admin panel: keep the art already downloaded.
        if (config.isOn(Flag.ART_UPDATES)) repository.sync()
        Result.success()
    } catch (e: IOException) {
        Log.w("ArtSyncWorker", "Art sync failed, will retry: ${e.message}")
        if (runAttemptCount < 5) Result.retry() else Result.failure()
    } catch (e: HttpException) {
        Log.w("ArtSyncWorker", "Art sync got HTTP ${e.code()}")
        if (e.code() >= 500 && runAttemptCount < 5) Result.retry() else Result.failure()
    }
}
