package com.waterbuddy.feature.ads

import com.waterbuddy.core.data.config.Ads
import java.time.LocalDate

/**
 * When a full-screen ad may show after a drink is logged: every [Ads.Interstitial.everyDrinks]
 * drinks, at least [Ads.Interstitial.minMinutesBetween] apart, at most [Ads.Interstitial.perDay] a day.
 */
data class InterstitialState(val drinksSince: Int = 0, val lastShownAtMs: Long? = null, val shownToday: Int = 0, val day: LocalDate? = null) {
    /** A drink was logged on [today]. */
    fun afterDrink(today: LocalDate): InterstitialState = newDay(today).copy(drinksSince = drinksSince + 1)

    fun due(rules: Ads.Interstitial, nowMs: Long, today: LocalDate): Boolean {
        val s = newDay(today)
        return s.drinksSince >= rules.everyDrinks &&
            s.shownToday < rules.perDay &&
            (s.lastShownAtMs == null || nowMs - s.lastShownAtMs >= rules.minMinutesBetween * 60_000L)
    }

    fun shown(nowMs: Long, today: LocalDate): InterstitialState = newDay(today).copy(drinksSince = 0, lastShownAtMs = nowMs, shownToday = newDay(today).shownToday + 1)

    private fun newDay(today: LocalDate) = if (day == today) this else copy(shownToday = 0, day = today)
}
