package com.waterbuddy.core.data.config

import com.waterbuddy.core.model.Activity
import com.waterbuddy.core.model.Climate
import com.waterbuddy.core.model.Mood
import com.waterbuddy.core.mood.GoalFormula
import com.waterbuddy.core.mood.Line
import com.waterbuddy.core.mood.MessagePack
import com.waterbuddy.core.mood.MessagePacks
import com.waterbuddy.core.network.AdSlotDto
import com.waterbuddy.core.network.ConfigDto
import com.waterbuddy.core.network.LineDto
import java.io.File
import java.time.LocalTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Features the admin panel can turn off (or roll out) without a release. [default] applies
 * until the app has fetched its config once, so a brand-new install offline behaves sensibly.
 */
enum class Flag(val key: String, val default: Boolean) {
    PEEK_OVERLAY("peek_overlay", true),
    SASSY_MESSAGES("sassy_messages", true),
    ART_UPDATES("art_updates", true),
    FRIENDS("friends", false),
    COLLECTION("collection", false),
}

/** Premium: from a Play subscription or a promo granted in the admin panel. [gift]: why a promo was given ("waitlist"). */
data class Premium(
    val active: Boolean = false,
    val until: String? = null,
    val plan: String? = null,
    val inTrial: Boolean = false,
    val autoRenew: Boolean = false,
    val gift: String? = null,
)

/**
 * The ads this user gets, set on the admin panel's Ads page (where, which kinds, how often). None
 * until the app has fetched its config, and never for Premium.
 */
data class Ads(
    val rewarded: Rewarded? = null,
    val banner: Banner? = null,
    val interstitial: Interstitial? = null,
) {
    val show: Boolean get() = rewarded != null || banner != null || interstitial != null

    /** A time of day, [from] to [to] (both minutes included), in the phone's own time. */
    data class Slot(val from: LocalTime, val to: LocalTime) {
        operator fun contains(t: LocalTime): Boolean {
            val m = LocalTime.of(t.hour, t.minute)
            return !m.isBefore(from) && !m.isAfter(to)
        }
    }

    /** Only in these [slots] (empty: any time), at most [perSlot] per slot (0: no limit). */
    data class Timing(val slots: List<Slot> = emptyList(), val perSlot: Int = 0) {
        fun slotAt(t: LocalTime): Slot? = slots.firstOrNull { t in it }
        fun open(t: LocalTime): Boolean = slots.isEmpty() || slotAt(t) != null

        /** The next slot to start after [t], and whether that's tomorrow. Null without slots. */
        fun next(t: LocalTime): Pair<Slot, Boolean>? {
            if (slots.isEmpty()) return null
            val sorted = slots.sortedBy { it.from }
            return sorted.firstOrNull { it.from.isAfter(t) }?.let { it to false } ?: (sorted.first() to true)
        }

        /** Whether one more may show at [now], given the times one already showed today. */
        fun allows(now: LocalTime, shownToday: List<LocalTime>): Boolean {
            if (slots.isEmpty()) return true
            val slot = slotAt(now) ?: return false
            return perSlot <= 0 || shownToday.count { it in slot } < perSlot
        }
    }

    data class Rewarded(
        val adUnitId: String,
        val droplets: Int,
        val perDay: Int,
        val remainingToday: Int,
        val minSecondsBetween: Int,
        val screens: Set<String>,
        val timing: Timing,
    )

    data class Banner(val adUnitId: String, val screens: Set<String>, val timing: Timing)

    data class Interstitial(
        val adUnitId: String,
        /** "drink" (after logging drinks on Home) and/or "open" (when the app opens). */
        val triggers: Set<String>,
        val everyDrinks: Int,
        val delaySeconds: Int,
        val minMinutesBetween: Int,
        val perDay: Int,
        val timing: Timing,
    )
}

/** What the app reads from GET /v1/config, with the built-in values filled in for anything missing. */
data class RemoteConfig(
    private val flags: Map<String, Boolean> = emptyMap(),
    /** This user's variant in each running experiment (see the admin panel's Experiments). */
    val experiments: Map<String, String> = emptyMap(),
    val premium: Premium = Premium(),
    val ads: Ads = Ads(),
    /** Builds below this version code must update. */
    val minSupportedVersion: Int = 1,
    /** Shown on the home screen while not null. */
    val maintenanceMessage: String? = null,
    val goal: GoalFormula = GoalFormula.DEFAULT,
    val snoozeMinutes: Int = 10,
    val messages: MessagePack = MessagePacks.BUILT_IN,
) {
    fun isOn(flag: Flag): Boolean = flags[flag.key] ?: flag.default

    companion object {
        val DEFAULT = RemoteConfig()

        fun from(dto: ConfigDto): RemoteConfig {
            val s = dto.config
            fun lines(list: List<LineDto>) = list.map { Line(it.text, it.weight) }
            fun byMood(map: Map<String, List<LineDto>>) =
                map.mapNotNull { (k, v) -> enumOrNull<Mood>(k)?.let { it to lines(v) } }.toMap()
            val defaults = GoalFormula.DEFAULT
            return RemoteConfig(
                flags = dto.flags,
                experiments = dto.experiments,
                premium = dto.premium.let { Premium(it.premium, it.until, it.plan, it.inTrial, it.autoRenew, it.gift) },
                ads = dto.ads.takeIf { it.show && !dto.premium.premium }?.let { a ->
                    fun timing(slots: List<AdSlotDto>, perSlot: Int) = Ads.Timing(
                        slots = slots.mapNotNull { s ->
                            runCatching { Ads.Slot(LocalTime.parse(s.from), LocalTime.parse(s.to)) }.getOrNull()?.takeIf { it.from.isBefore(it.to) }
                        },
                        perSlot = perSlot.coerceAtLeast(0),
                    )
                    Ads(
                        rewarded = a.rewarded?.takeIf { it.adUnitId.isNotBlank() && it.screens.isNotEmpty() }?.let {
                            Ads.Rewarded(it.adUnitId, it.droplets, it.perDay, it.remainingToday, it.minSecondsBetween.coerceAtLeast(10), it.screens.toSet(), timing(it.slots, it.perSlot))
                        },
                        banner = a.banner?.takeIf { it.adUnitId.isNotBlank() && it.screens.isNotEmpty() }?.let {
                            Ads.Banner(it.adUnitId, it.screens.toSet(), timing(it.slots, it.perSlot))
                        },
                        interstitial = a.interstitial?.takeIf { it.adUnitId.isNotBlank() && it.triggers.isNotEmpty() }?.let {
                            Ads.Interstitial(
                                adUnitId = it.adUnitId,
                                triggers = it.triggers.toSet(),
                                everyDrinks = it.everyDrinks.coerceAtLeast(1),
                                delaySeconds = it.delaySeconds.coerceIn(0, 30),
                                minMinutesBetween = it.minMinutesBetween.coerceAtLeast(5),
                                perDay = it.perDay.coerceAtLeast(1),
                                timing = timing(it.slots, it.perSlot),
                            )
                        },
                    )
                } ?: Ads(),
                minSupportedVersion = s.minSupportedVersion,
                maintenanceMessage = s.maintenance.message.trim().takeIf { s.maintenance.enabled && it.isNotEmpty() },
                goal = GoalFormula(
                    mlPerKg = s.goal.mlPerKg,
                    defaultMl = s.goal.defaultMl,
                    activityMl = defaults.activityMl + s.goal.activityMl.mapNotNull { (k, v) -> enumOrNull<Activity>(k)?.let { it to v } },
                    climateMl = defaults.climateMl + s.goal.climateMl.mapNotNull { (k, v) -> enumOrNull<Climate>(k)?.let { it to v } },
                    exerciseMlPerMin = s.goal.exerciseMlPerMin,
                    pregnancyMl = s.goal.pregnancyMl,
                    breastfeedingMl = s.goal.breastfeedingMl,
                    minMl = s.goal.minMl,
                    maxMl = s.goal.maxMl.coerceAtLeast(s.goal.minMl + 500),
                ),
                snoozeMinutes = s.reminders.snoozeMinutes.coerceIn(1, 120),
                messages = MessagePacks.BUILT_IN.withOverrides(
                    reminder = byMood(dto.messages.reminder),
                    sassy = lines(dto.messages.sassy),
                    bubble = byMood(dto.messages.bubble),
                    sassyBubble = lines(dto.messages.sassyBubble),
                ),
            )
        }

        private inline fun <reified T : Enum<T>> enumOrNull(name: String): T? = runCatching { enumValueOf<T>(name) }.getOrNull()
    }
}

@Serializable
internal data class StoredConfig(val etag: String? = null, val config: ConfigDto = ConfigDto())

/** The last config from the server, on disk, so the app starts with it even offline. */
class ConfigStore(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true }

    internal fun load(): StoredConfig? = try {
        if (file.isFile) json.decodeFromString(StoredConfig.serializer(), file.readText()) else null
    } catch (e: Exception) {
        null // unreadable: use the built-in values until the next fetch
    }

    val etag: String? get() = load()?.etag

    fun current(): RemoteConfig = load()?.let { RemoteConfig.from(it.config) } ?: RemoteConfig.DEFAULT

    fun save(etag: String?, config: ConfigDto): RemoteConfig {
        file.parentFile?.mkdirs()
        val temp = File(file.path + ".tmp")
        temp.writeText(json.encodeToString(StoredConfig.serializer(), StoredConfig(etag, config)))
        if (!temp.renameTo(file)) {
            file.delete()
            temp.renameTo(file)
        }
        return RemoteConfig.from(config)
    }

    fun clear() {
        file.delete()
    }
}
