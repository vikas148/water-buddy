package com.waterbuddy.core.data.domain

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.work.WorkManager
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.db.DrinkLogDao
import com.waterbuddy.core.data.db.WaterBuddyDatabase
import com.waterbuddy.core.data.social.CollectionRepository
import com.waterbuddy.core.data.social.FriendsRepository
import com.waterbuddy.core.data.sound.CustomSoundStore
import com.waterbuddy.core.data.sync.LogSyncer
import com.waterbuddy.core.network.AuthSession
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Removes the account from this phone: drinks, settings, buddies, friends, pending work, the
 * reminder and its own sound, and stops the peeking pet. The app then starts over at sign-up. Nothing on the server
 * is touched (see [DeleteAccount] and [SignOut]).
 */
class ClearLocalData @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: WaterBuddyDatabase,
    private val preferences: DataStore<Preferences>,
    private val config: ConfigRepository,
    private val reminders: ReminderRescheduler,
    private val alerts: ReminderAlerts,
    private val peek: PeekController,
    private val collection: CollectionRepository,
    private val friends: FriendsRepository,
    private val sound: CustomSoundStore,
) {
    suspend operator fun invoke() {
        withContext(Dispatchers.IO) {
            WorkManager.getInstance(context).cancelAllWork().result.get()
            db.clearAllTables()
            sound.deleteFile()
        }
        preferences.edit { it.clear() }
        config.clear()
        collection.clear()
        friends.clear()
        // With no settings left these cancel the pending reminder and stop the peeking pet.
        alerts.dismiss()
        reminders.reschedule()
        peek.refresh()
    }
}

/**
 * Signs out: the pond stays on the server (signing in with the same Google account brings it
 * back), and this phone forgets it. Drinks not saved to the server yet would be lost, so they
 * are sent first; if some can't be (no connection), [UnsavedDrinks] is thrown unless [force].
 */
class SignOut @Inject constructor(
    private val syncer: LogSyncer,
    private val dao: DrinkLogDao,
    private val clear: ClearLocalData,
    private val session: AuthSession,
) {
    class UnsavedDrinks(val count: Int) : Exception("$count drinks aren't saved yet")

    suspend operator fun invoke(force: Boolean = false) {
        if (!force) {
            try {
                syncer.syncAll()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Offline or the server is down: counted below.
            }
            val left = dao.unsyncedCount()
            if (left > 0) throw UnsavedDrinks(left)
        }
        clear()
        session.signOut()
    }
}
