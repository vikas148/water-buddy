package com.waterbuddy.core.data.sync

import com.waterbuddy.core.data.db.DrinkLogDao
import com.waterbuddy.core.data.db.DrinkLogEntity
import com.waterbuddy.core.network.LogBatch
import com.waterbuddy.core.network.LogBatchResult
import com.waterbuddy.core.network.SessionRequest
import com.waterbuddy.core.network.SessionResponse
import com.waterbuddy.core.network.WaterBuddyApi
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogSyncerTest {
    private val dao = FakeDao()
    private val api = FakeApi()
    private val syncer = LogSyncer(dao, api)

    private fun drink(id: String, deleted: Boolean = false) =
        DrinkLogEntity(id, 250, 1_790_000_000_000, "APP", synced = false, deleted = deleted)

    @Test
    fun uploadsQueuedRowsAndMarksAcceptedAndRejectedSynced() = runBlocking {
        dao.put(drink("a"), drink("b"))
        api.reject = setOf("b")

        assertEquals(2, syncer.syncAll())

        assertTrue(dao.rows.values.all { it.synced })
        assertEquals(listOf("a", "b"), api.batches.single().logs.map { it.id })
        assertEquals("2026-09-21T14:13:20Z", api.batches.single().logs.first().loggedAt)
    }

    @Test
    fun tombstonesAreSentAsDeletedAndPurgedOnceAcknowledged() = runBlocking {
        dao.put(drink("gone", deleted = true), drink("kept"))

        syncer.syncAll()

        assertTrue(api.batches.single().logs.single { it.id == "gone" }.deleted)
        assertFalse("gone" in dao.rows)
        assertTrue(dao.rows.getValue("kept").synced)
    }

    @Test
    fun aDrinkRemovedWhileUploadingStaysQueued() = runBlocking {
        dao.put(drink("a"))
        // The user swipes the drink away while its "not deleted" version is in flight.
        api.onUpload = { runBlocking { dao.markDeleted("a") } }

        syncer.syncAll(maxBatches = 1)

        val row = dao.rows.getValue("a")
        assertTrue(row.deleted)
        assertFalse("removal must still be uploaded", row.synced)
    }

    @Test
    fun pagesThroughLargeBacklogs() = runBlocking {
        dao.put(*Array(450) { drink("d$it") })

        assertEquals(450, syncer.syncAll())

        assertEquals(listOf(200, 200, 50), api.batches.map { it.logs.size })
        assertEquals(0, dao.unsyncedCount())
    }

    @Test
    fun stopsWhenTheServerSettlesNothing() = runBlocking {
        dao.put(drink("a"))
        api.settleNothing = true

        assertEquals(0, syncer.syncAll())

        assertEquals(1, api.batches.size)
        assertEquals(1, dao.unsyncedCount())
    }

    @Test
    fun networkErrorsPropagateAndKeepRowsQueued() {
        dao.put(drink("a"))
        api.failWith = IOException("offline")

        val thrown = runCatching { runBlocking { syncer.syncAll() } }.exceptionOrNull()

        assertTrue(thrown is IOException)
        assertFalse(dao.rows.getValue("a").synced)
    }
}

private class FakeApi : WaterBuddyApi {
    val batches = mutableListOf<LogBatch>()
    var reject = emptySet<String>()
    var settleNothing = false
    var failWith: Exception? = null
    var onUpload: () -> Unit = {}

    override suspend fun uploadLogs(body: LogBatch): LogBatchResult {
        failWith?.let { throw it }
        batches += body
        onUpload()
        if (settleNothing) return LogBatchResult(emptyList())
        val ids = body.logs.map { it.id }
        return LogBatchResult(accepted = ids - reject, rejected = ids.filter { it in reject })
    }

    override suspend fun createSession(body: SessionRequest) = SessionResponse("user")
    override suspend fun config(etag: String?, appVersion: Int, country: String?, language: String) = throw NotImplementedError()
    override suspend fun adReward() = throw NotImplementedError()
    override suspend fun deleteAccount() = throw NotImplementedError()
    override suspend fun updateProfile(body: com.waterbuddy.core.network.ProfileDto) = throw NotImplementedError()
    override suspend fun registerDevice(body: com.waterbuddy.core.network.DeviceDto) = throw NotImplementedError()
    override suspend fun friends() = throw NotImplementedError()
    override suspend fun friendMe() = throw NotImplementedError()
    override suspend fun addFriend(body: com.waterbuddy.core.network.AddFriendDto) = throw NotImplementedError()
    override suspend fun removeFriend(id: String) = throw NotImplementedError()
    override suspend fun blockFriend(id: String) = throw NotImplementedError()
    override suspend fun reportFriend(id: String, body: com.waterbuddy.core.network.ReportDto) = throw NotImplementedError()
    override suspend fun nudge(id: String) = throw NotImplementedError()
    override suspend fun sharedPond(id: String) = throw NotImplementedError()
    override suspend fun collection() = throw NotImplementedError()
    override suspend fun adopt(slug: String) = throw NotImplementedError()
    override suspend fun activate(slug: String) = throw NotImplementedError()
    override suspend fun place(slug: String, body: com.waterbuddy.core.network.PlaceDto) = throw NotImplementedError()
    override suspend fun verifyPurchase(body: com.waterbuddy.core.network.VerifyPurchaseDto) = throw NotImplementedError()
    override suspend fun campaignOpened(id: String) = throw NotImplementedError()
    override suspend fun verifyProduct(body: com.waterbuddy.core.network.VerifyPurchaseDto) = throw NotImplementedError()
    override suspend fun me() = throw NotImplementedError()
    override suspend fun logs(before: String?) = throw NotImplementedError()
    override suspend fun pickStarter(slug: String) = throw NotImplementedError()
}

/** In-memory stand-in with the same semantics as the Room queries. */
private class FakeDao : DrinkLogDao {
    val rows = linkedMapOf<String, DrinkLogEntity>()

    fun put(vararg logs: DrinkLogEntity) = logs.forEach { rows[it.id] = it }

    override suspend fun upsert(log: DrinkLogEntity) = put(log)
    override suspend fun insertIgnore(logs: List<DrinkLogEntity>) = logs.forEach { if (it.id !in rows) put(it) }
    override fun observeBetween(fromMs: Long, toMs: Long): Flow<List<DrinkLogEntity>> = flowOf(emptyList())
    override fun observeSince(fromMs: Long): Flow<List<DrinkLogEntity>> = flowOf(emptyList())
    override suspend fun totalBetween(fromMs: Long, toMs: Long) = 0

    override suspend fun markDeleted(id: String) {
        rows[id]?.let { rows[id] = it.copy(deleted = true, synced = false) }
    }

    override suspend fun unsynced(limit: Int) =
        rows.values.filter { !it.synced }.sortedBy { it.loggedAtEpochMs }.take(limit)

    override suspend fun unsyncedCount() = rows.values.count { !it.synced }

    override suspend fun markSynced(ids: List<String>, deleted: Boolean) {
        ids.forEach { id -> rows[id]?.takeIf { it.deleted == deleted }?.let { rows[id] = it.copy(synced = true) } }
    }

    override suspend fun purgeSyncedTombstones() {
        rows.values.removeAll { it.deleted && it.synced }
    }
}
