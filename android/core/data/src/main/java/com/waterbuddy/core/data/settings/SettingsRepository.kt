package com.waterbuddy.core.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.waterbuddy.core.data.sound.ReminderSound
import com.waterbuddy.core.model.Activity
import com.waterbuddy.core.model.Appearance
import com.waterbuddy.core.model.Climate
import com.waterbuddy.core.model.OverlayMode
import com.waterbuddy.core.model.PeekEdge
import com.waterbuddy.core.model.PeekSize
import com.waterbuddy.core.model.Pregnancy
import com.waterbuddy.core.model.Sex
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

    /** Changes only what [transform] changes, so editing one screen never resets another's settings. */
    suspend fun update(transform: (UserSettings) -> UserSettings) {
        current()?.let { save(transform(it)) }
    }

    val appearance: Flow<Appearance> = store.data.map { enumOr(it[APPEARANCE], Appearance.SYSTEM) }

    suspend fun setAppearance(value: Appearance) {
        store.edit { it[APPEARANCE] = value.name }
    }

    /** When the next reminder will fire (epoch ms), or null if none is scheduled. */
    val nextReminderAt: Flow<Long?> = store.data.map { it[NEXT_REMINDER] }

    suspend fun setNextReminderAt(epochMs: Long?) {
        store.edit { p -> if (epochMs == null) p.remove(NEXT_REMINDER) else p[NEXT_REMINDER] = epochMs }
    }

    /** The reminder time (epoch ms) last handled, so two alarms for the same reminder go off once. */
    val handledReminderAt: Flow<Long?> = store.data.map { it[HANDLED_REMINDER] }

    suspend fun setHandledReminderAt(epochMs: Long) {
        store.edit { it[HANDLED_REMINDER] = epochMs }
    }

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
            p[PEEK_EDGE] = s.peekEdge.name
            p[PEEK_SIZE] = s.peekSize.name
            s.heightCm?.let { p[HEIGHT] = it.toString() } ?: p.remove(HEIGHT)
            s.sex?.let { p[SEX] = it.name } ?: p.remove(SEX)
            s.birthYear?.let { p[BIRTH_YEAR] = it } ?: p.remove(BIRTH_YEAR)
            p[EXERCISE] = s.exerciseMinPerWeek
            p[PREGNANCY] = s.pregnancy.name
        }
    }

    /** The first buddy picked at sign-up, until the server has it (the pick works offline too). */
    val pendingStarter: Flow<String?> = store.data.map { it[PENDING_STARTER] }

    suspend fun setPendingStarter(slug: String?) {
        store.edit { p -> if (slug == null) p.remove(PENDING_STARTER) else p[PENDING_STARTER] = slug }
    }

    /** Snoozes since the last drink; message copy gets sassier as this grows. */
    val snoozeCount: Flow<Int> = store.data.map { it[SNOOZES] ?: 0 }

    suspend fun setSnoozeCount(count: Int) {
        store.edit { it[SNOOZES] = count }
    }

    suspend fun setOverlayMode(mode: OverlayMode) {
        store.edit { it[OVERLAY] = mode.name }
    }

    suspend fun setPeekEdge(edge: PeekEdge) {
        store.edit { it[PEEK_EDGE] = edge.name }
    }

    suspend fun setPeekSize(size: PeekSize) {
        store.edit { it[PEEK_SIZE] = size.name }
    }

    /** The time zone last reported to the server, so it's only re-sent when it changes. */
    val registeredTimeZone: Flow<String?> = store.data.map { it[REGISTERED_TZ] }

    suspend fun setRegisteredTimeZone(tz: String) {
        store.edit { it[REGISTERED_TZ] = tz }
    }

    /** Seasonal pond look (a Premium perk); the name of a PondTheme. */
    val pondTheme: Flow<String?> = store.data.map { it[POND_THEME] }

    suspend fun setPondTheme(name: String) {
        store.edit { it[POND_THEME] = name }
    }

    /** The pond's light (a SceneTime name), or null to follow the clock. */
    val pondLight: Flow<String?> = store.data.map { it[POND_LIGHT] }

    suspend fun setPondLight(name: String?) {
        store.edit { p -> if (name == null) p.remove(POND_LIGHT) else p[POND_LIGHT] = name }
    }

    /** Buddy sound effects (boing, gulp, giggle); on unless turned off in More. */
    /** How reminders sound (see [ReminderSound]). */
    val reminderSound: Flow<ReminderSound> = store.data.map {
        ReminderSound(
            tone = enumOr(it[REMINDER_TONE], ReminderSound.Tone.CHIME),
            loud = it[REMINDER_LOUD] ?: true,
            volume = (it[REMINDER_VOLUME] ?: 100).coerceIn(10, 100),
            customName = it[REMINDER_SOUND_NAME],
        )
    }

    suspend fun setReminderSound(s: ReminderSound) {
        store.edit { p ->
            p[REMINDER_TONE] = s.tone.name
            p[REMINDER_LOUD] = s.loud
            p[REMINDER_VOLUME] = s.volume.coerceIn(10, 100)
            s.customName?.let { p[REMINDER_SOUND_NAME] = it } ?: p.remove(REMINDER_SOUND_NAME)
        }
    }

    /** The gifted Premium (its end date) already thanked for, so the thank-you shows once. */
    val premiumGiftSeen: Flow<String?> = store.data.map { it[PREMIUM_GIFT_SEEN] }

    suspend fun setPremiumGiftSeen(until: String) {
        store.edit { it[PREMIUM_GIFT_SEEN] = until }
    }

    val soundEffects: Flow<Boolean> = store.data.map { it[SOUND_EFFECTS] ?: true }

    suspend fun setSoundEffects(on: Boolean) {
        store.edit { it[SOUND_EFFECTS] = on }
    }

    /** The name friends see; null until the user picks one in Friends. */
    val displayName: Flow<String?> = store.data.map { it[DISPLAY_NAME] }

    suspend fun setDisplayName(name: String) {
        store.edit { it[DISPLAY_NAME] = name }
    }

    /** Where the person lives (ISO 3166 code), once they've picked it; null until then. */
    val country: Flow<String?> = store.data.map { it[COUNTRY] }

    /** Picked: from then on the server keeps it, whatever the phone reports. */
    suspend fun setCountry(code: String) {
        store.edit {
            it[COUNTRY] = code
            it[COUNTRY_ASKED] = true
        }
    }

    /** Older accounts are asked where they live once; true after they answered or said "Not now". */
    val countryAsked: Flow<Boolean> = store.data.map { it[COUNTRY_ASKED] ?: false }

    suspend fun setCountryAsked() {
        store.edit { it[COUNTRY_ASKED] = true }
    }

    /** What was last sent to PATCH /v1/me and POST /v1/devices, so unchanged values aren't re-sent. */
    val sentProfile: Flow<String?> = store.data.map { it[SENT_PROFILE] }

    suspend fun setSentProfile(value: String) {
        store.edit { it[SENT_PROFILE] = value }
    }

    val sentPushToken: Flow<String?> = store.data.map { it[SENT_PUSH_TOKEN] }

    suspend fun setSentPushToken(value: String) {
        store.edit { it[SENT_PUSH_TOKEN] = value }
    }

    /** The buddy in the pond, remembered so every screen (and the overlay) shows it offline too. */
    val activeBuddy: Flow<ActiveBuddy> = store.data.map {
        ActiveBuddy(
            slug = it[BUDDY_SLUG] ?: "koi",
            name = it[BUDDY_NAME] ?: "Koi",
            youngName = it[BUDDY_YOUNG_NAME],
            evolvesAtStreak = it[BUDDY_EVOLVES_AT],
        )
    }

    suspend fun setActiveBuddy(b: ActiveBuddy) {
        store.edit { p ->
            p[BUDDY_SLUG] = b.slug
            p[BUDDY_NAME] = b.name
            b.youngName?.let { p[BUDDY_YOUNG_NAME] = it } ?: p.remove(BUDDY_YOUNG_NAME)
            b.evolvesAtStreak?.let { p[BUDDY_EVOLVES_AT] = it } ?: p.remove(BUDDY_EVOLVES_AT)
        }
    }

    /** A friend's buddy visiting the pond after they nudged. */
    val visit: Flow<Visit?> = store.data.map { p ->
        val at = p[VISIT_AT] ?: return@map null
        Visit(p[VISIT_NAME] ?: "A friend", p[VISIT_PET] ?: "koi", at)
    }

    suspend fun setVisit(v: Visit) {
        store.edit { p ->
            p[VISIT_NAME] = v.friendName
            p[VISIT_PET] = v.pet
            p[VISIT_AT] = v.atEpochMs
        }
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
            peekEdge = enumOr(this[PEEK_EDGE], PeekEdge.RIGHT),
            peekSize = enumOr(this[PEEK_SIZE], PeekSize.MEDIUM),
            heightCm = this[HEIGHT]?.toDoubleOrNull(),
            sex = this[SEX]?.let { runCatching { enumValueOf<Sex>(it) }.getOrNull() },
            birthYear = this[BIRTH_YEAR],
            exerciseMinPerWeek = this[EXERCISE] ?: 0,
            pregnancy = enumOr(this[PREGNANCY], Pregnancy.NONE),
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
        val PEEK_EDGE = stringPreferencesKey("peek_edge")
        val PEEK_SIZE = stringPreferencesKey("peek_size")
        val SNOOZES = intPreferencesKey("snooze_count")
        val REGISTERED_TZ = stringPreferencesKey("registered_tz")
        val APPEARANCE = stringPreferencesKey("appearance")
        val NEXT_REMINDER = longPreferencesKey("next_reminder_at")
        val HANDLED_REMINDER = longPreferencesKey("handled_reminder_at")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val POND_THEME = stringPreferencesKey("pond_theme")
        val SOUND_EFFECTS = booleanPreferencesKey("sound_effects")
        val PREMIUM_GIFT_SEEN = stringPreferencesKey("premium_gift_seen")
        val REMINDER_TONE = stringPreferencesKey("reminder_tone")
        val REMINDER_LOUD = booleanPreferencesKey("reminder_loud")
        val REMINDER_VOLUME = intPreferencesKey("reminder_volume")
        val REMINDER_SOUND_NAME = stringPreferencesKey("reminder_sound_name")
        val POND_LIGHT = stringPreferencesKey("pond_light")
        val SENT_PROFILE = stringPreferencesKey("sent_profile")
        val SENT_PUSH_TOKEN = stringPreferencesKey("sent_push_token")
        val BUDDY_SLUG = stringPreferencesKey("buddy_slug")
        val BUDDY_NAME = stringPreferencesKey("buddy_name")
        val BUDDY_YOUNG_NAME = stringPreferencesKey("buddy_young_name")
        val BUDDY_EVOLVES_AT = intPreferencesKey("buddy_evolves_at")
        val VISIT_NAME = stringPreferencesKey("visit_name")
        val VISIT_PET = stringPreferencesKey("visit_pet")
        val VISIT_AT = longPreferencesKey("visit_at")
        val HEIGHT = stringPreferencesKey("height_cm")
        val SEX = stringPreferencesKey("sex")
        val BIRTH_YEAR = intPreferencesKey("birth_year")
        val EXERCISE = intPreferencesKey("exercise_min_week")
        val PREGNANCY = stringPreferencesKey("pregnancy")
        val PENDING_STARTER = stringPreferencesKey("pending_starter")
        val COUNTRY = stringPreferencesKey("country")
        val COUNTRY_ASKED = booleanPreferencesKey("country_asked")
    }
}

/** The active buddy as last known from the collection; see [com.waterbuddy.core.data.social.CollectionRepository]. */
data class ActiveBuddy(val slug: String, val name: String, val youngName: String? = null, val evolvesAtStreak: Int? = null)

/** A friend's buddy that came over after they nudged. */
data class Visit(val friendName: String, val pet: String, val atEpochMs: Long)
