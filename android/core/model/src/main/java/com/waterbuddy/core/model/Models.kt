package com.waterbuddy.core.model

import java.time.Instant
import java.time.LocalTime

/** A single drink. [id] is a client-generated UUID so server upserts are idempotent. */
data class DrinkLog(
    val id: String,
    val amountMl: Int,
    val loggedAt: Instant,
    val source: LogSource,
    val synced: Boolean = false,
    /** The daily goal when it was logged, so a later goal change doesn't rewrite past days; 0 if unknown. */
    val goalMl: Int = 0,
)

enum class LogSource { APP, NOTIFICATION, OVERLAY, WIDGET }

/** The kind of day: mostly sitting, on your feet, or physical work (workouts are counted separately). */
enum class Activity { LOW, MODERATE, HIGH }
enum class Sex { FEMALE, MALE, OTHER }
/** Kept on the phone only; adds to the goal. */
enum class Pregnancy { NONE, PREGNANT, BREASTFEEDING }
enum class Climate { COOL, TEMPERATE, HOT, VERY_HOT }
enum class OverlayMode { ALWAYS_PEEK, REMINDER_ONLY, OFF }

/** Which screen edge the peeking pet sits on. */
enum class PeekEdge { LEFT, RIGHT, BOTTOM }

/** Size of the peeking pet, from subtle to extra cute. */
enum class PeekSize(val petDp: Int) { SMALL(56), MEDIUM(72), LARGE(96) }
enum class Appearance { SYSTEM, LIGHT, DARK }

/** Water drunk on one hydration day, against that day's goal. */
data class DayTotal(val date: java.time.LocalDate, val totalMl: Int, val goalMl: Int) {
    val met: Boolean get() = goalMl > 0 && totalMl >= goalMl
}

data class UserSettings(
    val weightKg: Double?,
    val activity: Activity,
    val climate: Climate,
    val wakeTime: LocalTime,
    val sleepTime: LocalTime,
    val glassMl: Int = 250,
    val goalMlOverride: Int? = null,
    val overlayMode: OverlayMode = OverlayMode.OFF,
    val peekEdge: PeekEdge = PeekEdge.RIGHT,
    val peekSize: PeekSize = PeekSize.MEDIUM,
    // From the sign-up survey; all optional.
    val heightCm: Double? = null,
    val sex: Sex? = null,
    val birthYear: Int? = null,
    val exerciseMinPerWeek: Int = 0,
    val pregnancy: Pregnancy = Pregnancy.NONE,
)

/** Pets never die or suffer: the worst states are SLEEPY and DUSTY. */
enum class Mood { TIRED, HAPPY, FOOD_COMA, PLAYFUL, THIRSTY, DUSTY, PROUD, SLEEPY, CELEBRATING }

enum class TimeOfDay { WAKE_UP, MORNING, AFTER_LUNCH, AFTERNOON, EVENING, NIGHT }

/**
 * The buddy living in the pond (and peeking, and in notifications). [slug] matches the
 * server's catalog; [grownUp] is false while an evolving buddy (tadpole, duckling) is young.
 */
data class Buddy(val slug: String, val name: String, val grownUp: Boolean = true) {
    companion object {
        /** The mascot, and everyone's first buddy. */
        val KOI = Buddy("koi", "Koi")
        val OLLI = Buddy("olli", "Olli")
    }
}
