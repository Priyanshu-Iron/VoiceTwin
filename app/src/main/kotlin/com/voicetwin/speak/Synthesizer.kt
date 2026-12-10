package com.voicetwin.speak

import com.voicetwin.audio.StreamPlayer
import com.voicetwin.engine.api.EngineHost
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.SynthParams
import com.voicetwin.engine.api.VoiceProfile
import com.voicetwin.engine.zipvoice.ZipVoiceEngine
import com.voicetwin.text.Sentences
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow

sealed interface SpeakEvent {
    /** Sentence [index] (0-based) of [count] has started playing. */
    data class Sentence(val index: Int, val count: Int) : SpeakEvent
    data object Done : SpeakEvent
}

/** Text → voice-cloned speech on the speaker. Cancelling the flow stops generation and playback. */
interface Synthesizer {
    fun missingPacks(lang: Lang): List<String>
    fun speak(voice: VoiceProfile, lang: Lang, text: String, params: SynthParams): Flow<SpeakEvent>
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

    override fun speak(voice: VoiceProfile, lang: Lang, text: String, params: SynthParams): Flow<SpeakEvent> = channelFlow {
        val ref = checkNotNull(voice.promptFor(lang)) { "voice has no ${lang.name} recording" }
        val engine = host.acquire(engines.forLang(lang).id)
        val count = Sentences.split(text).size
        player.play(engine.synthesize(text, ref, params), engine.sampleRate) { i -> trySend(SpeakEvent.Sentence(i, count)) }
        send(SpeakEvent.Done)
    }

    override fun release() = host.trim()
}
