package com.waterbuddy.core.data.art

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Art slot keys the app uses. Must match backend/src/modules/art/art-slots.ts; unknown keys
 * from the server are ignored so older app versions don't download art they can't show.
 */
object ArtSlots {
    const val OLLI_RIVE = "olli.rive"
    const val AVATAR_THIRSTY = "olli.avatar.thirsty"
    const val AVATAR_HAPPY = "olli.avatar.happy"
    const val AVATAR_SLEEPY = "olli.avatar.sleepy"
    const val POND_SKY = "pond.default.sky"
    const val POND_FAR = "pond.default.far"
    const val POND_WATER = "pond.default.water"
    const val POND_FRONT = "pond.default.front"

    /** Pond themes with their own art (PondTheme names, lowercased), and each theme's layers. */
    val POND_THEMES = listOf("default", "blossom", "autumn", "winter")
    val POND_LAYERS = listOf("sky", "far", "water", "front")

    fun pond(theme: String, layer: String) = "pond.$theme.$layer"

    /** Buddies from the collection that can get their own Rive file. */
    val BUDDIES = listOf("froggy", "bunny", "kitten", "duckling", "axolotl", "koi")

    /** The Rive slot for a buddy: Olli's own slot, or "buddy.<slug>.rive". */
    fun buddyRive(slug: String) = if (slug == "olli") OLLI_RIVE else "buddy.$slug.rive"

    val ALL = setOf(OLLI_RIVE, AVATAR_THIRSTY, AVATAR_HAPPY, AVATAR_SLEEPY) +
        POND_THEMES.flatMap { t -> POND_LAYERS.map { pond(t, it) } } +
        BUDDIES.map { buddyRive(it) }
}

@Serializable
data class StoredAsset(val sha256: String, val ext: String)

@Serializable
data class StoredArt(val etag: String? = null, val version: String? = null, val assets: Map<String, StoredAsset> = emptyMap())

/** The downloaded art in use right now: slot key to a verified local file. */
class LocalArt(private val files: Map<String, File>) {
    fun file(slot: String): File? = files[slot]
    val slots: Set<String> get() = files.keys

    companion object {
        val NONE = LocalArt(emptyMap())
    }
}

/**
 * Files on disk under [dir], named by their SHA-256 so a published file is never half-replaced.
 * The live set is switched in one step (state.json), and only after every file is present.
 */
class ArtStore(private val dir: File) {
    private val stateFile = File(dir, STATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): StoredArt = try {
        if (stateFile.isFile) json.decodeFromString(StoredArt.serializer(), stateFile.readText()) else StoredArt()
    } catch (e: Exception) {
        StoredArt() // unreadable state: start over rather than crash; files re-download
    }

    fun fileFor(asset: StoredAsset) = File(dir, "${asset.sha256}.${asset.ext}")

    fun has(asset: StoredAsset): Boolean = fileFor(asset).let { it.isFile && it.length() > 0 }

    /** Writes the download to a temp file and keeps it only if size and SHA-256 match. */
    fun save(asset: StoredAsset, input: InputStream, expectedSize: Long) {
        dir.mkdirs()
        val temp = File(dir, "${asset.sha256}.part")
        val digest = MessageDigest.getInstance("SHA-256")
        var written = 0L
        try {
            temp.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    written += n
                    if (written > expectedSize) throw IOException("Download larger than announced (${asset.sha256})")
                    digest.update(buffer, 0, n)
                    out.write(buffer, 0, n)
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (written != expectedSize || actual != asset.sha256) {
                throw IOException("Corrupt download for ${asset.sha256}: got $written bytes, sha $actual")
            }
            if (!temp.renameTo(fileFor(asset))) throw IOException("Couldn't store ${asset.sha256}")
        } finally {
            temp.delete()
        }
    }

    /** Switches to [state] and deletes files no longer referenced. */
    fun commit(state: StoredArt) {
        dir.mkdirs()
        val temp = File(dir, "$STATE.tmp")
        temp.writeText(json.encodeToString(StoredArt.serializer(), state))
        if (!temp.renameTo(stateFile)) {
            stateFile.delete()
            if (!temp.renameTo(stateFile)) throw IOException("Couldn't save art state")
        }
        val keep = state.assets.values.map { fileFor(it).name }.toSet() + STATE
        dir.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
    }

    fun localArt(state: StoredArt = load()) =
        LocalArt(state.assets.mapValues { fileFor(it.value) }.filterValues { it.isFile })

    private companion object {
        const val STATE = "state.json"
    }
}
