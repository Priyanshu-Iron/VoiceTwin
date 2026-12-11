package com.voicetwin.tts

import android.speech.tts.TextToSpeech
import com.voicetwin.audio.Pcm
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.SynthParams
import com.voicetwin.engine.api.VoiceProfile
import com.voicetwin.speak.SpeechRenderer
import com.voicetwin.speak.VoiceSource
import com.voicetwin.text.TextPlanner
import com.voicetwin.text.Utterance
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsRendererTest {
    private val voice = VoiceProfile(
        "v1", "Priya",
        mapOf(Lang.HI to ReferenceClip(Lang.HI, "/hi.wav", "नमस्ते"), Lang.EN to ReferenceClip(Lang.EN, "/en.wav", "hello")),
        1L, consentVerified = true,
    )

    private class FakeActive(override var id: String?) : ActiveVoice {
        override val changes get() = MutableStateFlow(id)
        override fun set(id: String?) { this.id = id }
    }

    private class FakeRenderer : SpeechRenderer {
        var missing = emptyList<String>()
        var chunk = FloatArray(1000) { if (it % 2 == 0) 0.5f else -2f }
        var rate = 24000
        val params = mutableListOf<SynthParams>()
        var plans = mutableListOf<List<Utterance>>()
        override fun missingPacks(lang: Lang, highQuality: Boolean) = missing
        override fun render(voice: VoiceProfile, plan: List<Utterance>, paramsFor: (Lang) -> SynthParams): Flow<Pcm> = flow {
            plans += plan
            for (u in plan) {
                params += paramsFor(u.lang)
                emit(Pcm(chunk, rate))
            }
        }
    }

    private class Sink(override val maxBufferBytes: Int = 300) : TtsSink {
        var startedAt = -1
        val chunks = mutableListOf<ByteArray>()
        override fun start(sampleRate: Int) { startedAt = sampleRate }
        override fun audio(bytes: ByteArray, offset: Int, length: Int) { chunks += bytes.copyOfRange(offset, offset + length) }
    }

    private fun renderer(active: String? = "v1", voices: List<VoiceProfile> = listOf(voice), r: FakeRenderer = FakeRenderer()) =
        TtsRenderer(FakeActive(active), VoiceSource { MutableStateFlow(voices) }, r, TextPlanner())

    @Test
    fun languageSupport() {
        val t = renderer()
        assertEquals(TextToSpeech.LANG_COUNTRY_AVAILABLE, t.languageStatus("hin", "IND"))
        assertEquals(TextToSpeech.LANG_AVAILABLE, t.languageStatus("hin", ""))
        assertEquals(TextToSpeech.LANG_COUNTRY_AVAILABLE, t.languageStatus("eng", "USA"))
        assertEquals(TextToSpeech.LANG_AVAILABLE, t.languageStatus("eng", "FRA"))
        assertEquals(TextToSpeech.LANG_NOT_SUPPORTED, t.languageStatus("fra", "FRA"))
        assertEquals(TextToSpeech.LANG_NOT_SUPPORTED, t.languageStatus(null, null))
    }

    @Test
    fun languageSupport_missingPacks_isMissingData() {
        val t = renderer(r = FakeRenderer().apply { missing = listOf("dhvaani-hi") })
        assertEquals(TextToSpeech.LANG_MISSING_DATA, t.languageStatus("hin", "IND"))
    }

    @Test
    fun noActiveVoice_errors() = runBlocking<Unit> {
        val sink = Sink()
        assertEquals(TextToSpeech.ERROR_SERVICE, renderer(active = null).synthesize("नमस्ते।", 100, sink))
        assertEquals(-1, sink.startedAt)
    }

    @Test
    fun deletedActiveVoice_errors() = runBlocking<Unit> {
        val sink = Sink()
        assertEquals(TextToSpeech.ERROR_SERVICE, renderer(voices = emptyList()).synthesize("नमस्ते।", 100, sink))
        assertTrue(sink.chunks.isEmpty())
    }

    @Test
    fun missingPacks_errorsNotInstalled() = runBlocking<Unit> {
        val r = FakeRenderer().apply { missing = listOf("audioseal") }
        assertEquals(TextToSpeech.ERROR_NOT_INSTALLED_YET, renderer(r = r).synthesize("Hello.", 100, Sink()))
    }

    @Test
    fun voiceWithoutLanguage_errors() = runBlocking<Unit> {
        val hiOnly = voice.copy(refs = voice.refs - Lang.EN)
        assertEquals(TextToSpeech.ERROR_SERVICE, renderer(voices = listOf(hiOnly)).synthesize("Hello there.", 100, Sink()))
    }

    @Test
    fun pcm16Chunks_respectMaxBuffer() = runBlocking<Unit> {
        val sink = Sink(maxBufferBytes = 300)
        assertEquals(TextToSpeech.SUCCESS, renderer().synthesize("Hello.", 100, sink))
        assertEquals(24000, sink.startedAt)
        assertTrue(sink.chunks.all { it.size <= 300 && it.size % 2 == 0 })
        val all = sink.chunks.fold(ByteArray(0)) { a, b -> a + b }
        assertEquals(2000, all.size)
        // Little-endian PCM16 (x·32767, truncated): 0.5 → 16383 (0x3FFF), -2 → clipped to -32767 (0x8001).
        assertEquals(listOf(0xFF, 0x3F, 0x01, 0x80), all.take(4).map { it.toInt() and 0xFF })
    }

    @Test
    fun otherSampleRate_isResampledTo24k() = runBlocking<Unit> {
        val r = FakeRenderer().apply { rate = 16000; chunk = FloatArray(1600) }
        val sink = Sink(maxBufferBytes = 100_000)
        renderer(r = r).synthesize("Hello.", 100, sink)
        assertEquals(4800, sink.chunks.sumOf { it.size })
    }

    @Test
    fun hindiRequest_usesHiDefaults8_andRate() = runBlocking<Unit> {
        val r = FakeRenderer()
        renderer(r = r).synthesize("नमस्ते दोस्तों। Hello friends.", 200, Sink())
        assertEquals(listOf(Lang.HI, Lang.EN), r.plans.single().map { it.lang })
        assertEquals(listOf(8, 4), r.params.map { it.numSteps })
        assertTrue(r.params.all { it.speed == 1.3f })
    }

    @Test
    fun emptyText_succeedsSilently() = runBlocking<Unit> {
        val sink = Sink()
        assertEquals(TextToSpeech.SUCCESS, renderer().synthesize("   ", 100, sink))
        assertEquals(24000, sink.startedAt)
        assertTrue(sink.chunks.isEmpty())
    }
}
