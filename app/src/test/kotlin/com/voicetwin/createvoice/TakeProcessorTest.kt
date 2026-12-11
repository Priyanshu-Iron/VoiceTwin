package com.voicetwin.createvoice

import com.voicetwin.engine.api.MissingModelException
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.SpeakerEmbedder
import com.voicetwin.engine.api.SpeechDetector
import com.voicetwin.engine.api.Transcriber
import com.voicetwin.engine.api.Transcript
import java.util.Random
import javax.inject.Provider
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TakeProcessorTest {
    private val sentence = "I agree that this app may copy my voice, and the morning train left the station early."

    /** 48 kHz: 1 s near-silence, [toneSec] s tone at [rms], 1 s near-silence. */
    private fun raw(rms: Double = 0.1, toneSec: Int = 4, gap: IntRange = IntRange.EMPTY): FloatArray {
        val rnd = Random(3)
        val a = rms * sqrt(2.0)
        return FloatArray((toneSec + 2) * 48000) { i ->
            val tone = if (i in 48000 until (toneSec + 1) * 48000 && i !in gap) a * sin(2 * PI * 200 * i / 48000) else 0.0
            (tone + 1e-4 * rnd.nextGaussian()).toFloat()
        }
    }

    private class FakeAsr(var text: String, val promptText: String = text) : Transcriber {
        var calls = 0
        val lengths = mutableListOf<Int>()
        override suspend fun transcribe(samples: FloatArray, sr: Int, lang: Lang?): Transcript {
            calls++
            lengths += samples.size
            return Transcript(if (calls == 1) text else promptText, lang)
        }
    }

    private class FakeSpk(var emb: FloatArray) : SpeakerEmbedder {
        override suspend fun embed(samples16k: FloatArray) = emb
    }

    private val vad = object : SpeechDetector {
        override suspend fun segments(samples16k: FloatArray) = listOf(16000 until 80000) // 1.0–5.0 s
    }

    private fun processor(asr: Transcriber, spk: SpeakerEmbedder, d: SpeechDetector = vad, dispatcher: CoroutineDispatcher) =
        TakeProcessor(Provider { d }, Provider { asr }, Provider { spk }, dispatcher)

    private fun rms(x: FloatArray) = sqrt(x.sumOf { it.toDouble() * it } / x.size)

    @Test
    fun goodTake_accepted_refIs24kNormalised() = runTest {
        val asr = FakeAsr("$sentence and today I want to talk about trains")
        val out = processor(asr, FakeSpk(floatArrayOf(1f, 0f)), dispatcher = StandardTestDispatcher(testScheduler))
            .process(raw(), Lang.EN, sentence, null, emptyList())
        val take = (out as TakeOutcome.Accepted).take
        assertEquals(0.1, rms(take.ref24k), 0.001)
        assertEquals(asr.text, take.refText)
        assertEquals(0f, take.consentCer, 0f)
        assertEquals(null, take.speakerSim)
        assertEquals(Lang.EN, take.lang)
        assertEquals(6 * 48000, take.raw48k.size)
    }

    @Test
    fun trimKeepsMargins() = runTest {
        val out = processor(FakeAsr(sentence), FakeSpk(floatArrayOf(1f)), dispatcher = StandardTestDispatcher(testScheduler))
            .process(raw(), Lang.EN, sentence, null, emptyList()) as TakeOutcome.Accepted
        // 0.9–5.1 s at 24 kHz
        assertEquals(4.2 * 24000, out.take.ref24k.size.toDouble(), 2.0)
    }

    @Test
    fun quietTake_rejectedBeforeAsr() = runTest {
        val asr = FakeAsr(sentence)
        val out = processor(asr, FakeSpk(floatArrayOf(1f)), dispatcher = StandardTestDispatcher(testScheduler))
            .process(raw(rms = 0.001), Lang.EN, sentence, null, emptyList())
        assertEquals(listOf(RejectReason.TOO_QUIET), (out as TakeOutcome.Rejected).reasons)
        assertEquals(0, asr.calls)
    }

    @Test
    fun noSpeech_rejected() = runTest {
        val silent = object : SpeechDetector { override suspend fun segments(samples16k: FloatArray) = emptyList<IntRange>() }
        val out = processor(FakeAsr(sentence), FakeSpk(floatArrayOf(1f)), silent, StandardTestDispatcher(testScheduler))
            .process(raw(), Lang.EN, sentence, null, emptyList())
        assertEquals(listOf(RejectReason.NO_SPEECH), (out as TakeOutcome.Rejected).reasons)
    }

    @Test
    fun wrongSentence_rejectedConsent_withCer() = runTest {
        val out = processor(FakeAsr("the weather is lovely, let us go for a walk in the park today"), FakeSpk(floatArrayOf(1f)),
            dispatcher = StandardTestDispatcher(testScheduler)).process(raw(), Lang.EN, sentence, null, emptyList())
        val r = out as TakeOutcome.Rejected
        assertEquals(listOf(RejectReason.CONSENT_MISMATCH), r.reasons)
        assertTrue(r.consentCer!! > 0.25f)
        assertTrue(r.transcript!!.startsWith("the weather"))
    }

    @Test
    fun secondTake_differentSpeaker_rejected() = runTest {
        val out = processor(FakeAsr(sentence), FakeSpk(floatArrayOf(0f, 1f)), dispatcher = StandardTestDispatcher(testScheduler))
            .process(raw(), Lang.EN, sentence, floatArrayOf(1f, 0f), emptyList())
        val r = out as TakeOutcome.Rejected
        assertEquals(listOf(RejectReason.SPEAKER_MISMATCH), r.reasons)
        assertEquals(0f, r.speakerSim!!, 1e-6f)
    }

    @Test
    fun secondTake_sameSpeaker_accepted_simRecorded() = runTest {
        val out = processor(FakeAsr(sentence), FakeSpk(floatArrayOf(0.9f, 0.1f)), dispatcher = StandardTestDispatcher(testScheduler))
            .process(raw(), Lang.EN, sentence, floatArrayOf(1f, 0f), emptyList())
        val a = out as TakeOutcome.Accepted
        assertTrue(a.take.speakerSim!! > 0.9f)
        assertEquals(2, a.embedding.size)
    }

    @Test
    fun missingModel_propagates() {
        val p = TakeProcessor(Provider { throw MissingModelException(listOf("silero-vad")) }, Provider { FakeAsr(sentence) },
            Provider { FakeSpk(floatArrayOf(1f)) }, Dispatchers.Unconfined)
        assertThrows(MissingModelException::class.java) { runBlocking { p.process(raw(), Lang.EN, sentence, null, emptyList()) } }
    }

    @Test
    fun accepted_hasPromptRangeAndAsr() = runTest {
        // 8 s of tone (1–9 s) with a pause: VAD segments 1.0–4.0 s and 4.4–9.0 s
        val twoSegs = object : SpeechDetector {
            override suspend fun segments(samples16k: FloatArray) = listOf(16000 until 64000, 70400 until 144000)
        }
        val asr = FakeAsr("$sentence and more words here", promptText = "the morning train")
        val out = processor(asr, FakeSpk(floatArrayOf(1f)), twoSegs, StandardTestDispatcher(testScheduler))
            .process(raw(toneSec = 8, gap = 4 * 48000 until 4 * 48000 + 19200), Lang.EN, sentence, null, emptyList()) as TakeOutcome.Accepted
        // span = 0.9–9.1 s; prompt = second segment 4.3–9.1 s (4.8 s) -> ref24k indices (4.3-0.9)*24000 ..
        val r = out.take.promptRange24k!!
        assertEquals(3.4 * 24000, r.first.toDouble(), 3.0)
        assertEquals(out.take.ref24k.size - 1, r.last)
        assertEquals("the morning train", out.take.promptAsr)
        assertEquals(2, asr.calls)
        assertEquals(4.8 * 16000, asr.lengths[1].toDouble(), 2.0)
    }

    @Test
    fun readWithoutPauses_stillGetsA3to6sPrompt() = runTest {
        // One continuous 8 s VAD segment (someone reading without pausing): the take must not fall
        // back to cloning from the whole take (slow, and worse similarity on the Moto).
        val long = object : SpeechDetector { override suspend fun segments(samples16k: FloatArray) = listOf(16000 until 144000) }
        val asr = FakeAsr(sentence, promptText = "i agree that this app")
        val out = processor(asr, FakeSpk(floatArrayOf(1f)), long, StandardTestDispatcher(testScheduler))
            .process(raw(toneSec = 8), Lang.EN, sentence, null, emptyList()) as TakeOutcome.Accepted
        val r = out.take.promptRange24k!!
        assertTrue((r.last - r.first + 1) / 24000.0 in 3.0..6.0)
        assertEquals("i agree that this app", out.take.promptAsr)
    }

    @Test
    fun readTheShownSentences_refTextIsTheScript_asrTextIsWhatWasHeard() = runTest {
        val prompts = listOf("I usually take a short walk after dinner.")
        val heard = "i agree that this app may copy my voice and the morning train left the station early i usually take a short wok after diner"
        val out = processor(FakeAsr(heard), FakeSpk(floatArrayOf(1f)), dispatcher = StandardTestDispatcher(testScheduler))
            .process(raw(), Lang.EN, sentence, null, prompts) as TakeOutcome.Accepted
        assertEquals("$sentence ${prompts[0]}", out.take.refText)
        assertEquals(heard, out.take.asrText)
    }

    @Test
    fun accepted_offersFollowingPromptCuts_andTranscribesAChosenOne() = runTest {
        val long = object : SpeechDetector { override suspend fun segments(samples16k: FloatArray) = listOf(16000 until 144000) }
        val asr = FakeAsr(sentence, promptText = "i agree that this app")
        val p = processor(asr, FakeSpk(floatArrayOf(1f)), long, StandardTestDispatcher(testScheduler))
        val out = p.process(raw(toneSec = 8), Lang.EN, sentence, null, emptyList()) as TakeOutcome.Accepted
        assertEquals(out.take.promptRange24k, out.promptOptions.first())
        assertTrue(out.promptOptions.size >= 2)
        for (k in 1 until out.promptOptions.size) assertEquals(out.promptOptions[k - 1].last + 1, out.promptOptions[k].first)
        val second = out.promptOptions[1]
        val calls = asr.calls
        assertEquals("i agree that this app", p.transcribePrompt(out.take.ref24k, second, Lang.EN))
        assertEquals(calls + 1, asr.calls)
        assertEquals((second.last - second.first + 1) * 2 / 3.0, asr.lengths.last().toDouble(), 2.0)
    }
}
