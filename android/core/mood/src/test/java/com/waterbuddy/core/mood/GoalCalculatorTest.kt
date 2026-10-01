package com.waterbuddy.core.mood

import com.waterbuddy.core.model.Activity
import com.waterbuddy.core.model.Climate
import com.waterbuddy.core.model.Pregnancy
import com.waterbuddy.core.model.Sex
import com.waterbuddy.core.model.UserSettings
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GoalCalculatorTest {
    private val today = LocalDate.of(2026, 10, 2)

    private fun person(
        weight: Double? = null,
        height: Double? = null,
        sex: Sex? = null,
        age: Int? = null,
        activity: Activity = Activity.LOW,
        climate: Climate = Climate.TEMPERATE,
        exercise: Int = 0,
        pregnancy: Pregnancy = Pregnancy.NONE,
        override: Int? = null,
    ) = UserSettings(
        weightKg = weight,
        activity = activity,
        climate = climate,
        wakeTime = LocalTime.of(7, 0),
        sleepTime = LocalTime.of(23, 0),
        goalMlOverride = override,
        heightCm = height,
        sex = sex,
        birthYear = age?.let { today.year - it },
        exerciseMinPerWeek = exercise,
        pregnancy = pregnancy,
    )

    private fun goal(s: UserSettings, formula: GoalFormula = GoalFormula.DEFAULT) = GoalCalculator.dailyGoalMl(s, formula, today)

    @Test
    fun anAverageAdultLandsBetweenTheOfficialIntakes() {
        // 70 kg man, 30: 0.75 × 2450 + 0.25 × 2500 = 2462.5
        assertEquals(2450, goal(person(70.0, 178.0, Sex.MALE, 30)))
        // 60 kg woman, 25: 0.75 × 2100 + 0.25 × 1900 = 2050
        assertEquals(2050, goal(person(60.0, 165.0, Sex.FEMALE, 25)))
    }

    @Test
    fun heavierPeopleNeedMoreButLargeBodiesAreAdjustedForHeight() {
        val light = goal(person(55.0, 175.0, Sex.MALE, 30))
        val heavy = goal(person(85.0, 175.0, Sex.MALE, 30))
        assertTrue(heavy > light)
        // At BMI 40 the adjusted weight (about 91 kg, not 122) keeps the goal sensible: 0.75 × 3190 + 625.
        val veryHeavy = GoalCalculator.breakdown(person(122.0, 175.0, Sex.MALE, 30), today = today)
        assertEquals(3000, veryHeavy.totalMl)
        assertTrue(veryHeavy.notes.any { "height" in it })
    }

    @Test
    fun olderPeopleNeedSomewhatLessPerKg() {
        val young = goal(person(70.0, 170.0, Sex.FEMALE, 30))
        val older = goal(person(70.0, 170.0, Sex.FEMALE, 60))
        val elderly = goal(person(70.0, 170.0, Sex.FEMALE, 75))
        assertTrue(young > older && older > elderly)
    }

    @Test
    fun withoutWeightUsesHeightOrTheReference() {
        // 180 cm at BMI 22 is about 71 kg.
        val fromHeight = GoalCalculator.breakdown(person(height = 180.0, sex = Sex.MALE, age = 30), today = today)
        assertEquals(2500, fromHeight.totalMl)
        assertTrue(fromHeight.notes.any { "estimated" in it })
        assertEquals(1900, goal(person(sex = Sex.FEMALE)))
        assertEquals(2000, goal(person()))
    }

    @Test
    fun addsTheDayExerciseClimateAndPregnancy() {
        val base = person(60.0, 165.0, Sex.FEMALE, 25)
        assertEquals(2050 + 350, goal(base.copy(activity = Activity.MODERATE)))
        // 210 minutes a week = 30 a day = 300 ml.
        assertEquals(2050 + 300, goal(base.copy(exerciseMinPerWeek = 210)))
        assertEquals(2050 + 750, goal(base.copy(climate = Climate.VERY_HOT)))
        assertEquals(2050 + 300, goal(base.copy(pregnancy = Pregnancy.PREGNANT)))
        assertEquals(2050 + 700, goal(base.copy(pregnancy = Pregnancy.BREASTFEEDING)))
        // Pregnancy doesn't apply to someone who said they're male.
        assertEquals(2450, goal(person(70.0, 178.0, Sex.MALE, 30, pregnancy = Pregnancy.PREGNANT)))
        val parts = GoalCalculator.breakdown(base.copy(activity = Activity.HIGH, exerciseMinPerWeek = 210, climate = Climate.HOT), today = today).parts
        assertEquals(listOf("Your body (60 kg, 165 cm, age 25)", "Physical work", "Exercise (210 min a week)", "Hot weather"), parts.map { it.label })
    }

    @Test
    fun staysWithinSafeLimits() {
        val extreme = GoalCalculator.breakdown(person(150.0, 200.0, Sex.MALE, 25, Activity.HIGH, Climate.VERY_HOT, exercise = 1400), today = today)
        assertEquals(5000, extreme.totalMl)
        assertTrue(extreme.notes.any { "Capped" in it })
        assertEquals(1200, goal(person(25.0, 150.0, Sex.FEMALE, 80), GoalFormula(minMl = 1200)))
    }

    @Test
    fun followsTheFormulaFromTheAdminPanelButKeepsTheUsersOwnGoal() {
        val formula = GoalFormula(mlPerKg = 30, defaultMl = 1800, exerciseMlPerMin = 20)
        assertEquals(1800, goal(person(), formula))
        // 0.75 × 60 × 30 + 0.25 × 1900 = 1825, plus 30 min a day × 20 ml = 600.
        assertEquals(2450, goal(person(60.0, 165.0, Sex.FEMALE, 25, exercise = 210), formula))
        assertEquals(2500, goal(person(70.0, override = 2500), formula))
    }
}
