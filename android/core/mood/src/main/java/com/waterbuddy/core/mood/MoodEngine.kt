package com.waterbuddy.core.mood

import com.waterbuddy.core.model.Mood
import com.waterbuddy.core.model.TimeOfDay

/**
 * The single source of mood, shared by the pond, the overlay and notifications.
 * The result feeds the Rive state machine inputs and picks the message pack.
 * TODO: load the rules table from Remote Config JSON so moods can be tuned without a release.
 */
object MoodEngine {
    fun mood(
        timeOfDay: TimeOfDay,
        hydrationPercent: Int,
        behindSchedule: Boolean,
        streak: Int,
        minutesSinceLastNudge: Int?,
    ): Mood = when {
        timeOfDay == TimeOfDay.NIGHT -> Mood.SLEEPY
        hydrationPercent >= 100 -> Mood.CELEBRATING
        timeOfDay == TimeOfDay.WAKE_UP && hydrationPercent < 15 -> Mood.TIRED
        timeOfDay == TimeOfDay.AFTER_LUNCH -> Mood.FOOD_COMA
        timeOfDay == TimeOfDay.EVENING && !behindSchedule -> Mood.PROUD
        timeOfDay == TimeOfDay.AFTERNOON && !behindSchedule -> Mood.PLAYFUL
        behindSchedule -> Mood.THIRSTY
        else -> Mood.HAPPY
    }
}
