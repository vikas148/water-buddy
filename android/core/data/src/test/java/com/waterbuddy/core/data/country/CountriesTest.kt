package com.waterbuddy.core.data.country

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CountriesTest {
    @Test
    fun takesTheFirstRealCountryCode() {
        // The time zone's region ("001" is the world, for UTC), then SIM, network and language.
        assertEquals("IN", Countries.firstCode("001", " in ", "us", "US"))
        assertEquals("US", Countries.firstCode(null, "", "us"))
        assertNull(Countries.firstCode(null, "", "419", "x"))
    }

    @Test
    fun namesAndFlags() {
        val india = Countries.named("in", Locale.ENGLISH)!!
        assertEquals("IN", india.code)
        assertEquals("India", india.name)
        assertEquals("🇮🇳 India", india.label)
        assertNull(Countries.named("India", Locale.ENGLISH))
    }

    @Test
    fun listsEveryCountryByNameAndFindsThem() {
        val all = Countries.all(Locale.ENGLISH)
        assertTrue(all.size > 240)
        // Sorted the way people read names: Åland Islands comes right after Afghanistan, not after Zimbabwe.
        assertEquals(listOf("AF", "AX", "AL"), all.map { it.code }.take(3))
        assertEquals(listOf("IO", "IN"), Countries.search(all, "indi").map { it.code })
        assertTrue(Countries.search(all, "united").map { it.code }.containsAll(listOf("GB", "US", "AE")))
        assertTrue("DE" in Countries.search(all, "de").map { it.code })
        assertEquals(all, Countries.search(all, "  "))
    }
}
