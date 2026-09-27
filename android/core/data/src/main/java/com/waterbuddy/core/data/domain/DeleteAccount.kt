package com.waterbuddy.core.data.domain

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.work.WorkManager
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.db.WaterBuddyDatabase
import com.waterbuddy.core.data.social.CollectionRepository
import com.waterbuddy.core.data.social.FriendsRepository
import com.waterbuddy.core.network.AuthSession
import com.waterbuddy.core.network.WaterBuddyApi
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Deletes the account on the server (and with it every synced drink), then everything on
 * the phone, so the app starts over at onboarding. Google Play requires this in the app.
 * Needs a connection; throws if the server call fails, and then nothing local is touched.
 */
class DeleteAccount @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: WaterBuddyApi,
    private val db: WaterBuddyDatabase,
    private val preferences: DataStore<Preferences>,
    private val config: ConfigRepository,
    private val session: AuthSession,
    private val reminders: ReminderRescheduler,
    private val alerts: ReminderAlerts,
    private val peek: PeekController,
    private val collection: CollectionRepository,
    private val friends: FriendsRepository,
) {
    suspend operator fun invoke() {
        api.deleteAccount()
        withContext(Dispatchers.IO) {
            WorkManager.getInstance(context).cancelAllWork().result.get()
            db.clearAllTables()
        }
        preferences.edit { it.clear() }
        config.clear()
        collection.clear()
        friends.clear()
        session.signOut()
        // With no settings left these cancel the pending reminder and stop the peeking pet.
        alerts.dismiss()
        reminders.reschedule()
        peek.refresh()
    }
}
