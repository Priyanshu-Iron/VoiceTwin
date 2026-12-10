package com.voicetwin.createvoice

import com.voicetwin.asr.AsrFactory
import com.voicetwin.audio.ClipPlayer
import com.voicetwin.engine.api.VoiceProfile
import com.voicetwin.voices.NewTake
import com.voicetwin.voices.VoiceRepository
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What Create Voice needs from the rest of the app (a seam for JVM tests). */
interface CreateVoiceEnv {
    suspend fun missingPacks(): List<String>
    suspend fun save(name: String, takes: List<NewTake>): VoiceProfile
    suspend fun play(samples: FloatArray, sampleRate: Int)
    fun release()
}

class RealCreateVoiceEnv @Inject constructor(
    private val asr: AsrFactory,
    private val repo: VoiceRepository,
    private val player: ClipPlayer,
) : CreateVoiceEnv {
    override suspend fun missingPacks() = withContext(Dispatchers.IO) { asr.missing() }
    override suspend fun save(name: String, takes: List<NewTake>) = repo.save(name, takes)
    override suspend fun play(samples: FloatArray, sampleRate: Int) = player.play(samples, sampleRate)
    override fun release() = asr.release()
}
