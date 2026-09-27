package com.waterbuddy.core.data.art

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtStoreTest {
    private val dir: File = Files.createTempDirectory("art").toFile()
    private val store = ArtStore(dir)

    @After
    fun cleanup() {
        dir.deleteRecursively()
    }

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun asset(bytes: ByteArray, ext: String = "png") = StoredAsset(sha(bytes), ext)

    @Test
    fun keepsAVerifiedDownload() {
        val bytes = "olli".toByteArray()
        val a = asset(bytes)

        store.save(a, bytes.inputStream(), bytes.size.toLong())

        assertTrue(store.has(a))
        assertEquals("olli", store.fileFor(a).readText())
    }

    @Test
    fun rejectsACorruptDownloadAndLeavesNothingBehind() {
        val a = asset("expected".toByteArray())

        val error = runCatching { store.save(a, "tampered".toByteArray().inputStream(), 8) }.exceptionOrNull()

        assertTrue(error is IOException)
        assertFalse(store.has(a))
        assertTrue(dir.listFiles().isNullOrEmpty())
    }

    @Test
    fun rejectsADownloadLargerThanAnnounced() {
        val bytes = ByteArray(100) { 1 }
        val error = runCatching { store.save(asset(bytes), bytes.inputStream(), 10) }.exceptionOrNull()
        assertTrue(error is IOException)
    }

    @Test
    fun commitSwitchesTheLiveSetAndDeletesOldFiles() {
        val old = "old sky".toByteArray().let { b -> asset(b).also { store.save(it, b.inputStream(), b.size.toLong()) } }
        store.commit(StoredArt("\"v1\"", "v1", mapOf(ArtSlots.POND_SKY to old)))
        val new = "new sky".toByteArray().let { b -> asset(b).also { store.save(it, b.inputStream(), b.size.toLong()) } }

        store.commit(StoredArt("\"v2\"", "v2", mapOf(ArtSlots.POND_SKY to new)))

        assertFalse(store.has(old))
        assertEquals(store.fileFor(new), store.localArt().file(ArtSlots.POND_SKY))
        assertEquals("\"v2\"", ArtStore(dir).load().etag) // survives a restart
    }

    @Test
    fun anUnreadableStateFileMeansNoArtRatherThanACrash() {
        dir.mkdirs()
        File(dir, "state.json").writeText("{not json")
        assertEquals(StoredArt(), store.load())
        assertNull(store.localArt().file(ArtSlots.OLLI_RIVE))
    }
}
