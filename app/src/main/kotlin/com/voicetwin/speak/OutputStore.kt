package com.voicetwin.speak

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.voicetwin.audio.Wav
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object OutputNames {
    const val COMMENT = "AI-generated voice (VoiceTwin)"
    private val stamp = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")

    fun fileName(now: LocalDateTime = LocalDateTime.now()) = "VoiceTwin_${stamp.format(now)}_AI-generated.wav"
}

/** [uri] is a content:// URI string; [location] is what the user is told ("Music/VoiceTwin"). */
data class SavedClip(val uri: String, val displayName: String, val location: String)

/** Writes generated (already watermarked) speech as a labelled WAV. */
interface OutputStore {
    /** Keeps a copy the user can find later: Music/VoiceTwin on API 29+, else the app's own Music folder. */
    suspend fun save(samples: FloatArray, sampleRate: Int): SavedClip

    /** A temporary copy for the share sheet (FileProvider URI); replaced on every share. */
    suspend fun shareCopy(samples: FloatArray, sampleRate: Int): SavedClip
}

class MediaStoreOutputStore @Inject constructor(@ApplicationContext private val ctx: Context) : OutputStore {
    override suspend fun save(samples: FloatArray, sampleRate: Int): SavedClip = withContext(Dispatchers.IO) {
        val name = OutputNames.fileName()
        val bytes = Wav.encode(samples, sampleRate, OutputNames.COMMENT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = ctx.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/VoiceTwin")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = checkNotNull(resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)) {
                "MediaStore refused the insert"
            }
            try {
                checkNotNull(resolver.openOutputStream(uri)) { "cannot open $uri" }.use { it.write(bytes) }
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            SavedClip(uri.toString(), name, "Music/VoiceTwin")
        } else {
            // API 26–28: no storage permission; the app's external Music folder (visible over USB).
            val dir = File(checkNotNull(ctx.getExternalFilesDir(Environment.DIRECTORY_MUSIC)), "VoiceTwin").apply { mkdirs() }
            val f = File(dir, name).apply { writeBytes(bytes) }
            SavedClip(providerUri(f), name, "VoiceTwin's Music folder")
        }
    }

    override suspend fun shareCopy(samples: FloatArray, sampleRate: Int): SavedClip = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val name = OutputNames.fileName()
        val f = File(dir, name).apply { writeBytes(Wav.encode(samples, sampleRate, OutputNames.COMMENT)) }
        SavedClip(providerUri(f), name, "share")
    }

    private fun providerUri(f: File) = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f).toString()
}
