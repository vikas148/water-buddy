package com.waterbuddy.core.network

import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Header

/** Public, cacheable art endpoints (no sign-in), so art can load before the first sync. */
interface ArtApi {
    /** 304 (empty body) when [etag] still matches the live art. */
    @GET("v1/art/manifest")
    suspend fun manifest(@Header("If-None-Match") etag: String?): Response<ArtManifestDto>
}

@Serializable
data class ArtManifestDto(val version: String, val assets: Map<String, ArtAssetDto> = emptyMap())

@Serializable
data class ArtAssetDto(
    val url: String,
    val sha256: String,
    val size: Long,
    val contentType: String,
    val width: Int? = null,
    val height: Int? = null,
)
