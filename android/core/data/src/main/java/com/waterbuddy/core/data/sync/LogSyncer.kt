package com.waterbuddy.core.data.sync

import com.waterbuddy.core.data.db.DrinkLogDao
import com.waterbuddy.core.data.db.DrinkLogEntity
import com.waterbuddy.core.network.LogBatch
import com.waterbuddy.core.network.LogDto
import com.waterbuddy.core.network.WaterBuddyApi
import java.time.Instant
import javax.inject.Inject

/** Uploads queued drink logs in batches. Network and HTTP errors propagate to the caller. */
class LogSyncer @Inject constructor(
    private val dao: DrinkLogDao,
    private val api: WaterBuddyApi,
) {
    /** Returns how many rows the server settled (accepted or permanently rejected). */
    suspend fun syncAll(maxBatches: Int = MAX_BATCHES): Int {
        var settled = 0
        repeat(maxBatches) {
            val rows = dao.unsynced(BATCH_SIZE)
            if (rows.isEmpty()) return settled

            val result = api.uploadLogs(LogBatch(rows.map { it.toDto() }))
            val done = (result.accepted + result.rejected).toSet()
            val (tombstones, drinks) = rows.filter { it.id in done }.partition { it.deleted }
            if (drinks.isNotEmpty()) dao.markSynced(drinks.map { it.id }, deleted = false)
            if (tombstones.isNotEmpty()) dao.markSynced(tombstones.map { it.id }, deleted = true)
            dao.purgeSyncedTombstones()

            // The server answers for every row; if it settled none, stop instead of re-sending forever.
            if (done.isEmpty()) return settled
            settled += done.size
        }
        return settled
    }

    private fun DrinkLogEntity.toDto() =
        LogDto(id, amountMl, Instant.ofEpochMilli(loggedAtEpochMs).toString(), source, deleted)

    companion object {
        const val BATCH_SIZE = 200
        const val MAX_BATCHES = 20
    }
}
