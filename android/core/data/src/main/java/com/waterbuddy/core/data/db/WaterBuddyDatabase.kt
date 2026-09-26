package com.waterbuddy.core.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [DrinkLogEntity::class], version = 1, exportSchema = false)
abstract class WaterBuddyDatabase : RoomDatabase() {
    abstract fun drinkLogDao(): DrinkLogDao
}
