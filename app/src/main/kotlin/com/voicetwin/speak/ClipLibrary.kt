package com.voicetwin.speak

import com.voicetwin.audio.Pcm
import com.voicetwin.audio.Wav
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** One finished Speak, kept so it can be heard again without generating it again. */
data class Clip(val id: String, val text: String, val engine: String, val durationMs: Long, val createdAt: Long)

/** The clips spoken in each voice, newest first. They stay on the phone, inside the voice's own folder. */
interface ClipLibrary {
    fun clips(voiceId: String): Flow<List<Clip>>
    suspend fun add(voiceId: String, text: String, engine: String, pcm: Pcm): Clip
    suspend fun load(voiceId: String, clipId: String): Pcm
    suspend fun delete(voiceId: String, clipId: String)
}

/** Plays decoded audio and suspends until it ends; cancelling stops it. */
fun interface ClipPlayback {
    suspend fun play(samples: FloatArray, sampleRate: Int)
}

/**
 * Clips as `voicesRoot/<voiceId>/clips/<id>.wav` (watermarked, labelled AI-generated) plus a small
 * `<id>.txt` with the engine, time, length and text. Deleting the voice deletes its folder, clips
 * included. Only the newest [MAX_PER_VOICE] are kept.
 */
class FileClipLibrary(
    private val voicesRoot: File,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) : ClipLibrary {
    private val changes = MutableStateFlow(0)

    override fun clips(voiceId: String): Flow<List<Clip>> = changes.map { list(voiceId) }.flowOn(io)

    override suspend fun add(voiceId: String, text: String, engine: String, pcm: Pcm): Clip = withContext(io) {
        val voiceDir = File(voicesRoot, voiceId)
        check(voiceDir.isDirectory) { "voice no longer exists" }
        val dir = File(voiceDir, CLIPS).apply { mkdirs() }
        val at = now()
        val clip = Clip("$at-${UUID.randomUUID().toString().take(8)}", text, engine, pcm.samples.size * 1000L / pcm.sampleRate, at)
        val tmp = File(dir, "${clip.id}.wav.tmp")
        Wav.write(tmp, pcm.samples, pcm.sampleRate, OutputNames.COMMENT)
        check(tmp.renameTo(File(dir, "${clip.id}.wav"))) { "could not keep the clip" }
        File(dir, "${clip.id}.txt").writeText(listOf(VERSION, clip.engine, clip.createdAt, clip.durationMs, clip.text).joinToString("\n"))
        list(voiceId).drop(MAX_PER_VOICE).forEach { remove(dir, it.id) }
        changes.update { it + 1 }
        clip
    }

    override suspend fun load(voiceId: String, clipId: String): Pcm = withContext(io) {
        Wav.read(File(File(File(voicesRoot, voiceId), CLIPS), "${safe(clipId)}.wav"))
    }

    override suspend fun delete(voiceId: String, clipId: String) = withContext(io) {
        remove(File(File(voicesRoot, voiceId), CLIPS), safe(clipId))
        changes.update { it + 1 }
    }

    private fun list(voiceId: String): List<Clip> {
        val dir = File(File(voicesRoot, voiceId), CLIPS)
        return dir.listFiles { f -> f.name.endsWith(".txt") }.orEmpty()
            .mapNotNull { meta -> read(meta) }
            .filter { File(dir, "${it.id}.wav").isFile }
            .sortedByDescending { it.createdAt }
    }

    private fun read(meta: File): Clip? {
        val lines = runCatching { meta.readText() }.getOrNull()?.split("\n", limit = 5) ?: return null
        if (lines.size < 5 || lines[0] != VERSION) return null
        return Clip(
            meta.name.removeSuffix(".txt"), lines[4], lines[1],
            lines[3].toLongOrNull() ?: return null, lines[2].toLongOrNull() ?: return null,
        )
    }

    private fun remove(dir: File, id: String) {
        File(dir, "$id.wav").delete()
        File(dir, "$id.txt").delete()
    }

    /** Clip ids are ours ("<millis>-<hex>"); anything else must not reach a file path. */
    private fun safe(id: String): String = id.also { require(ID.matches(it)) { "bad clip id" } }

    companion object {
        const val MAX_PER_VOICE = 30
        private const val CLIPS = "clips"
        private const val VERSION = "clip1"
        private val ID = Regex("[0-9]+-[0-9a-f]{8}")
    }
}
