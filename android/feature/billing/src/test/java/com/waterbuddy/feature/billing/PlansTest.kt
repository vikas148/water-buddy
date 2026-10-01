package com.waterbuddy.feature.billing

import org.junit.Assert.assertEquals
import org.junit.Test

class PlansTest {
    private fun phase(micros: Long, period: String, cycles: Int = 0) = Phase(micros, if (micros == 0L) "Free" else "₹${micros / 1_000_000}", "INR", period, cycles)

    private val monthly = Offer("monthly", null, "m-base", emptyList(), listOf(phase(99_000_000, "P1M")))
    private val yearly = Offer("yearly", null, "y-base", emptyList(), listOf(phase(799_000_000, "P1Y")))
    private val yearly7 = Offer("yearly", "trial7", "y-7", listOf("trial-7d"), listOf(phase(0, "P1W", 1), phase(799_000_000, "P1Y")))
    private val yearly14 = Offer("yearly", "trial14", "y-14", listOf("trial-14d"), listOf(phase(0, "P14D", 1), phase(799_000_000, "P1Y")))

    @Test
    fun `picks the offer tagged with the experiment variant`() {
        val plans = choosePlans(listOf(monthly, yearly, yearly7, yearly14), trialTag = "trial-14d")
        assertEquals(listOf("yearly", "monthly"), plans.map { it.basePlanId })
        assertEquals("y-14", plans[0].offerToken)
        assertEquals(14, plans[0].trialDays)
        assertEquals(12, plans[0].months)
        assertEquals("m-base", plans[1].offerToken)
        assertEquals(0, plans[1].trialDays)
    }

    @Test
    fun `falls back to the base plan when the trial isn't offered`() {
        // Play leaves out trials the user already used.
        val plans = choosePlans(listOf(monthly, yearly), trialTag = "trial-7d")
        assertEquals("y-base", plans[0].offerToken)
        assertEquals(0, plans[0].trialDays)
    }

    @Test
    fun `without a variant uses the base plan`() {
        val plans = choosePlans(listOf(yearly7, yearly), trialTag = null)
        assertEquals("y-base", plans.single().offerToken)
    }

    @Test
    fun `week trial counts as seven days`() {
        assertEquals(7, choosePlans(listOf(yearly7), "trial-7d").single().trialDays)
    }

    @Test
    fun `yearly saving against monthly`() {
        val (y, m) = choosePlans(listOf(monthly, yearly), null)
        // 799/12 = 66.58 a month against 99: 32% less.
        assertEquals(32, savingPercent(y, m))
        assertEquals(0, savingPercent(m, y))
    }

    @Test
    fun `pack savings compare the price of one Droplet with the smallest pack`() {
        val small = Pack("droplets_500", 500, "₹49", 49_000_000, "INR")
        val mid = Pack("droplets_1200", 1200, "₹99", 99_000_000, "INR")
        val big = Pack("droplets_3000", 3000, "₹199", 199_000_000, "INR")
        assertEquals(0, savingPercent(small, small))
        assertEquals(16, savingPercent(mid, small))
        assertEquals(32, savingPercent(big, small))
        // Different currencies can't be compared.
        assertEquals(0, savingPercent(big.copy(currency = "USD"), small))
    }
}
