package com.waterbuddy.core.mood

import com.waterbuddy.core.model.Mood
import kotlin.random.Random

/** A line and how often it comes up relative to the others (0 = never). */
data class Line(val text: String, val weight: Int = 1)

/**
 * Olli's lines for every surface. The admin panel's message packs replace the built-in lines
 * mood by mood (see [withOverrides]); anything the server doesn't send stays built in.
 */
data class MessagePack(
    val reminder: Map<Mood, List<Line>>,
    val sassy: List<Line>,
    val bubble: Map<Mood, List<Line>>,
    val sassyBubble: List<Line>,
) {
    fun withOverrides(
        reminder: Map<Mood, List<Line>> = emptyMap(),
        sassy: List<Line> = emptyList(),
        bubble: Map<Mood, List<Line>> = emptyMap(),
        sassyBubble: List<Line> = emptyList(),
    ): MessagePack {
        fun usable(lines: List<Line>) = lines.filter { it.weight > 0 && it.text.isNotBlank() }
        fun merge(base: Map<Mood, List<Line>>, over: Map<Mood, List<Line>>) =
            base + over.mapValues { usable(it.value) }.filterValues { it.isNotEmpty() }
        return MessagePack(
            reminder = merge(this.reminder, reminder),
            sassy = usable(sassy).ifEmpty { this.sassy },
            bubble = merge(this.bubble, bubble),
            sassyBubble = usable(sassyBubble).ifEmpty { this.sassyBubble },
        )
    }
}

private fun lines(vararg text: String) = text.map { Line(it) }

/** Picks by weight. */
internal fun List<Line>.pickWeighted(random: Random): String {
    val total = sumOf { it.weight.coerceAtLeast(0) }
    if (total <= 0) return first().text
    var n = random.nextInt(total)
    for (line in this) {
        n -= line.weight.coerceAtLeast(0)
        if (n < 0) return line.text
    }
    return last().text
}

/**
 * Picks what Olli says. Lines get sassier with each snooze but never shame the user.
 * [pack] comes from the server config when there is one; [sassy] is a feature flag.
 */
object MessagePacks {

    val BUILT_IN = MessagePack(
        reminder = mapOf(
            Mood.TIRED to lines(
                "*yawn* Two glasses and I'm awake, promise.",
                "Good morning! My pond is bone dry. Two glasses to start?",
                "Can't open my eyes until you drink. Rules are rules.",
            ),
            Mood.HAPPY to lines(
                "Splish splash, time for a glass!",
                "Water break? I'll keep you company.",
                "One sip for you, one ripple for me.",
            ),
            Mood.FOOD_COMA to lines(
                "Lunch was great. Now we float... and drink a glass.",
                "Too full to swim. A glass of water would help us both.",
            ),
            Mood.PLAYFUL to lines(
                "Race you to the bottom of this glass!",
                "Splash break! One glass, then back to fun.",
            ),
            Mood.THIRSTY to lines(
                "My pond is getting shallow... a glass would help!",
                "Psst. The fish are asking where the water went.",
                "Tiny pond, big dreams. Top me up?",
            ),
            Mood.DUSTY to lines("It's getting a little dusty in here. Just a sip?"),
            Mood.PROUD to lines(
                "Look at us go! One more glass to finish strong.",
                "Great day so far. Keep the ripples coming!",
            ),
            Mood.CELEBRATING to lines(
                "Pond full! You're a hydration legend.",
                "Goal smashed! I'm doing happy laps.",
            ),
            Mood.SLEEPY to lines("Zzz... see you in the morning."),
        ),
        sassy = lines(
            "Snoozed again? My pond has noticed.",
            "I'm not saying I'm dramatic, but I've been practising my sad eyes. Drink?",
            "Third time's the charm. Glass. Now. Please. 💧",
            "Okay, I'll just sit here. In my puddle. Waiting.",
        ),
        // Speech bubbles of the peeking pet; must fit in about three short lines.
        bubble = mapOf(
            Mood.TIRED to lines("Morning! Two glasses to wake up?", "*yawn* Water first?"),
            Mood.HAPPY to lines("Quick water break? 💙", "Time for water? 💧", "Sip with me?"),
            Mood.FOOD_COMA to lines("So full... a sip?", "Float and sip? 💧"),
            Mood.PLAYFUL to lines("Splash break? 💦", "Race you to the last sip!"),
            Mood.THIRSTY to lines("Time for water? 💧", "My pond is getting low!", "Top me up? 🥺"),
            Mood.DUSTY to lines("A little dusty here... sip?"),
            Mood.PROUD to lines("One more to finish strong!", "We're doing great! Sip?"),
            Mood.CELEBRATING to lines("Pond full! You did it! 🎉"),
            Mood.SLEEPY to lines("Zzz..."),
        ),
        sassyBubble = lines("Snoozed again? 👀", "My pond has noticed... 💧", "Glass. Now. Please. 🥺"),
    )

    /** Every built-in line, for content checks. */
    internal fun allLines(): List<String> = (BUILT_IN.reminder.values.flatten() + BUILT_IN.sassy).map { it.text }

    internal fun allBubbles(): List<String> = (BUILT_IN.bubble.values.flatten() + BUILT_IN.sassyBubble).map { it.text }

    private fun calm(mood: Mood) = mood == Mood.SLEEPY || mood == Mood.CELEBRATING

    /** [snoozes] escalates the tone; after the first snooze, sassy lines take over (in order). */
    fun pick(
        mood: Mood,
        snoozes: Int = 0,
        random: Random = Random.Default,
        pack: MessagePack = BUILT_IN,
        sassy: Boolean = true,
    ): String {
        if (sassy && snoozes > 0 && !calm(mood)) {
            return pack.sassy[(snoozes - 1).coerceAtMost(pack.sassy.lastIndex)].text
        }
        return (pack.reminder[mood] ?: BUILT_IN.reminder.getValue(mood)).pickWeighted(random)
    }

    /**
     * Speech bubble for the peeking pet. After a long gap it says how long it's been; after
     * a snooze it gets a little sassy, like the notification.
     */
    fun bubble(
        mood: Mood,
        snoozes: Int = 0,
        minutesSinceLastDrink: Long? = null,
        random: Random = Random.Default,
        pack: MessagePack = BUILT_IN,
        sassy: Boolean = true,
    ): String {
        val moodLines = pack.bubble[mood] ?: BUILT_IN.bubble.getValue(mood)
        if (calm(mood)) return moodLines.pickWeighted(random)
        if (sassy && snoozes > 0) return pack.sassyBubble[(snoozes - 1).coerceAtMost(pack.sassyBubble.lastIndex)].text
        if (minutesSinceLastDrink != null && minutesSinceLastDrink >= LONG_GAP_MINUTES) return sinceLastGlass(minutesSinceLastDrink)
        return moodLines.pickWeighted(random)
    }

    /** "Almost 3 hours since your last glass!" / "2 hours since your last glass!" */
    internal fun sinceLastGlass(minutes: Long): String {
        val hours = minutes / 60
        return if (minutes % 60 >= 40) "Almost ${hours + 1} hours since your last glass! 💧"
        else "$hours hours since your last glass! 💧"
    }

    private const val LONG_GAP_MINUTES = 120L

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
