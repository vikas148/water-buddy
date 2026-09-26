package com.waterbuddy.core.data.repository

/** Writes go to Room instantly; SyncWorker pushes them to the API later. Works fully offline. */
interface DrinkRepository {
    suspend fun logDrink(amountMl: Int, source: String)
}
