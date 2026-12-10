package com.voicetwin.speak

import com.voicetwin.audio.StreamPlayer
import com.voicetwin.engine.api.EngineHost
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.SynthParams
import com.voicetwin.engine.api.VoiceProfile
import com.voicetwin.engine.zipvoice.ZipVoiceEngine
import com.voicetwin.text.Sentences
import com.voicetwin.text.Utterance
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow

sealed interface SpeakEvent {
    /** Sentence [index] (0-based) of [count] has started playing. */
    data class Sentence(val index: Int, val count: Int) : SpeakEvent
    data object Done : SpeakEvent
}

/** A text plan → voice-cloned speech on the speaker. Cancelling the flow stops generation and playback. */
interface Synthesizer {
    fun missingPacks(lang: Lang): List<String>
    fun speak(voice: VoiceProfile, plan: List<Utterance>, paramsFor: (Lang) -> SynthParams): Flow<SpeakEvent>
    fun release()
}

/** The live engines, one per language (P3: ZipVoice-EN and DhVaani-HI). */
class LiveEngines(val en: ZipVoiceEngine, val hi: ZipVoiceEngine) {
    fun forLang(lang: Lang): ZipVoiceEngine = if (lang == Lang.HI) hi else en
}

class RealSynthesizer @Inject constructor(
    private val host: EngineHost,
    private val player: StreamPlayer,
    private val engines: LiveEngines,
) : Synthesizer {
    override fun missingPacks(lang: Lang): List<String> = engines.forLang(lang).missing()

    /** Speaks each utterance with its language's engine (EngineHost swaps them), in order. */
    override fun speak(voice: VoiceProfile, plan: List<Utterance>, paramsFor: (Lang) -> SynthParams): Flow<SpeakEvent> = channelFlow {
        val counts = plan.map { Sentences.split(it.text).size }
        val total = counts.sum()
        var offset = 0
        for ((k, u) in plan.withIndex()) {
            val ref = checkNotNull(voice.promptFor(u.lang)) { "voice has no ${u.lang.name} recording" }
            val engine = host.acquire(engines.forLang(u.lang).id)
            val base = offset
            player.play(engine.synthesize(u.text, ref, paramsFor(u.lang)), engine.sampleRate) { i ->
                trySend(SpeakEvent.Sentence(base + i, total))
            }
            offset += counts[k]
        }
        send(SpeakEvent.Done)
    }

    override fun release() = host.trim()
}
