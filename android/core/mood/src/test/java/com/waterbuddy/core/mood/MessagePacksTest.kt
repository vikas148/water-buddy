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

    @Test
    fun serverLinesReplaceBuiltInOnesMoodByMood() {
        val pack = MessagePacks.BUILT_IN.withOverrides(
            reminder = mapOf(Mood.HAPPY to listOf(Line("From the admin panel"))),
            sassy = listOf(Line("Server sass")),
        )
        assertEquals("From the admin panel", MessagePacks.pick(Mood.HAPPY, pack = pack))
        assertTrue(MessagePacks.pick(Mood.THIRSTY, pack = pack) in MessagePacks.allLines()) // not sent: built in
        assertEquals("Server sass", MessagePacks.pick(Mood.HAPPY, snoozes = 3, pack = pack))
    }

    @Test
    fun linesWithWeightZeroNeverComeUpAndEmptyOverridesAreIgnored() {
        val pack = MessagePacks.BUILT_IN.withOverrides(
            reminder = mapOf(Mood.HAPPY to listOf(Line("never", weight = 0), Line("always", weight = 3))),
            bubble = mapOf(Mood.HAPPY to listOf(Line("off", weight = 0))),
        )
        repeat(20) { assertEquals("always", MessagePacks.pick(Mood.HAPPY, random = Random(it), pack = pack)) }
        assertTrue(MessagePacks.bubble(Mood.HAPPY, pack = pack) in MessagePacks.allBubbles())
    }

    @Test
    fun turningSassyOffKeepsTheNormalLines() {
        val line = MessagePacks.pick(Mood.THIRSTY, snoozes = 2, sassy = false)
        assertTrue(line in MessagePacks.BUILT_IN.reminder.getValue(Mood.THIRSTY).map { it.text })
    }
}
