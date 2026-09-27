package com.waterbuddy.feature.overlay

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.config.Flag
import com.waterbuddy.core.data.domain.PeekController
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.model.OverlayMode
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OverlayPeekController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val config: ConfigRepository,
) : PeekController {

    override suspend fun onReminderDue() {
        if (mode() != OverlayMode.OFF) send(PeekOverlayService.ACTION_ALERT, startIfStopped = true)
    }

    override fun onReminderHandled() {
        if (PeekOverlayService.isRunning) send(PeekOverlayService.ACTION_HANDLED, startIfStopped = false)
    }

    override suspend fun refresh() {
        val wanted = mode() == OverlayMode.ALWAYS_PEEK
        if (wanted || PeekOverlayService.isRunning) send(PeekOverlayService.ACTION_REFRESH, startIfStopped = wanted)
    }

    /** Off when the admin panel has turned the feature off, whatever the user chose. */
    private suspend fun mode() =
        if (!config.isOn(Flag.PEEK_OVERLAY)) OverlayMode.OFF else settings.current()?.overlayMode ?: OverlayMode.OFF

    private fun send(action: String, startIfStopped: Boolean) {
        if (!Settings.canDrawOverlays(context)) return
        val intent = Intent(context, PeekOverlayService::class.java).setAction(action)
        try {
            // A running foreground service can take plain start commands; starting one needs startForegroundService.
            if (PeekOverlayService.isRunning) context.startService(intent)
            else if (startIfStopped) ContextCompat.startForegroundService(context, intent)
        } catch (e: IllegalStateException) {
            // Background start not allowed right now (Android 12+). The pet is optional, so skip it.
            Log.w("PeekController", "Couldn't start the peeking pet: ${e.message}")
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class OverlayModule {
    @Binds
    abstract fun peekController(impl: OverlayPeekController): PeekController
}
