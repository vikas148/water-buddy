package com.waterbuddy.feature.billing

import java.time.Period

/** One pricing phase of an offer, e.g. "7 days free" then "₹999 a year". */
data class Phase(val priceMicros: Long, val formattedPrice: String, val currency: String, val billingPeriod: String, val cycles: Int)

/** A subscription offer as Play returns it, without Play's classes, so plan choice is testable. */
data class Offer(val basePlanId: String, val offerId: String?, val offerToken: String, val tags: List<String>, val phases: List<Phase>)

/** A base plan (monthly or yearly) with the offer to buy it through. */
data class Plan(
    val basePlanId: String,
    val offerToken: String,
    /** The recurring price, as Play formats it for the user's country. */
    val price: String,
    val priceMicros: Long,
    val currency: String,
    /** Months per billing period: 1 for monthly, 12 for yearly. */
    val months: Int,
    /** Days of free trial before the first charge, 0 for none. */
    val trialDays: Int,
    /** Play's ProductDetails, needed to launch the purchase; kept as Any so this file stays Play-free. */
    val details: Any? = null,
) {
    val perMonthMicros: Long get() = priceMicros / months.coerceAtLeast(1)
}

/** A Droplet pack (a one-time Play product) with Play's price for the user's country. */
data class Pack(
    val productId: String,
    val droplets: Int,
    val price: String,
    val priceMicros: Long,
    val currency: String,
    val details: Any? = null,
)

/**
 * Droplet packs set up in Play Console (infra/README.md, section 9) and how many Droplets each adds.
 * The server has the same list (DROPLET_PACKS) and decides what is actually added.
 */
val PACK_DROPLETS = mapOf("droplets_500" to 500, "droplets_1200" to 1200, "droplets_3000" to 3000)

/**
 * One plan per base plan, longest first. Each uses the offer tagged [trialTag] (the user's variant in
 * the trial experiment) when Play offers it to them, otherwise the plain base plan. Play leaves out
 * trial offers the user isn't eligible for, such as someone who already had a trial.
 */
fun choosePlans(offers: List<Offer>, trialTag: String?): List<Plan> =
    offers.groupBy { it.basePlanId }.mapNotNull { (basePlan, list) ->
        val offer = list.firstOrNull { trialTag != null && trialTag in it.tags }
            ?: list.firstOrNull { it.offerId == null }
            ?: list.first()
        val recurring = offer.phases.lastOrNull() ?: return@mapNotNull null
        val trial = offer.phases.filter { it.priceMicros == 0L }.sumOf { days(it.billingPeriod) * it.cycles.coerceAtLeast(1) }
        Plan(
            basePlanId = basePlan,
            offerToken = offer.offerToken,
            price = recurring.formattedPrice,
            priceMicros = recurring.priceMicros,
            currency = recurring.currency,
            months = months(recurring.billingPeriod),
            trialDays = trial,
        )
    }.sortedByDescending { it.months }

/** "P1Y" → 12, "P1M" → 1, "P3M" → 3 (ISO 8601 billing periods from Play). */
internal fun months(period: String): Int = runCatching { Period.parse(period).toTotalMonths().toInt() }.getOrDefault(1).coerceAtLeast(1)

/** "P7D" → 7, "P1W" → 7, "P1M" → 30. */
internal fun days(period: String): Int = runCatching {
    val p = Period.parse(period)
    (p.toTotalMonths() * 30 + p.days).toInt()
}.getOrDefault(0)

/** How much cheaper per month [plan] is than [than], in whole percent (0 if it isn't). */
fun savingPercent(plan: Plan, than: Plan): Int {
    if (than.perMonthMicros <= 0 || plan.perMonthMicros >= than.perMonthMicros) return 0
    // Rounded down, so the paywall never claims more than the real saving.
    return ((than.perMonthMicros - plan.perMonthMicros) * 100 / than.perMonthMicros).toInt()
}
