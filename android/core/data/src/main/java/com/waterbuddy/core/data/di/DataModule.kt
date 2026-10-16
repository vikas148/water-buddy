package com.waterbuddy.core.data.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.waterbuddy.core.data.db.DrinkLogDao
import com.waterbuddy.core.data.db.MIGRATION_1_2
import com.waterbuddy.core.data.db.MIGRATION_2_3
import com.waterbuddy.core.data.db.WaterBuddyDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): WaterBuddyDatabase =
        Room.databaseBuilder(context, WaterBuddyDatabase::class.java, "water-buddy.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .build()

    @Provides
    fun drinkLogDao(db: WaterBuddyDatabase): DrinkLogDao = db.drinkLogDao()

    @Provides
    @Singleton
    fun preferences(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("settings") }

    /** Always read the current zone so travel and DST changes are picked up. */
    @Provides
    fun clock(): Clock = Clock.systemDefaultZone()
}
