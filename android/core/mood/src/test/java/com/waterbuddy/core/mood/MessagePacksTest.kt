package com.waterbuddy.core.mood

import com.waterbuddy.core.model.Mood
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessagePacksTest {
    @Test
    fun everyMoodHasAShortBubble() {
        Mood.entries.forEach { m -> assertTrue(MessagePacks.bubble(m).isNotBlank()) }
        MessagePacks.allBubbles().forEach { assertTrue("\"$it\" is too long for the bubble", it.length <= 40) }
    }

    @Test
    fun aLongGapSaysHowLongItsBeen() {
        assertEquals("2 hours since your last glass! 💧", MessagePacks.bubble(Mood.THIRSTY, minutesSinceLastDrink = 130))
        assertEquals("Almost 3 hours since your last glass! 💧", MessagePacks.bubble(Mood.HAPPY, minutesSinceLastDrink = 165))
    }

    @Test
    fun aShortGapUsesTheMoodLine() {
        val line = MessagePacks.bubble(Mood.PLAYFUL, minutesSinceLastDrink = 30, random = Random(1))
        assertTrue(line in MessagePacks.allBubbles())
        assertTrue("since your last glass" !in line)
    }

    @Test
    fun snoozesGetSassierButNightAndGoalStayKind() {
        assertEquals("Snoozed again? 👀", MessagePacks.bubble(Mood.THIRSTY, snoozes = 1, minutesSinceLastDrink = 200))
        assertEquals("Glass. Now. Please. 🥺", MessagePacks.bubble(Mood.THIRSTY, snoozes = 9))
        assertEquals("Zzz...", MessagePacks.bubble(Mood.SLEEPY, snoozes = 3))
    }
}
