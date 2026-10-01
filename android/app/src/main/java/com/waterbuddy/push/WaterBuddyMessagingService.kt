package com.waterbuddy.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.data.settings.Visit
import com.waterbuddy.core.data.sync.SyncScheduler
import com.waterbuddy.feature.remind.CampaignNotifier
import com.waterbuddy.feature.remind.NudgeNotifier
import dagger.hilt.android.AndroidEntryPoint
import java.time.Duration
import javax.inject.Inject
import kotlinx.coroutines.runBlocking

/** Pushes from the server: nudges from friends, and campaigns and messages from the admin panel. Runs on a background thread. */
@AndroidEntryPoint
class WaterBuddyMessagingService : FirebaseMessagingService() {
    @Inject lateinit var scheduler: SyncScheduler
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var nudges: NudgeNotifier
    @Inject lateinit var campaigns: CampaignNotifier

    /** A new token (first run, reinstall, restore): tell the server so nudges reach this phone. */
    override fun onNewToken(token: String) {
        scheduler.requestAccountSync(Duration.ZERO)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        when (data["type"]) {
            "nudge" -> runBlocking {
                val name = data["fromName"] ?: "A friend"
                val pet = data["fromPet"] ?: "olli"
                // Their buddy comes to visit the pond for a while.
                settings.setVisit(Visit(name, pet, System.currentTimeMillis()))
                nudges.show(data["title"] ?: "$name nudged you", data["body"] ?: "Time for a glass of water! 💧", pet)
            }
            "campaign", "message" -> runBlocking {
                val title = data["title"] ?: return@runBlocking
                val body = data["body"] ?: return@runBlocking
                campaigns.show(title, body, data["campaignId"].orEmpty(), data["link"] ?: "home", direct = data["type"] == "message")
            }
        }
    }
}
