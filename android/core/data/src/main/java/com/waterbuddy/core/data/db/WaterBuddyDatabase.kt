package com.waterbuddy.core.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [DrinkLogEntity::class], version = 3, exportSchema = false)
abstract class WaterBuddyDatabase : RoomDatabase() {
    abstract fun drinkLogDao(): DrinkLogDao
}

/** v2: removals become tombstones so they can be synced. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE drink_logs ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0")
    }
}

/** v3: each drink remembers the day's goal, so streaks survive a goal change. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE drink_logs ADD COLUMN goalMl INTEGER NOT NULL DEFAULT 0")
    }
}
