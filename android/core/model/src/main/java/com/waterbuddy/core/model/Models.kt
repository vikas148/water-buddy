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
)

enum class LogSource { APP, NOTIFICATION, OVERLAY, WIDGET }

enum class Activity { LOW, MODERATE, HIGH }
enum class Climate { COOL, TEMPERATE, HOT }
enum class OverlayMode { ALWAYS_PEEK, REMINDER_ONLY, OFF }

data class UserSettings(
    val weightKg: Double?,
    val activity: Activity,
    val climate: Climate,
    val wakeTime: LocalTime,
    val sleepTime: LocalTime,
    val glassMl: Int = 250,
    val goalMlOverride: Int? = null,
    val overlayMode: OverlayMode = OverlayMode.OFF,
)

/** Pets never die or suffer: the worst states are SLEEPY and DUSTY. */
enum class Mood { TIRED, HAPPY, FOOD_COMA, PLAYFUL, THIRSTY, DUSTY, PROUD, SLEEPY, CELEBRATING }

enum class TimeOfDay { WAKE_UP, MORNING, AFTER_LUNCH, AFTERNOON, EVENING, NIGHT }
