package com.waterbuddy.core.mood

import com.waterbuddy.core.model.Activity
import com.waterbuddy.core.model.Climate
import com.waterbuddy.core.model.UserSettings

/** The goal constants; the admin panel can change them (App config), these are the built-in values. */
data class GoalFormula(
    val mlPerKg: Int = 35,
    val defaultMl: Int = 2000,
    val activityMl: Map<Activity, Int> = mapOf(Activity.LOW to 0, Activity.MODERATE to 350, Activity.HIGH to 700),
    val climateMl: Map<Climate, Int> = mapOf(Climate.COOL to 0, Climate.TEMPERATE to 0, Climate.HOT to 500, Climate.VERY_HOT to 750),
) {
    companion object {
        val DEFAULT = GoalFormula()
    }
}

/** Goal starts at about 35 ml/kg, adjusted for activity and climate. General guidance, not medical advice. */
object GoalCalculator {
    fun dailyGoalMl(s: UserSettings, formula: GoalFormula = GoalFormula.DEFAULT): Int {
        s.goalMlOverride?.let { return it }
        val base = s.weightKg?.let { (it * formula.mlPerKg).toInt() } ?: formula.defaultMl
        return base + (formula.activityMl[s.activity] ?: 0) + (formula.climateMl[s.climate] ?: 0)
    }
}
