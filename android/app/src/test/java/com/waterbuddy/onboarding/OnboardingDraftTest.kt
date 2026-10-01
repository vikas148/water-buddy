package com.waterbuddy.onboarding

import com.waterbuddy.core.model.Pregnancy
import com.waterbuddy.core.model.Sex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnboardingDraftTest {
    @Test
    fun convertsImperialToMetric() {
        val d = OnboardingDraft(metric = false, feetText = "5", inchesText = "7", weightText = "150")
        assertEquals(170.18, d.heightCm!!, 0.01)
        assertEquals(68.0, d.weightKg!!, 0.01)
        assertEquals(170.0, OnboardingDraft(heightText = "170", weightText = "68.5").heightCm!!, 0.0)
    }

    @Test
    fun ignoresAnswersOutsideSensibleRanges() {
        val d = OnboardingDraft(heightText = "17", weightText = "900", birthYearText = "1800")
        assertNull(d.heightCm)
        assertNull(d.weightKg)
        assertNull(d.birthYear)
    }

    @Test
    fun weeklyExerciseIsDaysTimesMinutesAndMapsBack() {
        assertEquals(150, OnboardingDraft(exerciseDays = 5, exerciseMinutes = 30).exerciseMinPerWeek)
        assertEquals(0 to 30, exercisePlan(0))
        assertEquals(5 to 30, exercisePlan(150))
        assertEquals(3 to 90, exercisePlan(270))
    }

    @Test
    fun pregnancyIsDroppedForMen() {
        assertEquals(Pregnancy.NONE, OnboardingDraft(sex = Sex.MALE, pregnancy = Pregnancy.PREGNANT).toSettings().pregnancy)
        assertEquals(Pregnancy.PREGNANT, OnboardingDraft(sex = Sex.FEMALE, pregnancy = Pregnancy.PREGNANT).toSettings().pregnancy)
    }

    @Test
    fun anOwnGoalWinsButTheRecommendationStaysVisible() {
        val d = OnboardingDraft(weightText = "60", heightText = "165", sex = Sex.FEMALE, goalOverride = 3000)
        assertEquals(3000, d.goalMl)
        assertEquals(2050, d.recommended.totalMl)
    }

    @Test
    fun formatsLitres() {
        assertEquals("2 L", liters(2000))
        assertEquals("2.5 L", liters(2500))
        assertEquals("2.45 L", liters(2450))
    }
}
