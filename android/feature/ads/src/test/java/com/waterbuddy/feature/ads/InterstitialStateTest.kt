package com.waterbuddy.feature.ads

import com.waterbuddy.core.data.config.Ads
import java.time.LocalDate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InterstitialStateTest {
    private val rules = Ads.Interstitial("unit", everyDrinks = 3, minMinutesBetween = 60, perDay = 2)
    private val today = LocalDate.of(2026, 10, 19)
    private val minute = 60_000L

    @Test
    fun everyFewDrinksNotTooOftenNotTooMany() {
        var s = InterstitialState()
        var now = 0L
        s = s.afterDrink(today).afterDrink(today)
        assertFalse("two drinks aren't enough", s.due(rules, now, today))
        s = s.afterDrink(today)
        assertTrue(s.due(rules, now, today))
        s = s.shown(now, today)

        // Three more drinks, but within the hour.
        repeat(3) { s = s.afterDrink(today) }
        now += 30 * minute
        assertFalse("too soon after the last one", s.due(rules, now, today))
        now += 31 * minute
        assertTrue(s.due(rules, now, today))
        s = s.shown(now, today)

        // That's two today: no more, however many drinks.
        repeat(6) { s = s.afterDrink(today) }
        now += 120 * minute
        assertFalse("the daily limit", s.due(rules, now, today))

        // A new day starts the count again.
        val tomorrow = today.plusDays(1)
        assertTrue(s.afterDrink(tomorrow).due(rules, now + 600 * minute, tomorrow))
    }
}
