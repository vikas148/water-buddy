package com.waterbuddy.feature.remind

import android.app.NotificationManager
import android.content.ContentResolver
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.data.sound.CustomSoundStore
import com.waterbuddy.core.data.sound.ReminderSound
import com.waterbuddy.core.data.sound.ReminderSound.Tone
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Plays the reminder sound: Water Buddy's chime or drops, the phone's notification sound, or the
 * person's own file. "Loud" plays it at the alarm volume, which phones usually keep high, so a quiet
 * notification volume doesn't hide it. Music ducks while it plays.
 */
@Singleton
class ReminderSoundPlayer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val custom: CustomSoundStore,
) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    /**
     * For a reminder that was just shown. Stays quiet when the phone is on silent or vibrate, or in
     * Do Not Disturb: a water reminder never rings through those, loud or not.
     */
    suspend fun playForReminder() {
        val s = settings.reminderSound.first()
        if (s.tone == Tone.SILENT || audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val filter = notifications.currentInterruptionFilter
        if (filter != NotificationManager.INTERRUPTION_FILTER_ALL && filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN) return
        play(s)
    }

    /** "Test" in the settings: plays [s] whatever the phone's mode, so people can hear their pick. */
    suspend fun play(s: ReminderSound) {
        if (s.tone == Tone.SILENT) return
        withContext(Dispatchers.Main) {
            // A file that can't be played (deleted, unsupported) falls back to the chime.
            if (!playOnce(s, source(s.tone)) && s.tone != Tone.CHIME) playOnce(s, raw(R.raw.reminder_chime))
        }
    }

    private fun source(tone: Tone): Uri = when (tone) {
        Tone.DROPS -> raw(R.raw.reminder_drops)
        Tone.PHONE -> RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_NOTIFICATION) ?: Settings.System.DEFAULT_NOTIFICATION_URI
        Tone.CUSTOM -> custom.file.takeIf { it.isFile }?.let(Uri::fromFile) ?: raw(R.raw.reminder_chime)
        Tone.CHIME, Tone.SILENT -> raw(R.raw.reminder_chime)
    }

    private fun raw(id: Int): Uri = Uri.Builder()
        .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
        .authority(context.packageName)
        .appendPath(id.toString())
        .build()

    /** Plays [uri] once, for at most [MAX_MS] (a long song fades out). False if it couldn't play. */
    private suspend fun playOnce(s: ReminderSound, uri: Uri): Boolean {
        val attributes = AudioAttributes.Builder()
            .setUsage(if (s.loud) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attributes).build()
        // Perceived loudness follows the square of the slider better than the slider itself.
        val gain = (s.volume.coerceIn(10, 100) / 100f).let { it * it }
        val player = MediaPlayer()
        audio.requestAudioFocus(focus)
        try {
            player.setAudioAttributes(attributes)
            if (uri.scheme == ContentResolver.SCHEME_FILE) player.setDataSource(uri.path) else player.setDataSource(context, uri)
            player.setVolume(gain, gain)
            val finished = withTimeoutOrNull(MAX_MS - FADE_MS) {
                suspendCancellableCoroutine { done ->
                    player.setOnPreparedListener { it.start() }
                    player.setOnCompletionListener { if (done.isActive) done.resume(true) }
                    player.setOnErrorListener { _, what, extra ->
                        Log.w(TAG, "Can't play the reminder sound ($what, $extra)")
                        if (done.isActive) done.resume(false)
                        true
                    }
                    player.prepareAsync()
                }
            }
            if (finished == null && player.isPlaying) {
                // Still going (a long file): fade out rather than cut off.
                for (step in FADE_STEPS - 1 downTo 0) {
                    val v = gain * step / FADE_STEPS
                    player.setVolume(v, v)
                    delay(FADE_MS / FADE_STEPS)
                }
                return true
            }
            return finished == true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Can't play the reminder sound", e)
            return false
        } finally {
            runCatching { player.stop() }
            player.release()
            audio.abandonAudioFocusRequest(focus)
        }
    }

    private companion object {
        const val TAG = "ReminderSound"
        /** The reminder's broadcast has about 10 s to finish, so sounds are kept shorter than that. */
        const val MAX_MS = 7_000L
        const val FADE_MS = 600L
        const val FADE_STEPS = 6
    }
}
