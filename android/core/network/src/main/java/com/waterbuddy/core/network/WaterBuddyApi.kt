package com.waterbuddy.core.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST

/** Mirrors backend /v1 routes. The Firebase ID token is attached by [AuthInterceptor]. */
interface WaterBuddyApi {
    @POST("v1/auth/session") suspend fun createSession(@Body body: SessionRequest): SessionResponse
    @POST("v1/logs:batch") suspend fun uploadLogs(@Body body: LogBatch): LogBatchResult
    @GET("v1/config") suspend fun config(): JsonObject
}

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
