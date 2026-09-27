package com.waterbuddy.core.network

import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST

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
}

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
)

@Serializable data class RemindersDto(val snoozeMinutes: Int = 10)

@Serializable
data class SettingsDto(
    val minSupportedVersion: Int = 1,
    val maintenance: MaintenanceDto = MaintenanceDto(),
    val goal: GoalDto = GoalDto(),
    val reminders: RemindersDto = RemindersDto(),
)

/** GET /v1/config. Every part has defaults so an older or partial response still parses. */
@Serializable
data class ConfigDto(
    val flags: Map<String, Boolean> = emptyMap(),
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
