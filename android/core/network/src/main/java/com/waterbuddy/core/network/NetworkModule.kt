package com.waterbuddy.core.network

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** Provided by the app module, which knows the build type and version. */
data class ApiConfig(val baseUrl: String, val logHttp: Boolean = false, val appVersion: Int = 1)

/** Qualifier for the OkHttp client without sign-in. */
const val PUBLIC = "public"

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    @Provides
    @Singleton
    fun okHttp(config: ApiConfig, auth: AuthInterceptor, refresh: TokenRefreshAuthenticator): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(auth)
            .authenticator(refresh)
            .apply {
                if (config.logHttp) addInterceptor(HttpLoggingInterceptor().setLevel(HttpLoggingInterceptor.Level.BASIC))
            }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()

    /** No auth interceptor: for public art files and the art manifest. */
    @Provides
    @Singleton
    @Named(PUBLIC)
    fun publicOkHttp(config: ApiConfig): OkHttpClient =
        OkHttpClient.Builder()
            .apply {
                if (config.logHttp) addInterceptor(HttpLoggingInterceptor().setLevel(HttpLoggingInterceptor.Level.BASIC))
            }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()

    @Provides
    @Singleton
    fun artApi(config: ApiConfig, @Named(PUBLIC) client: OkHttpClient): ArtApi =
        Retrofit.Builder()
            .baseUrl(config.baseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(ArtApi::class.java)

    @Provides
    @Singleton
    fun api(config: ApiConfig, client: OkHttpClient): WaterBuddyApi =
        Retrofit.Builder()
            .baseUrl(config.baseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(WaterBuddyApi::class.java)
}
