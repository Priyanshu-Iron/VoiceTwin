package com.voicetwin.speak

import com.voicetwin.audio.Pcm
import com.voicetwin.audio.StreamPlayer
import com.voicetwin.engine.api.EngineHost
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.PackPaths
import com.voicetwin.engine.api.SynthParams
import com.voicetwin.engine.api.VoiceCloneEngine
import com.voicetwin.engine.api.VoiceProfile
import com.voicetwin.engine.indicf5.IndicF5Engine
import com.voicetwin.engine.zipvoice.ZipVoiceEngine
import com.voicetwin.safety.AudioSealPack
import com.voicetwin.safety.Watermarker
import com.voicetwin.text.Sentences
import com.voicetwin.text.Utterance
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

sealed interface SpeakEvent {
    /** Sentence [index] (0-based) of [count] has started playing. */
    data class Sentence(val index: Int, val count: Int) : SpeakEvent
    data object Done : SpeakEvent
}

/** A text plan → voice-cloned speech on the speaker. Cancelling the flow stops generation and playback. */
interface Synthesizer {
    /** Packs needed to speak [lang]; with [highQuality], Hindi uses IndicF5 instead of DhVaani. */
    fun missingPacks(lang: Lang, highQuality: Boolean = false): List<String>
    fun speak(voice: VoiceProfile, plan: List<Utterance>, paramsFor: (Lang) -> SynthParams, highQuality: Boolean = false): Flow<SpeakEvent>

    /** Everything the last [speak] produced so far (watermarked, as played), or null if nothing yet. */
    fun lastOutput(): Pcm?
    fun release()
}

/** The engines: ZipVoice-EN, DhVaani-HI (live) and IndicF5-HI ("High quality", slow). */
class LiveEngines(val en: ZipVoiceEngine, val hi: ZipVoiceEngine, val hiHq: IndicF5Engine) {
    fun forLang(lang: Lang, highQuality: Boolean = false): VoiceCloneEngine = when {
        lang == Lang.EN -> en
        highQuality -> hiHq
        else -> hi
    }

    fun missing(lang: Lang, highQuality: Boolean = false): List<String> = when {
        lang == Lang.EN -> en.missing()
        highQuality -> hiHq.missing()
        else -> hi.missing()
    }

    /** EngineHost factories for every engine id. */
    fun factories(): Map<String, () -> VoiceCloneEngine> = mapOf(en.id to { en }, hi.id to { hi }, hiHq.id to { hiHq })
}

class RealSynthesizer @Inject constructor(
    private val host: EngineHost,
    private val player: StreamPlayer,
    private val engines: LiveEngines,
    private val watermarker: Watermarker,
    private val paths: PackPaths,
) : Synthesizer {
    private val output = mutableListOf<FloatArray>()
    private var outputRate = 0

    /** The language's engine packs, plus AudioSeal: nothing is spoken without the watermark (design §8.5). */
    override fun missingPacks(lang: Lang, highQuality: Boolean): List<String> =
        engines.missing(lang, highQuality) + (if (AudioSealPack.isInstalled(paths)) emptyList() else listOf(AudioSealPack.ID))

    override fun lastOutput(): Pcm? = synchronized(output) {
        if (output.isEmpty()) return null
        val all = FloatArray(output.sumOf { it.size })
        var at = 0
        for (c in output) { c.copyInto(all, at); at += c.size }
        Pcm(all, outputRate)
    }

    /** Speaks each utterance with its language's engine (EngineHost swaps them), in order. */
    override fun speak(voice: VoiceProfile, plan: List<Utterance>, paramsFor: (Lang) -> SynthParams, highQuality: Boolean): Flow<SpeakEvent> = channelFlow {
        synchronized(output) { output.clear() }
        val counts = plan.map { Sentences.split(it.text).size }
        val total = counts.sum()
        var offset = 0
        for ((k, u) in plan.withIndex()) {
            val ref = checkNotNull(voice.promptFor(u.lang)) { "voice has no ${u.lang.name} recording" }
            val engine = host.acquire(engines.forLang(u.lang, highQuality).id)
            val base = offset
            val rate = engine.sampleRate
            val marked = engine.synthesize(u.text, ref, paramsFor(u.lang))
                .map { chunk -> watermarker.apply(chunk, rate).also { record(it, rate) } }
                .flowOn(Dispatchers.Default)
            player.play(marked, rate) { i ->
                trySend(SpeakEvent.Sentence(base + i, total))
            }
            offset += counts[k]
        }
        send(SpeakEvent.Done)
    }

    private fun record(chunk: FloatArray, rate: Int) = synchronized(output) {
        check(output.isEmpty() || rate == outputRate) { "mixed output sample rates" }
        outputRate = rate
        output += chunk
    }

    override fun release() = host.trim()
}
