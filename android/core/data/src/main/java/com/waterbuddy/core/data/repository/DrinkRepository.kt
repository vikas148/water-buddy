package com.waterbuddy.core.data.repository

import com.waterbuddy.core.data.db.DrinkLogDao
import com.waterbuddy.core.data.db.DrinkLogEntity
import com.waterbuddy.core.model.DrinkLog
import com.waterbuddy.core.model.LogSource
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Writes go to Room instantly; a sync worker will push unsynced rows to the API later. */
@Singleton
class DrinkRepository @Inject constructor(
    private val dao: DrinkLogDao,
    private val clock: Clock,
) {
    /** [goalMl]: the daily goal right now, remembered with the drink (see [DrinkLog.goalMl]). */
    suspend fun add(amountMl: Int, source: LogSource, goalMl: Int = 0): DrinkLog {
        val log = DrinkLog(UUID.randomUUID().toString(), amountMl, clock.instant(), source, goalMl = goalMl)
        dao.upsert(
            DrinkLogEntity(log.id, log.amountMl, log.loggedAt.toEpochMilli(), log.source.name, goalMl = goalMl),
        )
        return log
    }

    /** Hidden from totals right away; the row goes once the server knows about the removal. */
    suspend fun delete(id: String) = dao.markDeleted(id)

    /** Puts a removed log back exactly as it was (same id, time and goal). */
    suspend fun restore(log: DrinkLog) = dao.upsert(
        DrinkLogEntity(log.id, log.amountMl, log.loggedAt.toEpochMilli(), log.source.name, goalMl = log.goalMl),
    )

    fun observeBetween(from: LocalDateTime, to: LocalDateTime): Flow<List<DrinkLog>> =
        dao.observeBetween(from.toEpochMs(), to.toEpochMs()).map { rows -> rows.map { it.toModel() } }

    suspend fun totalBetween(from: LocalDateTime, to: LocalDateTime): Int =
        dao.totalBetween(from.toEpochMs(), to.toEpochMs())

    private fun LocalDateTime.toEpochMs() = atZone(clock.zone).toInstant().toEpochMilli()

    private fun DrinkLogEntity.toModel() = DrinkLog(
        id = id,
        amountMl = amountMl,
        loggedAt = Instant.ofEpochMilli(loggedAtEpochMs),
        source = runCatching { LogSource.valueOf(source) }.getOrDefault(LogSource.APP),
        synced = synced,
        goalMl = goalMl,
    )
}
