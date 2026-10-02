package com.waterbuddy.core.data.sound

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.waterbuddy.core.data.settings.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** What a reminder sounds like. All of it, including a sound the person picked, stays on this phone. */
data class ReminderSound(
    val tone: Tone = Tone.CHIME,
    /** Plays at the alarm volume, which phones usually keep high, instead of the notification volume. */
    val loud: Boolean = true,
    /** 10 to 100 (percent), on top of the phone's volume. */
    val volume: Int = 100,
    /** The name of the person's own sound file, once they've picked one. */
    val customName: String? = null,
) {
    enum class Tone { CHIME, DROPS, PHONE, CUSTOM, SILENT }
}

/**
 * The person's own reminder sound: copied from the file they pick into the app's private no-backup
 * folder, so it's never uploaded, never in Google's backups, and gone when the app is.
 */
@Singleton
class CustomSoundStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
) {
    val file: File get() = File(context.noBackupFilesDir, FILE_NAME)

    sealed interface Result {
        data class Saved(val name: String) : Result
        data class Rejected(val reason: String) : Result
    }

    /** Checks that [uri] is a playable audio file of a sensible size, keeps a copy and switches to it. */
    suspend fun import(uri: Uri): Result = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val type = resolver.getType(uri)
        if (type == null || !type.startsWith("audio/")) {
            return@withContext Result.Rejected("That isn't an audio file. Pick a sound like an MP3, M4A, OGG or WAV.")
        }
        var name = "My sound"
        var size = -1L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.takeIf { it.isNotBlank() }?.let { name = it }
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
        if (size > MAX_BYTES) return@withContext Result.Rejected(TOO_BIG)
        val temp = File(context.noBackupFilesDir, "$FILE_NAME.new")
        try {
            val input = resolver.openInputStream(uri) ?: return@withContext Result.Rejected(UNREADABLE)
            input.use { src ->
                temp.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = src.read(buffer)
                        if (n < 0) break
                        total += n
                        // The size column can be missing or wrong, so count while copying too.
                        if (total > MAX_BYTES) {
                            temp.delete()
                            return@withContext Result.Rejected(TOO_BIG)
                        }
                        out.write(buffer, 0, n)
                    }
                }
            }
        } catch (e: IOException) {
            temp.delete()
            return@withContext Result.Rejected(UNREADABLE)
        } catch (e: SecurityException) {
            temp.delete()
            return@withContext Result.Rejected(UNREADABLE)
        }
        if (!isPlayableAudio(temp)) {
            temp.delete()
            return@withContext Result.Rejected("That file can't be played. Try another one.")
        }
        file.delete()
        if (!temp.renameTo(file)) {
            temp.delete()
            return@withContext Result.Rejected(UNREADABLE)
        }
        val shown = name.substringBeforeLast('.').ifBlank { name }.take(60)
        settings.setReminderSound(settings.reminderSound.first().copy(tone = ReminderSound.Tone.CUSTOM, customName = shown))
        Result.Saved(shown)
    }

    /** Deletes the person's sound; reminders go back to the chime if they were using it. */
    suspend fun remove() {
        withContext(Dispatchers.IO) { file.delete() }
        val now = settings.reminderSound.first()
        settings.setReminderSound(
            now.copy(customName = null, tone = if (now.tone == ReminderSound.Tone.CUSTOM) ReminderSound.Tone.CHIME else now.tone),
        )
    }

    /** With the rest of the phone's data (sign out, account deleted). */
    fun deleteFile() {
        file.delete()
    }

    private fun isPlayableAudio(f: File): Boolean {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(f.path)
            val audio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            audio && ms > 0
        } catch (e: RuntimeException) {
            false
        } finally {
            runCatching { retriever.release() }
        }
    }

    private companion object {
        const val FILE_NAME = "reminder_sound"
        const val MAX_BYTES = 10L * 1024 * 1024
        const val TOO_BIG = "That file is too big. Pick one under 10 MB."
        const val UNREADABLE = "Couldn't read that file. Try another one."
    }
}
