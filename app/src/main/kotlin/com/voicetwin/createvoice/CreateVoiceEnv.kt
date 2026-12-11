package com.voicetwin.createvoice

import com.voicetwin.asr.AsrFactory
import com.voicetwin.audio.ClipPlayer
import com.voicetwin.audio.Resampler
import com.voicetwin.audio.Wav
import java.io.File
import kotlinx.coroutines.flow.first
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

    /** The saved voice [id], or null if it was deleted. */
    suspend fun voice(id: String): VoiceProfile?

    /** Speaker embedding of a saved take (any sample rate). */
    suspend fun embed(wavPath: String): FloatArray

    /** Swaps one language's take of voice [voiceId] (see VoiceRepository.replaceTake). */
    suspend fun replaceTake(voiceId: String, take: NewTake)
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
    override suspend fun voice(id: String) = repo.voices.first().firstOrNull { it.id == id }
    override suspend fun embed(wavPath: String): FloatArray = withContext(Dispatchers.Default) {
        val pcm = Wav.read(File(wavPath))
        asr.embedder().embed(Resampler.resample(pcm.samples, pcm.sampleRate, 16000))
    }
    override suspend fun replaceTake(voiceId: String, take: NewTake) = repo.replaceTake(voiceId, take)
}
