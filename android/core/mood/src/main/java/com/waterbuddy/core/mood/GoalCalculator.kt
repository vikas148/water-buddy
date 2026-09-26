package com.waterbuddy.core.mood

import com.waterbuddy.core.model.Activity
import com.waterbuddy.core.model.Climate
import com.waterbuddy.core.model.UserSettings

/** Goal starts at about 35 ml/kg, adjusted for activity and climate. General guidance, not medical advice. */
object GoalCalculator {
    const val ML_PER_KG = 35
    const val DEFAULT_GOAL_ML = 2000

    fun dailyGoalMl(s: UserSettings): Int {
        s.goalMlOverride?.let { return it }
        val base = s.weightKg?.let { (it * ML_PER_KG).toInt() } ?: DEFAULT_GOAL_ML
        val activity = when (s.activity) { Activity.LOW -> 0; Activity.MODERATE -> 350; Activity.HIGH -> 700 }
        val climate = when (s.climate) { Climate.COOL -> 0; Climate.TEMPERATE -> 0; Climate.HOT -> 500; Climate.VERY_HOT -> 750 }
        return base + activity + climate
    }
}
