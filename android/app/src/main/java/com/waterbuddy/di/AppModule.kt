package com.waterbuddy.di

import com.waterbuddy.BuildConfig
import com.waterbuddy.core.network.ApiConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    fun apiConfig() = ApiConfig(baseUrl = BuildConfig.API_BASE_URL, logHttp = BuildConfig.DEBUG, appVersion = BuildConfig.VERSION_CODE)
}
