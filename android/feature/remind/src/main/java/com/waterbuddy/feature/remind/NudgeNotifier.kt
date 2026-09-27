package com.waterbuddy.feature.remind

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.core.model.Mood
import com.waterbuddy.feature.pet.petBitmap
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

/** A friend's nudge, with their buddy's face and a button that logs a glass right away. */
@Singleton
class NudgeNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
) {
    private val manager = NotificationManagerCompat.from(context)

    private fun ensureChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Nudges from friends", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "When a friend reminds you to drink"
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    suspend fun show(title: String, body: String, friendPet: String) {
        if (!manager.areNotificationsEnabled()) return
        ensureChannel()
        val glass = settings.current()?.glassMl ?: 250
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, 3, it, PendingIntent.FLAG_IMMUTABLE)
        }
        val drink = PendingIntent.getBroadcast(
            context,
            4,
            Intent(context, NotificationActionReceiver::class.java).setAction(NotificationActionReceiver.ACTION_DONE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_drop)
            .setLargeIcon(petBitmap(Mood.HAPPY, AVATAR_PX, Buddy(friendPet, friendPet)))
            .setContentTitle(title)
            .setContentText(body)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, "Drink a glass (+$glass ml)", drink)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Notifications turned off between the check and the post.
        }
    }

    fun dismiss() = manager.cancel(NOTIFICATION_ID)

    private companion object {
        const val CHANNEL_ID = "nudges"
        const val NOTIFICATION_ID = 3
        const val AVATAR_PX = 192
    }
}
