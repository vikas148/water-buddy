package com.waterbuddy.feature.ads

import com.waterbuddy.core.data.config.Ads
import java.time.LocalDateTime
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InterstitialStateTest {
    private val day = LocalDateTime.of(2026, 10, 19, 0, 0)
    private fun at(h: Int, m: Int = 0) = day.withHour(h).withMinute(m)

    private val anyTime = Ads.Interstitial("unit", triggers = setOf("drink"), everyDrinks = 3, delaySeconds = 2, minMinutesBetween = 60, perDay = 2, timing = Ads.Timing())

    @Test
    fun everyFewDrinksNotTooOftenNotTooMany() {
        var s = InterstitialState().afterDrink(day.toLocalDate()).afterDrink(day.toLocalDate())
        assertFalse("two drinks aren't enough", s.due(anyTime, AdTrigger.DRINK, at(9)))
        s = s.afterDrink(day.toLocalDate())
        assertTrue(s.due(anyTime, AdTrigger.DRINK, at(9)))
        assertFalse("the app-open trigger is off", s.due(anyTime, AdTrigger.OPEN, at(9)))
        s = s.shown(at(9))

        repeat(3) { s = s.afterDrink(day.toLocalDate()) }
        assertFalse("too soon after the last one", s.due(anyTime, AdTrigger.DRINK, at(9, 30)))
        assertTrue(s.due(anyTime, AdTrigger.DRINK, at(10, 1)))
        s = s.shown(at(10, 1))

        repeat(6) { s = s.afterDrink(day.toLocalDate()) }
        assertFalse("the daily limit", s.due(anyTime, AdTrigger.DRINK, at(15)))
        // A new day starts the count again.
        assertTrue(s.afterDrink(day.toLocalDate().plusDays(1)).due(anyTime, AdTrigger.DRINK, at(9).plusDays(1)))
    }

    /** "2 a day, in the morning or at night": one per slot. */
    @Test
    fun oneInTheMorningOneAtNight() {
        val morning = Ads.Slot(LocalTime.of(7, 0), LocalTime.of(10, 0))
        val night = Ads.Slot(LocalTime.of(20, 0), LocalTime.of(23, 0))
        val rules = anyTime.copy(triggers = setOf("open"), minMinutesBetween = 5, timing = Ads.Timing(listOf(morning, night), perSlot = 1))
        var s = InterstitialState()
        assertFalse("not at lunch", s.due(rules, AdTrigger.OPEN, at(13)))
        assertTrue(s.due(rules, AdTrigger.OPEN, at(8)))
        s = s.shown(at(8))
        assertFalse("the morning's one is used", s.due(rules, AdTrigger.OPEN, at(9, 30)))
        assertTrue(s.due(rules, AdTrigger.OPEN, at(21)))
        s = s.shown(at(21))
        assertFalse(s.due(rules, AdTrigger.OPEN, at(22)))
        assertEquals(2, s.shownToday.size)
    }

    @Test
    fun timingFindsTheNextSlot() {
        val t = Ads.Timing(listOf(Ads.Slot(LocalTime.of(20, 0), LocalTime.of(23, 0)), Ads.Slot(LocalTime.of(7, 0), LocalTime.of(10, 0))), perSlot = 1)
        assertEquals(LocalTime.of(20, 0) to false, t.next(LocalTime.of(12, 0))?.let { it.first.from to it.second })
        assertEquals(LocalTime.of(7, 0) to true, t.next(LocalTime.of(23, 30))?.let { it.first.from to it.second })
        assertTrue("the last minute counts", t.open(LocalTime.of(10, 0, 45)))
        assertFalse(t.open(LocalTime.of(10, 1)))
    }
}
