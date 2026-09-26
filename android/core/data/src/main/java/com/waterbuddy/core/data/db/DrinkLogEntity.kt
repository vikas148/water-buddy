package com.waterbuddy.core.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "drink_logs", indices = [Index("loggedAtEpochMs"), Index("synced")])
data class DrinkLogEntity(
    @PrimaryKey val id: String, // client UUID
    val amountMl: Int,
    val loggedAtEpochMs: Long,
    val source: String,
    val synced: Boolean = false,
)
