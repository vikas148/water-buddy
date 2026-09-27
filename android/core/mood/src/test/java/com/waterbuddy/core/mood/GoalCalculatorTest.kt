package com.waterbuddy.core.mood

import com.waterbuddy.core.model.Activity
import com.waterbuddy.core.model.Climate
import com.waterbuddy.core.model.UserSettings
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Test

class GoalCalculatorTest {
    private fun settings(weight: Double?, activity: Activity = Activity.MODERATE, climate: Climate = Climate.HOT, override: Int? = null) =
        UserSettings(weight, activity, climate, LocalTime.of(7, 0), LocalTime.of(23, 0), goalMlOverride = override)

    @Test
    fun usesWeightActivityAndClimate() {
        assertEquals(70 * 35 + 350 + 500, GoalCalculator.dailyGoalMl(settings(70.0)))
        assertEquals(2000 + 350 + 500, GoalCalculator.dailyGoalMl(settings(null)))
    }

    @Test
    fun followsTheFormulaFromTheAdminPanelButKeepsTheUsersOwnGoal() {
        val formula = GoalFormula(mlPerKg = 30, defaultMl = 1800, climateMl = mapOf(Climate.HOT to 600))
        assertEquals(70 * 30 + 350 + 600, GoalCalculator.dailyGoalMl(settings(70.0), formula))
        assertEquals(1800, GoalCalculator.dailyGoalMl(settings(null, Activity.LOW, Climate.COOL), formula))
        assertEquals(2500, GoalCalculator.dailyGoalMl(settings(70.0, override = 2500), formula))
    }
}
