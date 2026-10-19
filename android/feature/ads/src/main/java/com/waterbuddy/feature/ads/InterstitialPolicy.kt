package com.waterbuddy.feature.ads

import com.waterbuddy.core.data.config.Ads
import java.time.LocalDate
import java.time.LocalDateTime

/** What sets off a full-screen ad (the admin panel picks which). */
enum class AdTrigger(val key: String) { DRINK("drink"), OPEN("open") }

/**
 * When a full-screen ad may show, as set in the admin panel: on a chosen trigger, every
 * [Ads.Interstitial.everyDrinks] drinks (for the drink trigger), at least
 * [Ads.Interstitial.minMinutesBetween] apart, at most [Ads.Interstitial.perDay] a day, and only in
 * the ad hours it follows (at most so many per time slot).
 */
data class InterstitialState(
    val drinksSince: Int = 0,
    /** When one showed today, oldest first. */
    val shownToday: List<LocalDateTime> = emptyList(),
    val day: LocalDate? = null,
) {
    /** A drink was logged on [today]. */
    fun afterDrink(today: LocalDate): InterstitialState = newDay(today).copy(drinksSince = drinksSince + 1)

    fun due(rules: Ads.Interstitial, trigger: AdTrigger, now: LocalDateTime): Boolean {
        if (trigger.key !in rules.triggers) return false
        val s = newDay(now.toLocalDate())
        if (trigger == AdTrigger.DRINK && s.drinksSince < rules.everyDrinks) return false
        if (s.shownToday.size >= rules.perDay) return false
        val last = s.shownToday.lastOrNull()
        if (last != null && last.plusMinutes(rules.minMinutesBetween.toLong()).isAfter(now)) return false
        return rules.timing.allows(now.toLocalTime(), s.shownToday.map { it.toLocalTime() })
    }

    fun shown(now: LocalDateTime): InterstitialState = newDay(now.toLocalDate()).let { it.copy(drinksSince = 0, shownToday = it.shownToday + now) }

    private fun newDay(today: LocalDate) = if (day == today) this else InterstitialState(drinksSince = drinksSince, day = today)
}
