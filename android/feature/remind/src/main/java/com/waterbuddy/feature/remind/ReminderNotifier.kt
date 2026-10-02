package com.waterbuddy.feature.remind

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.waterbuddy.core.data.domain.ReminderAlerts
import com.waterbuddy.core.data.config.Flag
import com.waterbuddy.core.data.domain.TodayStatus
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.waterbuddy.core.data.art.ArtRepository
import com.waterbuddy.core.data.art.ArtSlots
import com.waterbuddy.core.data.social.CollectionRepository
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.core.model.Mood
import kotlinx.coroutines.flow.first
import com.waterbuddy.core.mood.MessagePacks
import com.waterbuddy.feature.pet.petBitmap
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReminderNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val art: ArtRepository,
    private val collection: CollectionRepository,
) : ReminderAlerts {
    private val manager = NotificationManagerCompat.from(context)

    /**
     * The channel itself makes no sound (it vibrates): [ReminderSoundPlayer] plays the reminder sound,
     * which can be louder than notifications and can be the person's own.
     */
    fun ensureChannel() {
        val system = context.getSystemService(NotificationManager::class.java)
        system.deleteNotificationChannel(OLD_CHANNEL_ID)
        val channel = NotificationChannel(CHANNEL_ID, "Water reminders", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Your pet reminding you to drink water. Choose the sound in the app: Settings, Reminders."
            setSound(null, null)
            enableVibration(true)
        }
        system.createNotificationChannel(channel)
    }

    /** Whether reminders can be seen at all (notifications on, channel not switched off). */
    private fun canShow(): Boolean =
        manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE

    /** Posts the reminder with Done / Snooze / Skip actions that work without opening the app. True if it was shown. */
    suspend fun show(status: TodayStatus, snoozes: Int): Boolean {
        ensureChannel()
        if (!canShow()) return false
        val glass = status.settings.glassMl
        val config = status.config
        val message = MessagePacks.pick(status.mood, snoozes, pack = config.messages, sassy = config.isOn(Flag.SASSY_MESSAGES))
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_drop)
            .setLargeIcon(avatar(status.mood, collection.buddy.first()))
            .setContentTitle("Time for a glass of water!")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setSubText("${status.totalMl} / ${status.goalMl} ml")
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .addAction(0, "Done (+$glass ml)", actionIntent(NotificationActionReceiver.ACTION_DONE))
            .addAction(0, "Snooze (${config.snoozeMinutes} min)", actionIntent(NotificationActionReceiver.ACTION_SNOOZE))
            .addAction(0, "Skip", actionIntent(NotificationActionReceiver.ACTION_SKIP))
            .build()
        return try {
            manager.notify(NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS revoked between the check and the post.
            false
        }
    }

    override fun dismiss() = manager.cancel(NOTIFICATION_ID)

    /** The artist's avatar from the admin panel if published (Olli only for now), otherwise the drawing. */
    private fun avatar(mood: Mood, buddy: Buddy): Bitmap {
        if (buddy.slug != Buddy.OLLI.slug) return petBitmap(mood, AVATAR_PX, buddy)
        val slot = when (mood) {
            Mood.SLEEPY -> ArtSlots.AVATAR_SLEEPY
            Mood.THIRSTY, Mood.DUSTY, Mood.TIRED -> ArtSlots.AVATAR_THIRSTY
            else -> ArtSlots.AVATAR_HAPPY
        }
        return art.art.value.file(slot)?.let { runCatching { BitmapFactory.decodeFile(it.path) }.getOrNull() }
            ?: petBitmap(mood, AVATAR_PX, buddy)
    }

    private fun actionIntent(action: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        action.hashCode(),
        Intent(context, NotificationActionReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun openAppIntent(): PendingIntent? =
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }

    companion object {
        const val CHANNEL_ID = "water_reminders"
        /** Had the phone's notification sound, which can't be changed on an existing channel. */
        private const val OLD_CHANNEL_ID = "reminders"
        private const val NOTIFICATION_ID = 1
        private const val AVATAR_PX = 192
    }
}
