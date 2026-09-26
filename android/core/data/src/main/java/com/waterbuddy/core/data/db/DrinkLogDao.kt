package com.waterbuddy.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DrinkLogDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(log: DrinkLogEntity)

    @Query("SELECT * FROM drink_logs WHERE loggedAtEpochMs >= :fromMs AND loggedAtEpochMs < :toMs ORDER BY loggedAtEpochMs DESC")
    fun observeBetween(fromMs: Long, toMs: Long): Flow<List<DrinkLogEntity>>

    @Query("SELECT COALESCE(SUM(amountMl), 0) FROM drink_logs WHERE loggedAtEpochMs >= :fromMs AND loggedAtEpochMs < :toMs")
    suspend fun totalBetween(fromMs: Long, toMs: Long): Int

    @Query("DELETE FROM drink_logs WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM drink_logs WHERE synced = 0 ORDER BY loggedAtEpochMs LIMIT :limit")
    suspend fun unsynced(limit: Int = 200): List<DrinkLogEntity>

    @Query("UPDATE drink_logs SET synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)
}
