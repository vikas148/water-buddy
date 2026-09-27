package com.waterbuddy.core.data.social

import com.waterbuddy.core.network.ApiErrorDto
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.Json
import retrofit2.HttpException

private val json = Json { ignoreUnknownKeys = true }

/** A failed call, in words people can read, plus how long to wait for rate limits. */
data class ApiProblem(val message: String, val retryAfterSeconds: Int? = null, val status: Int? = null)

/** Runs [block]; network and API errors come back as [ApiProblem] instead of exceptions. */
suspend fun <T> apiCall(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: HttpException) {
    val body = runCatching { e.response()?.errorBody()?.string()?.let { json.decodeFromString(ApiErrorDto.serializer(), it) } }.getOrNull()
    Result.failure(ApiProblemException(ApiProblem(body?.message ?: "Something went wrong (${e.code()}). Please try again.", body?.retryAfterSeconds, e.code())))
} catch (e: IOException) {
    Result.failure(ApiProblemException(ApiProblem("You seem to be offline. Check your connection and try again.")))
}

class ApiProblemException(val problem: ApiProblem) : Exception(problem.message)

val Throwable.problem: ApiProblem get() = (this as? ApiProblemException)?.problem ?: ApiProblem(message ?: "Something went wrong")
