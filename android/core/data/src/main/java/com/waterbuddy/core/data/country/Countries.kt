package com.waterbuddy.core.data.country

import android.content.Context
import android.telephony.TelephonyManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.text.Collator
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** A country people can pick: its ISO 3166 code ("IN") and its name in the phone's language. */
data class Country(val code: String, val name: String) {
    /** "🇮🇳": the two regional indicator letters, which phones draw as the flag. */
    val flag: String get() = buildString { code.forEach { appendCodePoint(0x1F1E6 + (it - 'A')) } }

    val label: String get() = "$flag $name"
}

object Countries {
    /** Every country, sorted by name the way the phone's language sorts. */
    fun all(locale: Locale = Locale.getDefault()): List<Country> {
        val collator = Collator.getInstance(locale)
        return Locale.getISOCountries().mapNotNull { named(it, locale) }.sortedWith { a, b -> collator.compare(a.name, b.name) }
    }

    fun named(code: String, locale: Locale = Locale.getDefault()): Country? {
        val upper = code.uppercase(Locale.ROOT)
        if (!isCode(upper)) return null
        val name = Locale.Builder().setRegion(upper).build().getDisplayCountry(locale)
        return Country(upper, name.ifBlank { upper })
    }

    /** Countries whose name or code matches what was typed; everything for a blank query. */
    fun search(all: List<Country>, query: String): List<Country> {
        val q = query.trim()
        if (q.isEmpty()) return all
        return all.filter { it.name.contains(q, ignoreCase = true) || it.code.equals(q, ignoreCase = true) }
    }

    /** The first candidate that is a two-letter country code (not "001", the world, or blank), uppercased. */
    fun firstCode(vararg candidates: String?): String? =
        candidates.map { it?.trim()?.uppercase(Locale.ROOT) }.firstOrNull { it != null && isCode(it) }

    private fun isCode(s: String) = s.length == 2 && s.all { it in 'A'..'Z' }
}

/**
 * Where the person lives, as far as the phone can tell: it fills in the country question, and is what
 * the app reports until they answer it. The time zone's country comes first (the server works it out
 * the same way): it's set by the mobile network, and unlike the language setting it isn't "United
 * States" on phones far from the US. Then the SIM's country, the network's, and the language setting.
 */
@Singleton
class CountryGuess @Inject constructor(@ApplicationContext private val context: Context) {
    fun guess(): String? {
        val phone = context.getSystemService(TelephonyManager::class.java)
        return Countries.firstCode(
            runCatching { android.icu.util.TimeZone.getRegion(ZoneId.systemDefault().id) }.getOrNull(),
            runCatching { phone?.simCountryIso }.getOrNull(),
            runCatching { phone?.networkCountryIso }.getOrNull(),
            Locale.getDefault().country,
        )
    }
}
