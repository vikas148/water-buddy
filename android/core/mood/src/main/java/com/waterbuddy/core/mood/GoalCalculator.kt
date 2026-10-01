package com.waterbuddy.core.mood

import com.waterbuddy.core.model.Activity
import com.waterbuddy.core.model.Climate
import com.waterbuddy.core.model.Pregnancy
import com.waterbuddy.core.model.Sex
import com.waterbuddy.core.model.UserSettings
import java.time.LocalDate
import kotlin.math.roundToInt

/** The goal constants; the admin panel can change them (App config), these are the built-in values. */
data class GoalFormula(
    /** Water from drinks per kg of body weight for adults up to 55 (older and younger people are adjusted from it). */
    val mlPerKg: Int = 35,
    /** The goal when nothing about the person is known. */
    val defaultMl: Int = 2000,
    /** Extra for a day on your feet or physical work (Activity is the kind of day, not workouts). */
    val activityMl: Map<Activity, Int> = mapOf(Activity.LOW to 0, Activity.MODERATE to 350, Activity.HIGH to 700),
    val climateMl: Map<Climate, Int> = mapOf(Climate.COOL to 0, Climate.TEMPERATE to 0, Climate.HOT to 500, Climate.VERY_HOT to 750),
    /** Sweat replaced per minute of exercise; a week's minutes are spread over the days. */
    val exerciseMlPerMin: Int = 10,
    val pregnancyMl: Int = 300,
    val breastfeedingMl: Int = 700,
    /** The goal never goes below or above these. */
    val minMl: Int = 1200,
    val maxMl: Int = 5000,
) {
    companion object {
        val DEFAULT = GoalFormula()
    }
}

/** One line of "how we worked it out". */
data class GoalPart(val label: String, val ml: Int)

/** The goal and how it was worked out, for the sign-up survey and Settings. */
data class GoalBreakdown(val totalMl: Int, val parts: List<GoalPart>, val notes: List<String> = emptyList())

/**
 * How much to drink in a day, from drinks (food gives roughly another fifth of the body's water).
 *
 * 1. **Body.** Mostly weight: [GoalFormula.mlPerKg] ml per kg for adults, a little more for teenagers and
 *    less after 55 and 65, as kidney and muscle mass change. For a BMI of 30 or more, an adjusted weight is
 *    used (ideal weight from height, Devine formula, plus 40% of the rest), because fat holds little water.
 *    With only height, weight is estimated at a BMI of 22. A quarter of the result is a reference amount
 *    for the person's sex and age (between EFSA's and the US National Academies' intakes from drinks), so
 *    very light or heavy people don't get extreme goals.
 * 2. **Day.** Extra for a day on your feet or physical work.
 * 3. **Exercise.** [GoalFormula.exerciseMlPerMin] ml per minute of exercise (about 600 ml an hour, replacing
 *    most of a typical sweat loss), averaged over the week, at most 1.5 L a day.
 * 4. **Climate**, **pregnancy** (+300 ml) and **breastfeeding** (+700 ml), as EFSA advises.
 *
 * The total is kept within [GoalFormula.minMl]–[GoalFormula.maxMl] and rounded to 50 ml. General
 * guidance, not medical advice: someone with a fluid limit from their doctor sets their own goal.
 */
object GoalCalculator {
    fun dailyGoalMl(s: UserSettings, formula: GoalFormula = GoalFormula.DEFAULT, today: LocalDate = LocalDate.now()): Int =
        breakdown(s, formula, today).totalMl

    fun breakdown(s: UserSettings, formula: GoalFormula = GoalFormula.DEFAULT, today: LocalDate = LocalDate.now()): GoalBreakdown {
        s.goalMlOverride?.let { return GoalBreakdown(it, listOf(GoalPart("Your own goal", it))) }
        val parts = mutableListOf<GoalPart>()
        val notes = mutableListOf<String>()
        val age = s.birthYear?.let { today.year - it }?.takeIf { it in 5..120 }
        val heightM = s.heightCm?.takeIf { it in 80.0..250.0 }?.div(100)

        val weight = s.weightKg?.takeIf { it in 20.0..300.0 }
            ?: heightM?.let { 22.0 * it * it }?.also { notes += "Weight estimated from your height. Add your weight for a closer goal." }
        if (weight != null) {
            var bodyWeight = weight
            if (heightM != null && s.weightKg != null && weight / (heightM * heightM) >= 30) {
                val ideal = (idealBaseKg(s.sex) + 0.91 * (heightM * 100 - 152.4)).coerceAtLeast(40.0)
                bodyWeight = ideal + 0.4 * (weight - ideal)
                notes += "Adjusted for your height: muscle holds more water than other tissue."
            }
            val fromWeight = bodyWeight * formula.mlPerKg * ageFactor(age)
            val body = 0.75 * fromWeight + 0.25 * referenceMl(s.sex, age)
            parts += GoalPart(bodyLabel(s, age), tens(body))
        } else if (s.sex != null || age != null) {
            parts += GoalPart(bodyLabel(s, age), referenceMl(s.sex, age))
        } else {
            parts += GoalPart("Everyday base", formula.defaultMl)
        }

        (formula.activityMl[s.activity] ?: 0).takeIf { it > 0 }?.let {
            parts += GoalPart(if (s.activity == Activity.HIGH) "Physical work" else "On your feet a lot", it)
        }
        val exercise = tens(s.exerciseMinPerWeek.coerceIn(0, 3000) / 7.0 * formula.exerciseMlPerMin).coerceAtMost(1500)
        if (exercise > 0) parts += GoalPart("Exercise (${s.exerciseMinPerWeek} min a week)", exercise)
        (formula.climateMl[s.climate] ?: 0).takeIf { it > 0 }?.let { parts += GoalPart(climateLabel(s.climate), it) }
        if (s.sex != Sex.MALE) {
            when (s.pregnancy) {
                Pregnancy.PREGNANT -> parts += GoalPart("Pregnancy", formula.pregnancyMl)
                Pregnancy.BREASTFEEDING -> parts += GoalPart("Breastfeeding", formula.breastfeedingMl)
                Pregnancy.NONE -> Unit
            }
        }

        val sum = parts.sumOf { it.ml }
        val total = (sum.coerceIn(formula.minMl, formula.maxMl) / 50.0).roundToInt() * 50
        if (sum > formula.maxMl) notes += "Capped at ${formula.maxMl / 1000.0} L: drinking much more than that at once isn't safe."
        return GoalBreakdown(total, parts, notes)
    }

    /** Parts are shown to the nearest 10 ml. */
    private fun tens(ml: Double) = (ml / 10).roundToInt() * 10

    /** Devine's ideal body weight at 152.4 cm (5 ft). */
    private fun idealBaseKg(sex: Sex?) = when (sex) {
        Sex.MALE -> 50.0
        Sex.FEMALE -> 45.5
        else -> 47.75
    }

    private fun ageFactor(age: Int?) = when {
        age == null -> 1.0
        age < 18 -> 1.1
        age <= 55 -> 1.0
        age <= 65 -> 0.9
        else -> 0.85
    }

    /** Typical water from drinks a day: between EFSA's and the US National Academies' adequate intakes. */
    private fun referenceMl(sex: Sex?, age: Int?): Int {
        val teen = age != null && age < 18
        return when (sex) {
            Sex.MALE -> if (teen) 2200 else 2500
            Sex.FEMALE -> if (teen) 1800 else 1900
            else -> if (teen) 2000 else 2200
        }
    }

    private fun bodyLabel(s: UserSettings, age: Int?): String {
        val bits = listOfNotNull(
            s.weightKg?.let { "${it.roundToInt()} kg" },
            s.heightCm?.let { "${it.roundToInt()} cm" },
            age?.let { "age $it" },
        )
        return if (bits.isEmpty()) "Your body" else "Your body (${bits.joinToString(", ")})"
    }

    private fun climateLabel(c: Climate) = when (c) {
        Climate.HOT -> "Hot weather"
        Climate.VERY_HOT -> "Very hot weather"
        else -> "Weather"
    }
}
