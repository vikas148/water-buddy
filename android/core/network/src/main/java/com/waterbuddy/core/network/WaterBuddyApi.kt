package com.waterbuddy.core.network

import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/** Mirrors backend /v1 routes. The Firebase ID token is attached by [AuthInterceptor]. */
interface WaterBuddyApi {
    @POST("v1/auth/session") suspend fun createSession(@Body body: SessionRequest): SessionResponse
    @POST("v1/logs:batch") suspend fun uploadLogs(@Body body: LogBatch): LogBatchResult

    /** 304 (empty body) when [etag] still matches. Version, region and language feed flag targeting. */
    @GET("v1/config")
    suspend fun config(
        @Header("If-None-Match") etag: String?,
        @Header("X-App-Version") appVersion: Int,
        @Header("X-Country") country: String?,
        @Header("Accept-Language") language: String,
    ): Response<ConfigDto>

    /** Deletes the account and all its data (Google Play's account deletion rule). */
    @DELETE("v1/me") suspend fun deleteAccount()

    /** Name, goal and day times, so friends see progress and nudges respect quiet hours. */
    @PATCH("v1/me") suspend fun updateProfile(@Body body: ProfileDto)

    @GET("v1/me") suspend fun me(): MeDto

    /** Drinks on the server, newest first, 500 a page (restoring a new phone). */
    @GET("v1/logs") suspend fun logs(@Query("before") before: String?): LogsPageDto

    @POST("v1/devices") suspend fun registerDevice(@Body body: DeviceDto)

    @GET("v1/friends") suspend fun friends(): List<FriendDto>
    @GET("v1/friends/me") suspend fun friendMe(): FriendMeDto
    @POST("v1/friends") suspend fun addFriend(@Body body: AddFriendDto): FriendDto
    @DELETE("v1/friends/{id}") suspend fun removeFriend(@Path("id") id: String)
    @POST("v1/friends/{id}/block") suspend fun blockFriend(@Path("id") id: String)
    @POST("v1/friends/{id}/report") suspend fun reportFriend(@Path("id") id: String, @Body body: ReportDto)
    @POST("v1/friends/{id}/nudge") suspend fun nudge(@Path("id") id: String): NudgeResultDto
    @GET("v1/friends/{id}/pond") suspend fun sharedPond(@Path("id") id: String): SharedPondDto

    @GET("v1/pets") suspend fun collection(): CollectionDto
    @POST("v1/pets/{slug}/adopt") suspend fun adopt(@Path("slug") slug: String): CollectionDto
    @POST("v1/pets/{slug}/activate") suspend fun activate(@Path("slug") slug: String): CollectionDto
    /** The free first buddy picked at sign-up. */
    @POST("v1/pets/{slug}/starter") suspend fun pickStarter(@Path("slug") slug: String): CollectionDto
    @POST("v1/pets/{slug}/place") suspend fun place(@Path("slug") slug: String, @Body body: PlaceDto): CollectionDto

    /** After a Play purchase or restore: the server checks it with Google and grants Premium. */
    @POST("v1/campaigns/{id}/opened") suspend fun campaignOpened(@Path("id") id: String)
    @POST("v1/billing/verify") suspend fun verifyPurchase(@Body body: VerifyPurchaseDto): PremiumDto
    @POST("v1/billing/verify-product") suspend fun verifyProduct(@Body body: VerifyPurchaseDto): ProductGrantDto

    /** A rewarded ad was watched to the end: its Droplets (429 once today's are used up). */
    @POST("v1/ads/reward") suspend fun adReward(): AdRewardDto
}

/** The ads this user gets, from the admin panel's Ads page; none for Premium. */
@Serializable
data class AdsDto(
    val show: Boolean = false,
    val rewarded: RewardedAdDto? = null,
    val banner: BannerAdDto? = null,
    val interstitial: InterstitialAdDto? = null,
)

/** A time of day ads may show, "HH:MM" to "HH:MM" in the phone's own time, both minutes included. */
@Serializable data class AdSlotDto(val from: String, val to: String)

/** [slots]: only at these times (empty: any time); [perSlot]: at most this many per slot (0: no limit). */
@Serializable
data class RewardedAdDto(
    val adUnitId: String,
    val droplets: Int = 0,
    val perDay: Int = 0,
    val remainingToday: Int = 0,
    val minSecondsBetween: Int = 30,
    val screens: List<String> = listOf("shop", "collection"),
    val slots: List<AdSlotDto> = emptyList(),
    val perSlot: Int = 0,
)

@Serializable
data class BannerAdDto(val adUnitId: String, val screens: List<String> = emptyList(), val slots: List<AdSlotDto> = emptyList(), val perSlot: Int = 0)

@Serializable
data class InterstitialAdDto(
    val adUnitId: String,
    val triggers: List<String> = listOf("drink"),
    val everyDrinks: Int = 4,
    val delaySeconds: Int = 2,
    val minMinutesBetween: Int = 60,
    val perDay: Int = 3,
    val slots: List<AdSlotDto> = emptyList(),
    val perSlot: Int = 0,
)
@Serializable data class AdRewardDto(val granted: Int = 0, val droplets: Int = 0, val remainingToday: Int = 0)

@Serializable data class PlaceDto(val on: Boolean)

/** Only the fields that are set are changed. */
@Serializable
data class ProfileDto(
    val name: String? = null,
    val tz: String? = null,
    val goalMl: Int? = null,
    val wakeTime: String? = null,
    val sleepTime: String? = null,
    val weightKg: Double? = null,
    val activity: String? = null,
    val overlayMode: String? = null,
    val sex: String? = null,
    val birthYear: Int? = null,
    val heightCm: Double? = null,
    val exerciseMinWeek: Int? = null,
    val climate: String? = null,
    /** Where the person lives, once they've picked it (ISO 3166 code). */
    val country: String? = null,
)

/** GET /v1/me: the profile on the server, restored when an existing account signs in on a new phone. */
@Serializable
data class MeDto(
    val id: String,
    val name: String? = null,
    val goalMl: Int? = null,
    val wakeTime: String? = null,
    val sleepTime: String? = null,
    val weightKg: Double? = null,
    val activity: String? = null,
    val overlayMode: String? = null,
    val sex: String? = null,
    val birthYear: Int? = null,
    val heightCm: Double? = null,
    val exerciseMinWeek: Int? = null,
    val climate: String? = null,
    val country: String? = null,
    /** True when [country] was picked in the app; otherwise it's the server's guess. */
    val countryChosen: Boolean = false,
    val email: String? = null,
    val starterPet: String? = null,
)

@Serializable data class LogsPageDto(val logs: List<LogDto> = emptyList(), val nextBefore: String? = null)

@Serializable data class DeviceDto(val token: String, val appVersion: String? = null, val osVersion: String? = null)

@Serializable
data class FriendDto(
    val id: String,
    val name: String,
    val pet: String = "koi",
    val todayMl: Int = 0,
    val goalMl: Int = 2000,
    val percent: Int = 0,
    /** ISO time; null when a nudge can be sent now. */
    val canNudgeAt: String? = null,
    val nudgedMeAt: String? = null,
)

@Serializable data class FriendMeDto(val code: String, val name: String? = null)

@Serializable
data class PondSideDto(val name: String, val pet: String = "koi", val ml: Int = 0, val goalMl: Int = 2000, val percent: Int = 0)

/** A pond two friends share: [level] is the lower of the two percentages. */
@Serializable
data class SharedPondDto(val me: PondSideDto, val friend: PondSideDto, val level: Int, val streak: StreakDto = StreakDto())
@Serializable data class AddFriendDto(val code: String)
@Serializable data class ReportDto(val reason: String, val details: String? = null, val block: Boolean = false)
@Serializable data class NudgeResultDto(val sent: Boolean, val delivered: Boolean = false)

/** Error bodies from the API: a readable message, and for 429 how long to wait. */
@Serializable data class ApiErrorDto(val message: String? = null, val retryAfterSeconds: Int? = null)

@Serializable data class StreakDto(val current: Int = 0, val best: Int = 0)
@Serializable data class DropletRulesDto(val mlPerDroplet: Int = 250, val maxPerDay: Int = 12, val goalBonus: Int = 5)

@Serializable
data class PetDto(
    val slug: String,
    /** "buddy" or "decor" (pond decoration). */
    val kind: String = "buddy",
    val name: String,
    val youngName: String? = null,
    val description: String = "",
    val rarity: String = "common",
    val price: Int = 0,
    val premiumOnly: Boolean = false,
    val evolvesAtStreak: Int? = null,
    /** Can be picked for free at sign-up. */
    val starter: Boolean = false,
    val owned: Boolean = false,
    /** Decorations only: switched on in the pond. */
    val placed: Boolean = false,
)

@Serializable
data class CollectionDto(
    val droplets: Int = 0,
    val rules: DropletRulesDto = DropletRulesDto(),
    val streak: StreakDto = StreakDto(),
    val active: String = "koi",
    /** Decorations switched on in the pond. */
    val decor: List<String> = emptyList(),
    val pets: List<PetDto> = emptyList(),
    /** The free first buddy, once picked. */
    val starterPet: String? = null,
)

@Serializable
data class LineDto(val text: String, val weight: Int = 1)

@Serializable
data class MessagesDto(
    val reminder: Map<String, List<LineDto>> = emptyMap(),
    val sassy: List<LineDto> = emptyList(),
    val bubble: Map<String, List<LineDto>> = emptyMap(),
    val sassyBubble: List<LineDto> = emptyList(),
)

@Serializable data class MaintenanceDto(val enabled: Boolean = false, val message: String = "")

@Serializable
data class GoalDto(
    val mlPerKg: Int = 35,
    val defaultMl: Int = 2000,
    val activityMl: Map<String, Int> = emptyMap(),
    val climateMl: Map<String, Int> = emptyMap(),
    val exerciseMlPerMin: Int = 10,
    val pregnancyMl: Int = 300,
    val breastfeedingMl: Int = 700,
    val minMl: Int = 1200,
    val maxMl: Int = 5000,
)

@Serializable data class RemindersDto(val snoozeMinutes: Int = 10)

@Serializable
data class SettingsDto(
    val minSupportedVersion: Int = 1,
    val maintenance: MaintenanceDto = MaintenanceDto(),
    val goal: GoalDto = GoalDto(),
    val reminders: RemindersDto = RemindersDto(),
)

/** Premium status from the server (Play subscription or promo). */
@Serializable
data class PremiumDto(
    val premium: Boolean = false,
    val until: String? = null,
    val source: String? = null,
    val plan: String? = null,
    val state: String? = null,
    val inTrial: Boolean = false,
    val autoRenew: Boolean = false,
    /** Promo Premium given as a gift: "waitlist" for the free month for joining before launch. */
    val gift: String? = null,
)

/** A checked Droplet pack: how many Droplets it just added (0 if already added) and the new balance. */
@Serializable
data class ProductGrantDto(val granted: Int = 0, val pending: Boolean = false, val droplets: Int = 0)

@Serializable
data class VerifyPurchaseDto(val productId: String, val purchaseToken: String, val priceMicros: Long? = null, val currency: String? = null)

/** GET /v1/config. Every part has defaults so an older or partial response still parses. */
@Serializable
data class ConfigDto(
    val flags: Map<String, Boolean> = emptyMap(),
    val experiments: Map<String, String> = emptyMap(),
    val premium: PremiumDto = PremiumDto(),
    val ads: AdsDto = AdsDto(),
    val config: SettingsDto = SettingsDto(),
    val messages: MessagesDto = MessagesDto(),
)

@Serializable data class SessionRequest(val tz: String? = null)
@Serializable data class SessionResponse(val userId: String)

@Serializable
data class LogDto(
    val id: String,
    val amountMl: Int,
    val loggedAt: String,
    val source: String,
    val deleted: Boolean = false,
)

@Serializable data class LogBatch(val logs: List<LogDto>)

/** Both lists are final answers: accepted rows are stored, rejected rows never will be. */
@Serializable data class LogBatchResult(val accepted: List<String>, val rejected: List<String> = emptyList())
