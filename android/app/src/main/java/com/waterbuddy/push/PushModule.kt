package com.waterbuddy.push

import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.firebase.messaging.FirebaseMessaging
import com.waterbuddy.core.data.social.PushTokenProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** This phone's FCM token, or null when Play services can't give one (no push, nothing breaks). */
class FirebasePushTokenProvider @Inject constructor() : PushTokenProvider {
    override suspend fun token(): String? = withContext(Dispatchers.IO) {
        try {
            Tasks.await(FirebaseMessaging.getInstance().token, 20, TimeUnit.SECONDS)
        } catch (e: Exception) {
            Log.w("PushToken", "No FCM token: ${e.message}")
            null
        }
    }

    override suspend fun reset() {
        withContext(Dispatchers.IO) {
            runCatching { Tasks.await(FirebaseMessaging.getInstance().deleteToken(), 20, TimeUnit.SECONDS) }
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class PushModule {
    @Binds
    abstract fun pushTokens(impl: FirebasePushTokenProvider): PushTokenProvider
}
