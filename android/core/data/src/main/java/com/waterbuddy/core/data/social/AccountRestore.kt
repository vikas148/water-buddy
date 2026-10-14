package com.waterbuddy.core.data.social

import com.waterbuddy.core.data.db.DrinkLogDao
import com.waterbuddy.core.data.db.DrinkLogEntity
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.model.Activity
import com.waterbuddy.core.model.Climate
import com.waterbuddy.core.model.Sex
import com.waterbuddy.core.model.UserSettings
import com.waterbuddy.core.network.WaterBuddyApi
import java.time.Instant
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Signing in to an account that already exists (a new phone, a reinstall): brings back its answers,
 * reminder times, water history and buddies from the server.
 */
@Singleton
class AccountRestore @Inject constructor(
    private val api: WaterBuddyApi,
    private val settings: SettingsRepository,
    private val dao: DrinkLogDao,
    private val collection: CollectionRepository,
) {
    /** False when the account never finished sign-up (the survey then fills it in). Network errors propagate. */
    suspend fun restore(): Boolean {
        val me = api.me()
        val wake = me.wakeTime?.let(::time) ?: return false
        val sleep = me.sleepTime?.let(::time) ?: return false
        val base = settings.current() ?: UserSettings(null, Activity.MODERATE, Climate.TEMPERATE, wake, sleep)
        settings.save(
            base.copy(
                weightKg = me.weightKg,
                activity = enumOr(me.activity, Activity.MODERATE),
                climate = enumOr(me.climate, Climate.TEMPERATE),
                wakeTime = wake,
                sleepTime = sleep,
                heightCm = me.heightCm,
                sex = me.sex?.let { runCatching { Sex.valueOf(it) }.getOrNull() },
                birthYear = me.birthYear,
                exerciseMinPerWeek = me.exerciseMinWeek ?: 0,
            ),
        )
        me.name?.let { settings.setDisplayName(it) }
        if (me.countryChosen) me.country?.let { settings.setCountry(it) }
        // History, newest first; drinks already on this phone are left as they are.
        var before: String? = null
        for (page in 1..MAX_PAGES) {
            val result = api.logs(before)
            if (result.logs.isNotEmpty()) {
                dao.insertIgnore(result.logs.map { DrinkLogEntity(it.id, it.amountMl, Instant.parse(it.loggedAt).toEpochMilli(), it.source, synced = true) })
            }
            before = result.nextBefore ?: break
        }
        // The buddy in the pond and the Droplets.
        runCatching { collection.refresh() }
        return true
    }

    private fun time(s: String): LocalTime? = runCatching { LocalTime.parse(s) }.getOrNull()

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        name?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default

    private companion object {
        /** 500 drinks a page: about ten years of history at most. */
        const val MAX_PAGES = 40
    }
}
