package com.waterbuddy.core.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "drink_logs", indices = [Index("loggedAtEpochMs"), Index("synced")])
data class DrinkLogEntity(
    @PrimaryKey val id: String, // client UUID; the server upserts by it
    val amountMl: Int,
    val loggedAtEpochMs: Long,
    val source: String,
    val synced: Boolean = false,
    /** Removed on the device; kept as a tombstone until the server has been told. */
    @ColumnInfo(defaultValue = "0") val deleted: Boolean = false,
    /** The daily goal when it was logged (0: unknown, e.g. logged before v3 or restored from the server). */
    @ColumnInfo(defaultValue = "0") val goalMl: Int = 0,
)
