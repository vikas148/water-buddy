package com.waterbuddy.core.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.waterbuddy.core.model.Activity
import com.waterbuddy.core.model.Climate
import com.waterbuddy.core.model.OverlayMode
import com.waterbuddy.core.model.UserSettings
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

@Singleton
class SettingsRepository @Inject constructor(
    private val store: DataStore<Preferences>,
) {
    /** Null until onboarding has been completed. */
    val settings: Flow<UserSettings?> = store.data.map { it.toSettings() }

    suspend fun current(): UserSettings? = settings.first()

    suspend fun save(s: UserSettings) {
        store.edit { p ->
            s.weightKg?.let { p[WEIGHT] = it.toString() } ?: p.remove(WEIGHT)
            p[ACTIVITY] = s.activity.name
            p[CLIMATE] = s.climate.name
            p[WAKE] = s.wakeTime.toString()
            p[SLEEP] = s.sleepTime.toString()
            p[GLASS] = s.glassMl
            s.goalMlOverride?.let { p[GOAL_OVERRIDE] = it } ?: p.remove(GOAL_OVERRIDE)
            p[OVERLAY] = s.overlayMode.name
        }
    }

    /** Snoozes since the last drink; message copy gets sassier as this grows. */
    val snoozeCount: Flow<Int> = store.data.map { it[SNOOZES] ?: 0 }

    suspend fun setSnoozeCount(count: Int) {
        store.edit { it[SNOOZES] = count }
    }

    suspend fun setOverlayMode(mode: OverlayMode) {
        store.edit { it[OVERLAY] = mode.name }
    }

    /** The time zone last reported to the server, so it's only re-sent when it changes. */
    val registeredTimeZone: Flow<String?> = store.data.map { it[REGISTERED_TZ] }

    suspend fun setRegisteredTimeZone(tz: String) {
        store.edit { it[REGISTERED_TZ] = tz }
    }

    private fun Preferences.toSettings(): UserSettings? {
        val wake = this[WAKE] ?: return null
        val sleep = this[SLEEP] ?: return null
        return UserSettings(
            weightKg = this[WEIGHT]?.toDoubleOrNull(),
            activity = enumOr(this[ACTIVITY], Activity.MODERATE),
            climate = enumOr(this[CLIMATE], Climate.TEMPERATE),
            wakeTime = LocalTime.parse(wake),
            sleepTime = LocalTime.parse(sleep),
            glassMl = this[GLASS] ?: 250,
            goalMlOverride = this[GOAL_OVERRIDE],
            overlayMode = enumOr(this[OVERLAY], OverlayMode.OFF),
        )
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        name?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default

    private companion object {
        val WEIGHT = stringPreferencesKey("weight_kg")
        val ACTIVITY = stringPreferencesKey("activity")
        val CLIMATE = stringPreferencesKey("climate")
        val WAKE = stringPreferencesKey("wake_time")
        val SLEEP = stringPreferencesKey("sleep_time")
        val GLASS = intPreferencesKey("glass_ml")
        val GOAL_OVERRIDE = intPreferencesKey("goal_ml_override")
        val OVERLAY = stringPreferencesKey("overlay_mode")
        val SNOOZES = intPreferencesKey("snooze_count")
        val REGISTERED_TZ = stringPreferencesKey("registered_tz")
    }
}
