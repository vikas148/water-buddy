package com.waterbuddy.core.mood

import com.waterbuddy.core.model.Mood
import com.waterbuddy.core.model.TimeOfDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodEngineTest {
    private fun mood(time: TimeOfDay, percent: Int, behind: Boolean) =
        MoodEngine.mood(time, percent, behind, streak = 0, minutesSinceLastNudge = null)

    @Test
    fun followsTheDayArc() {
        assertEquals(Mood.TIRED, mood(TimeOfDay.WAKE_UP, 0, behind = false))
        assertEquals(Mood.FOOD_COMA, mood(TimeOfDay.AFTER_LUNCH, 40, behind = false))
        assertEquals(Mood.PLAYFUL, mood(TimeOfDay.AFTERNOON, 55, behind = false))
        assertEquals(Mood.PROUD, mood(TimeOfDay.EVENING, 80, behind = false))
        assertEquals(Mood.SLEEPY, mood(TimeOfDay.NIGHT, 100, behind = false))
    }

    @Test
    fun behindScheduleMakesOlliThirstyAndGoalMakesOlliCelebrate() {
        assertEquals(Mood.THIRSTY, mood(TimeOfDay.AFTERNOON, 20, behind = true))
        assertEquals(Mood.CELEBRATING, mood(TimeOfDay.AFTERNOON, 100, behind = false))
    }

    @Test
    fun everyMoodHasMessagesAndATitle() {
        Mood.entries.forEach { m ->
            assertTrue(MessagePacks.pick(m).isNotBlank())
            assertTrue(MessagePacks.title(m, "Olli").startsWith("Olli"))
        }
    }

    @Test
    fun noMessageSaysOlliIsHurt() {
        val banned = listOf("faint", "die", "dying", "dead", "sick", "hurt")
        (MessagePacks.allLines() + MessagePacks.allBubbles()).forEach { line -> banned.forEach { word -> assertTrue("\"$line\" breaks the pets-never-suffer rule", word !in line.lowercase()) } }
    }
}
