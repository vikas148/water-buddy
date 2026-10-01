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

    /** Restored history; a drink already on the phone wins. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(logs: List<DrinkLogEntity>)

    @Query("SELECT * FROM drink_logs WHERE deleted = 0 AND loggedAtEpochMs >= :fromMs AND loggedAtEpochMs < :toMs ORDER BY loggedAtEpochMs DESC")
    fun observeBetween(fromMs: Long, toMs: Long): Flow<List<DrinkLogEntity>>

    @Query("SELECT * FROM drink_logs WHERE deleted = 0 AND loggedAtEpochMs >= :fromMs ORDER BY loggedAtEpochMs")
    fun observeSince(fromMs: Long): Flow<List<DrinkLogEntity>>

    @Query("SELECT COALESCE(SUM(amountMl), 0) FROM drink_logs WHERE deleted = 0 AND loggedAtEpochMs >= :fromMs AND loggedAtEpochMs < :toMs")
    suspend fun totalBetween(fromMs: Long, toMs: Long): Int

    @Query("UPDATE drink_logs SET deleted = 1, synced = 0 WHERE id = :id")
    suspend fun markDeleted(id: String)

    @Query("SELECT * FROM drink_logs WHERE synced = 0 ORDER BY loggedAtEpochMs LIMIT :limit")
    suspend fun unsynced(limit: Int): List<DrinkLogEntity>

    @Query("SELECT COUNT(*) FROM drink_logs WHERE synced = 0")
    suspend fun unsyncedCount(): Int

    /**
     * Marks rows synced only if they are still in the state that was uploaded, so a drink
     * removed or restored while a sync was in flight stays queued for the next one.
     */
    @Query("UPDATE drink_logs SET synced = 1 WHERE id IN (:ids) AND deleted = :deleted")
    suspend fun markSynced(ids: List<String>, deleted: Boolean)

    @Query("DELETE FROM drink_logs WHERE deleted = 1 AND synced = 1")
    suspend fun purgeSyncedTombstones()
}
