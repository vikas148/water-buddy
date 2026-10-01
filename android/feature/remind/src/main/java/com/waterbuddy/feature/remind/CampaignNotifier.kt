package com.waterbuddy.feature.remind

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.core.model.Mood
import com.waterbuddy.feature.pet.petBitmap
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

/**
 * Campaign pushes from the admin panel (news, new buddies, tips), in their own "News and tips"
 * channel so people can turn just these off. Silent during the user's sleep hours. Tapping opens
 * waterbuddy://open/<screen>?c=<campaign>, which takes the app to that screen and counts the open.
 */
@Singleton
class CampaignNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
) {
    private val manager = NotificationManagerCompat.from(context)

    private fun ensureChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "News and tips", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Now and then: new buddies, tips and news from Water Buddy"
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    suspend fun show(title: String, body: String, campaignId: String, link: String) {
        if (!manager.areNotificationsEnabled()) return
        ensureChannel()
        val uri = Uri.parse("waterbuddy://open/${Uri.encode(link)}?c=${Uri.encode(campaignId)}")
        val open = PendingIntent.getActivity(
            context,
            REQUEST_BASE + (campaignId.toIntOrNull() ?: 0) % 1000,
            Intent(Intent.ACTION_VIEW, uri).setPackage(context.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val buddy = settings.activeBuddy.first().let { Buddy(it.slug, it.name) }
        val quiet = asleep()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_drop)
            .setLargeIcon(petBitmap(Mood.HAPPY, AVATAR_PX, buddy))
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setPriority(if (quiet) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_DEFAULT)
            .setSilent(quiet)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Notifications turned off between the check and the post.
        }
    }

    /** Between their bedtime and wake-up time (from onboarding), news waits quietly in the shade. */
    private suspend fun asleep(): Boolean {
        val s = settings.current() ?: return false
        val now = LocalTime.now()
        return if (s.sleepTime > s.wakeTime) now >= s.sleepTime || now < s.wakeTime else now >= s.sleepTime && now < s.wakeTime
    }

    private companion object {
        const val CHANNEL_ID = "news"
        // One at a time: a newer campaign replaces an unread older one.
        const val NOTIFICATION_ID = 5
        const val REQUEST_BASE = 5000
        const val AVATAR_PX = 192
    }
}
