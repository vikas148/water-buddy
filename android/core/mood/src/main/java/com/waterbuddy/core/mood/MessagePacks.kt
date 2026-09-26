package com.waterbuddy.core.mood

import com.waterbuddy.core.model.Mood
import kotlin.random.Random

/**
 * Built-in lines per mood. They get sassier with each snooze but never shame the user.
 * TODO: replace with admin-managed message packs (per species and locale) from /v1/config.
 */
object MessagePacks {

    private val lines: Map<Mood, List<String>> = mapOf(
        Mood.TIRED to listOf(
            "*yawn* Two glasses and I'm awake, promise.",
            "Good morning! My pond is bone dry. Two glasses to start?",
            "Can't open my eyes until you drink. Rules are rules.",
        ),
        Mood.HAPPY to listOf(
            "Splish splash, time for a glass!",
            "Water break? I'll keep you company.",
            "One sip for you, one ripple for me.",
        ),
        Mood.FOOD_COMA to listOf(
            "Lunch was great. Now we float... and drink a glass.",
            "Too full to swim. A glass of water would help us both.",
        ),
        Mood.PLAYFUL to listOf(
            "Race you to the bottom of this glass!",
            "Splash break! One glass, then back to fun.",
        ),
        Mood.THIRSTY to listOf(
            "My pond is getting shallow... a glass would help!",
            "Psst. The fish are asking where the water went.",
            "Tiny pond, big dreams. Top me up?",
        ),
        Mood.DUSTY to listOf(
            "It's getting a little dusty in here. Just a sip?",
        ),
        Mood.PROUD to listOf(
            "Look at us go! One more glass to finish strong.",
            "Great day so far. Keep the ripples coming!",
        ),
        Mood.CELEBRATING to listOf(
            "Pond full! You're a hydration legend.",
            "Goal smashed! I'm doing happy laps.",
        ),
        Mood.SLEEPY to listOf(
            "Zzz... see you in the morning.",
        ),
    )

    private val sassy = listOf(
        "Snoozed again? My pond has noticed.",
        "I'm not saying I'm dramatic, but I've been practising my sad eyes. Drink?",
        "Third time's the charm. Glass. Now. Please. 💧",
        "Okay, I'll just sit here. In my puddle. Waiting.",
    )

    /** Every built-in line, for content checks. */
    internal fun allLines(): List<String> = lines.values.flatten() + sassy

    /** [snoozes] escalates the tone; after the first snooze, sassy lines take over. */
    fun pick(mood: Mood, snoozes: Int = 0, random: Random = Random.Default): String {
        if (snoozes > 0 && mood != Mood.SLEEPY && mood != Mood.CELEBRATING) {
            return sassy[(snoozes - 1).coerceAtMost(sassy.lastIndex)]
        }
        return lines.getValue(mood).random(random)
    }

    fun title(mood: Mood, petName: String): String = when (mood) {
        Mood.TIRED -> "$petName is waking up"
        Mood.THIRSTY, Mood.DUSTY -> "$petName is thirsty"
        Mood.FOOD_COMA -> "$petName is in a food coma"
        Mood.PLAYFUL -> "$petName wants to play"
        Mood.PROUD -> "$petName is proud of you"
        Mood.CELEBRATING -> "$petName is celebrating"
        Mood.SLEEPY -> "$petName is sleeping"
        Mood.HAPPY -> "$petName wants a water break"
    }
}
