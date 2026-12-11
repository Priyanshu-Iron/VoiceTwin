package com.voicetwin.speak

import com.voicetwin.audio.Pcm
import com.voicetwin.audio.Resampler
import com.voicetwin.audio.Wav
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.SpeakerEmbedder
import com.voicetwin.engine.api.VoiceProfile
import com.voicetwin.safety.SpeakerCheck
import java.io.File
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Clips shorter than this get no voice match: the speaker check reads them unreliably low
 * (measured: the same voice scored 0.34 on a 0.6 s clip and 0.6-0.75 on 1-4 s clips).
 */
const val VOICE_MATCH_MIN_MS = 2_000L

/** How close generated speech is to the voice's own recording: WeSpeaker cosine, about 0 (someone else) to 1. */
fun interface VoiceMatch {
    /** Null when it can't be measured (no speaker model, reference unreadable, clip too short). */
    suspend fun score(voice: VoiceProfile, lang: Lang, pcm: Pcm): Float?
}

/** Scores against the whole take (10–15 s) for a steadier embedding; the take's embedding is cached. */
@Singleton
class EmbeddingVoiceMatch @Inject constructor(private val embedder: Provider<SpeakerEmbedder>) : VoiceMatch {
    private val cache = object : LinkedHashMap<String, FloatArray>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>) = size > 4
    }

    override suspend fun score(voice: VoiceProfile, lang: Lang, pcm: Pcm): Float? = withContext(Dispatchers.Default) {
        try {
            val ref = voice.refs[lang] ?: return@withContext null
            val e = embedder.get()
            val a = synchronized(cache) { cache[ref.wavPath] } ?: Wav.read(File(ref.wavPath)).let { r ->
                e.embed(Resampler.resample(r.samples, r.sampleRate, 16000))
            }.also { synchronized(cache) { cache[ref.wavPath] = it } }
            val b = e.embed(Resampler.resample(pcm.samples, pcm.sampleRate, 16000))
            // Silence gives a zero embedding and a NaN cosine: that is "can't measure", not a score.
            SpeakerCheck.cosine(a, b).takeIf { it.isFinite() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
}
