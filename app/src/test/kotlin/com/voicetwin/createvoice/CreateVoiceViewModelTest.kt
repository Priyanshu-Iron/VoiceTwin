package com.voicetwin.createvoice

import com.voicetwin.engine.api.MissingModelException
import androidx.lifecycle.SavedStateHandle
import com.voicetwin.audio.RecorderEvent
import com.voicetwin.background.FakeKeepAlive
import com.voicetwin.background.Work
import com.voicetwin.audio.TakeRecorder
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.SpeakerEmbedder
import com.voicetwin.engine.api.SpeechDetector
import com.voicetwin.engine.api.Transcriber
import com.voicetwin.engine.api.Transcript
import com.voicetwin.engine.api.VoiceProfile
import com.voicetwin.safety.ConsentPool
import com.voicetwin.voices.NewTake
import java.util.Random
import javax.inject.Provider
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CreateVoiceViewModelTest {
    private val main = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(main)
    @After fun tearDown() = Dispatchers.resetMain()

    private val pool = ConsentPool(
        hi = listOf("मेरी सहमति है कि इस ऐप में मेरी आवाज़ की नकल बने, आज बादल हैं", "इस ऐप को मेरी आवाज़ की नकल बनाने की मेरी सहमति है, फूल खिले हैं"),
        en = listOf("I agree that this app may copy my voice, and the train left early", "This app has my consent to clone my voice, a breeze moved"),
    )

    private fun raw(): FloatArray {
        val rnd = Random(3)
        return FloatArray(6 * 48000) { i ->
            val tone = if (i in 48000 until 5 * 48000) 0.1 * sqrt(2.0) * sin(2 * PI * 200 * i / 48000) else 0.0
            (tone + 1e-4 * rnd.nextGaussian()).toFloat()
        }
    }

    private class Asr : Transcriber {
        var text = ""
        var calls = 0
        override suspend fun transcribe(samples: FloatArray, sr: Int, lang: Lang?): Transcript { calls++; return Transcript(text, lang) }
    }

    private class Recorder(private val hang: Boolean = false, private val samples: () -> FloatArray) : TakeRecorder {
        override fun record(maxMs: Long, stop: StateFlow<Boolean>): Flow<RecorderEvent> = flow {
            emit(RecorderEvent.Level(-20f, 50))
            if (hang) awaitCancellation()
            emit(RecorderEvent.Finished(samples()))
        }
    }

    private class Env : CreateVoiceEnv {
        var missing = emptyList<String>()
        var saveError: Exception? = null
        val saved = mutableListOf<Pair<String, List<NewTake>>>()
        var released = false
        override suspend fun missingPacks() = missing
        override suspend fun save(name: String, takes: List<NewTake>): VoiceProfile {
            saveError?.let { throw it }
            saved += name to takes
            return VoiceProfile("id-1", name, takes.associate { it.lang to ReferenceClip(it.lang, "x", it.refText) }, 0, true)
        }
        /** Takes playing now: a fake take plays until it is cancelled. */
        var playing = 0
        var plays = 0
        val lengths = mutableListOf<Int>()
        override suspend fun play(samples: FloatArray, sampleRate: Int) {
            plays++; playing++; lengths += samples.size
            try { awaitCancellation() } finally { playing-- }
        }
        override fun release() { released = true }
        var savedVoice: VoiceProfile? = null
        var refEmbedding = floatArrayOf(1f, 0f)
        val replaced = mutableListOf<Pair<String, NewTake>>()
        override suspend fun voice(id: String) = savedVoice?.takeIf { it.id == id }
        override suspend fun embed(wavPath: String) = refEmbedding
        override suspend fun replaceTake(voiceId: String, take: NewTake) { replaced += voiceId to take }
    }

    private val asr = Asr()
    private val env = Env()
    private var vadSegs = listOf(16000 until 80000)
    private val keepAlive = FakeKeepAlive()
    private val heldDuringProcessing = mutableListOf<FakeKeepAlive.Notice?>()
    private val firstEmbeddings = mutableListOf<FloatArray?>()

    /** Test-sentence runner: [speech] is what each trial returns (null: engine missing), numbered by call. */
    private class Trial : PromptTrial {
        var calls = 0
        var hang = false
        var released = 0
        var speech: (Int) -> FloatArray? = { null }
        val texts = mutableListOf<String>()
        override suspend fun speak(lang: Lang, prompt24k: FloatArray, promptText: String): FloatArray? {
            texts += promptText
            if (hang) awaitCancellation()
            return speech(++calls)
        }
        override fun release() { released++ }
    }
    private val trial = Trial()

    /** Embedding of trial speech: the speech's first sample picks it ([1, 0] is the whole take's). */
    private var speechEmbedding: (Float) -> FloatArray = { floatArrayOf(0f, 1f) }

    private fun TestScope.vm(recorder: TakeRecorder = Recorder { raw() }, saved: SavedStateHandle = SavedStateHandle()): CreateVoiceViewModel {
        val vad = object : SpeechDetector { override suspend fun segments(samples16k: FloatArray) = vadSegs }
        val spk = object : SpeakerEmbedder { override suspend fun embed(samples16k: FloatArray) = floatArrayOf(1f, 0f) }
        val processor = object : TakeProcessing {
            val real = TakeProcessor(Provider { vad }, Provider { asr }, Provider { spk }, main)
            override suspend fun process(raw48k: FloatArray, lang: Lang, consentSentence: String, firstEmbedding: FloatArray?, prompts: List<String>): TakeOutcome {
                firstEmbeddings += firstEmbedding
                heldDuringProcessing += keepAlive.current
                return real.process(raw48k, lang, consentSentence, firstEmbedding, prompts)
            }
            override suspend fun transcribePrompt(ref24k: FloatArray, range: IntRange, lang: Lang) = real.transcribePrompt(ref24k, range, lang)
            override suspend fun embed24k(x24k: FloatArray) = speechEmbedding(x24k[0])
        }
        return CreateVoiceViewModel(saved, recorder, processor, pool, env, keepAlive, trial).also { advanceUntilIdle() }
    }

    private fun readCorrectly(vm: CreateVoiceViewModel) {
        asr.text = (vm.state.value as CreateVoiceState.Ready).sentence + " and some more words"
    }

    @Test
    fun fullFlow_hiThenEn_saves() = runTest(main) {
        val vm = vm()
        assertEquals(Lang.HI, (vm.state.value as CreateVoiceState.Ready).lang)
        readCorrectly(vm); vm.start(); advanceUntilIdle()
        assertTrue(vm.state.value.toString(), vm.state.value is CreateVoiceState.Review)
        vm.accept(); advanceUntilIdle()
        assertEquals(Lang.EN, (vm.state.value as CreateVoiceState.Ready).lang)
        readCorrectly(vm); vm.start(); advanceUntilIdle()
        vm.editRefText("Edited English text"); vm.accept(); advanceUntilIdle()
        assertTrue(vm.state.value is CreateVoiceState.Naming)
        vm.setName("Priya"); vm.save(); advanceUntilIdle()
        assertEquals("id-1", (vm.state.value as CreateVoiceState.Saved).profileId)
        assertEquals(null, firstEmbeddings[0])
        assertTrue(firstEmbeddings[1]!!.contentEquals(floatArrayOf(1f, 0f)))
        val (name, takes) = env.saved.single()
        assertEquals("Priya", name)
        assertEquals("Edited English text", takes.first { it.lang == Lang.EN }.refText)
        // The engine prompt cut by TakeProcessor must survive accept() (editing the text must not drop it).
        assertTrue(takes.all { it.promptRange24k != null && it.promptAsr != null })
    }

    @Test
    fun rejected_retry_newSentence() = runTest(main) {
        val vm = vm()
        val first = (vm.state.value as CreateVoiceState.Ready).sentence
        asr.text = "something unrelated entirely, nothing like the consent sentence at all"
        vm.start(); advanceUntilIdle()
        val r = vm.state.value as CreateVoiceState.Rejected
        assertEquals(listOf(RejectReason.CONSENT_MISMATCH), r.reasons)
        vm.retry(); advanceUntilIdle()
        val again = vm.state.value as CreateVoiceState.Ready
        assertEquals(Lang.HI, again.lang)
        assertNotEquals(first, again.sentence)
    }

    @Test
    fun backgroundDuringRecording_discardsTake() = runTest(main) {
        val vm = vm(Recorder(hang = true) { raw() })
        val ready = vm.state.value as CreateVoiceState.Ready
        vm.start(); advanceUntilIdle()
        assertTrue(vm.state.value is CreateVoiceState.Recording)
        vm.cancelRecording(); advanceUntilIdle()
        assertEquals(ready, vm.state.value)
        assertEquals(0, asr.calls)
    }

    @Test
    fun missingModels_state() = runTest(main) {
        env.missing = listOf("asr-omni")
        val vm = vm()
        assertEquals(CreateVoiceState.MissingModels(listOf("asr-omni")), vm.state.value)
        env.missing = emptyList()
        vm.recheckModels(); advanceUntilIdle()
        assertTrue(vm.state.value is CreateVoiceState.Ready)
    }

    @Test
    fun missingModelDuringProcessing_showsMissing() = runTest(main) {
        val vm = vm()
        asr.text = "x"
        val throwing = object : TakeProcessing {
            override suspend fun process(raw48k: FloatArray, lang: Lang, consentSentence: String, firstEmbedding: FloatArray?, prompts: List<String>): TakeOutcome =
                throw MissingModelException(listOf("silero-vad"))
        }
        val vm2 = CreateVoiceViewModel(SavedStateHandle(), Recorder { raw() }, throwing, pool, env, keepAlive, trial).also { advanceUntilIdle() }
        vm2.start(); advanceUntilIdle()
        assertEquals(CreateVoiceState.MissingModels(listOf("silero-vad")), vm2.state.value)
        vm.hashCode()
    }

    @Test
    fun saveFailure_showsFailed() = runTest(main) {
        val vm = vm()
        readCorrectly(vm); vm.start(); advanceUntilIdle(); vm.accept(); advanceUntilIdle()
        readCorrectly(vm); vm.start(); advanceUntilIdle(); vm.accept(); advanceUntilIdle()
        env.saveError = IllegalStateException("disk full")
        vm.setName("A"); vm.save(); advanceUntilIdle()
        assertTrue((vm.state.value as CreateVoiceState.Failed).message.contains("disk full"))
        env.saveError = null
        vm.retry(); advanceUntilIdle()
        assertEquals(CreateVoiceState.Naming("A"), vm.state.value)
    }

    @Test
    fun ready_showsTwoPromptsToRead_inTheTakesLanguage_keptWhileRecording() = runTest(main) {
        val vm = vm(Recorder(hang = true) { raw() })
        val ready = vm.state.value as CreateVoiceState.Ready
        assertEquals(2, ready.prompts.size)
        assertTrue(ReadingPrompts.HI.containsAll(ready.prompts))
        vm.start(); advanceUntilIdle()
        assertEquals(ready.prompts, (vm.state.value as CreateVoiceState.Recording).prompts)
        vm.cancelRecording(); advanceUntilIdle()
        assertEquals(ready.prompts, (vm.state.value as CreateVoiceState.Ready).prompts)
    }

    @Test
    fun englishTake_getsEnglishPrompts() = runTest(main) {
        val vm = vm()
        readCorrectly(vm); vm.start(); advanceUntilIdle()
        vm.accept(); advanceUntilIdle()
        val ready = vm.state.value as CreateVoiceState.Ready
        assertEquals(Lang.EN, ready.lang)
        assertTrue(ReadingPrompts.EN.containsAll(ready.prompts))
    }

    private fun TestScope.inReview(): CreateVoiceViewModel {
        val vm = vm()
        readCorrectly(vm); vm.start(); advanceUntilIdle()
        assertTrue(vm.state.value.toString(), vm.state.value is CreateVoiceState.Review)
        return vm
    }

    @Test
    fun playTake_playsUntilTappedAgain() = runTest(main) {
        val vm = inReview()
        vm.playTake(); advanceUntilIdle()
        assertEquals(1, env.playing)
        assertEquals(CreateVoiceViewModel.WHOLE_TAKE, vm.playing.value)
        vm.playTake(); advanceUntilIdle()
        assertEquals(0, env.playing)
        assertEquals(null, vm.playing.value)
        assertEquals(1, env.plays)
    }

    @Test
    fun recordAgain_stopsThePlayback() = runTest(main) {
        val vm = inReview()
        vm.playTake(); advanceUntilIdle()
        vm.retry(); advanceUntilIdle()
        assertTrue(vm.state.value is CreateVoiceState.Ready)
        assertEquals(0, env.playing)
        assertEquals(null, vm.playing.value)
    }

    @Test
    fun useThisTake_stopsThePlayback_beforeTheNextSentencesShow() = runTest(main) {
        val vm = inReview()
        vm.playTake(); advanceUntilIdle()
        vm.accept(); advanceUntilIdle()
        assertEquals(Lang.EN, (vm.state.value as CreateVoiceState.Ready).lang)
        assertEquals(0, env.playing)
    }

    @Test
    fun background_stopsThePlayback() = runTest(main) {
        val vm = inReview()
        vm.playTake(); advanceUntilIdle()
        vm.onBackground(); advanceUntilIdle()
        assertEquals(0, env.playing)
        assertTrue(vm.state.value is CreateVoiceState.Review)
    }

    @Test
    fun checkingATake_keepsTheAppAlive_thenReleases() = runTest(main) {
        inReview()
        assertEquals(listOf(FakeKeepAlive.Notice(Work.CHECKING_TAKE, "Checking your Hindi take", null)), heldDuringProcessing)
        assertEquals(null, keepAlive.current)
    }

    private val existing = VoiceProfile(
        "voice-7", "Priya",
        mapOf(Lang.HI to ReferenceClip(Lang.HI, "/hi.wav", "पुराना"), Lang.EN to ReferenceClip(Lang.EN, "/en.wav", "old")), 1L, true,
    )

    private fun retakeArgs(lang: Lang) = SavedStateHandle(mapOf(CreateVoiceViewModel.ARG_VOICE to "voice-7", CreateVoiceViewModel.ARG_LANG to lang.name))

    @Test
    fun retakeHindi_comparesWithTheEnglishTake_andReplacesOnlyHindi() = runTest(main) {
        env.savedVoice = existing
        val vm = vm(saved = retakeArgs(Lang.HI))
        assertEquals(CreateVoiceViewModel.Retake("voice-7", Lang.HI), vm.retake)
        assertEquals(Lang.HI, (vm.state.value as CreateVoiceState.Ready).lang)
        readCorrectly(vm); vm.start(); advanceUntilIdle()
        assertTrue(firstEmbeddings.single()!!.contentEquals(floatArrayOf(1f, 0f)))
        vm.accept(); advanceUntilIdle()
        assertEquals(CreateVoiceState.Saved("voice-7"), vm.state.value)
        val (id, take) = env.replaced.single()
        assertEquals("voice-7", id)
        assertEquals(Lang.HI, take.lang)
        assertTrue(env.saved.isEmpty())
    }

    @Test
    fun retake_bySomeoneElse_isRejected() = runTest(main) {
        env.savedVoice = existing
        env.refEmbedding = floatArrayOf(0f, 1f)
        val vm = vm(saved = retakeArgs(Lang.EN))
        readCorrectly(vm); vm.start(); advanceUntilIdle()
        assertEquals(listOf(RejectReason.SPEAKER_MISMATCH), (vm.state.value as CreateVoiceState.Rejected).reasons)
        assertTrue(env.replaced.isEmpty())
    }

    @Test
    fun retake_ofADeletedVoice_fails() = runTest(main) {
        val vm = vm(saved = retakeArgs(Lang.HI))
        assertEquals(CreateVoiceState.Failed("This voice no longer exists."), vm.state.value)
    }

    /** 12 s take read without pauses (one VAD segment 1–11 s): several prompt cuts. */
    private fun longTake() {
        vadSegs = listOf(16000 until 176000)
    }

    private fun longRaw(): FloatArray = FloatArray(12 * 48000) { i -> if (i in 48000 until 11 * 48000) (0.1 * sin(2 * PI * 200 * i / 48000)).toFloat() else 0f }

    @Test
    fun review_offersPromptCuts_andTheChosenOneIsSaved() = runTest(main) {
        longTake()
        val vm = vm(Recorder { longRaw() })
        readCorrectly(vm); vm.start(); advanceUntilIdle()
        val r = vm.state.value as CreateVoiceState.Review
        assertTrue("cuts ${r.cuts}", r.cuts.size >= 2)
        assertEquals(0, r.cut)
        vm.chooseCut(1)
        assertTrue((vm.state.value as CreateVoiceState.Review).cutBusy)
        vm.accept() // ignored while the chosen part is transcribed
        assertTrue(vm.state.value is CreateVoiceState.Review)
        advanceUntilIdle()
        assertEquals(1, (vm.state.value as CreateVoiceState.Review).cut)
        assertEquals(false, (vm.state.value as CreateVoiceState.Review).cutBusy)
        vm.accept(); advanceUntilIdle()
        readCorrectly(vm); vm.start(); advanceUntilIdle()
        vm.accept(); advanceUntilIdle()
        vm.setName("Priya"); vm.save(); advanceUntilIdle()
        val hi = env.saved.single().second.first { it.lang == Lang.HI }
        assertEquals(r.cuts[1], hi.promptRange24k)
    }

    @Test
    fun playCut_playsJustThatPart_andPlayTakeReplacesIt() = runTest(main) {
        longTake()
        val vm = vm(Recorder { longRaw() })
        readCorrectly(vm); vm.start(); advanceUntilIdle()
        val cut = (vm.state.value as CreateVoiceState.Review).cuts[1]
        vm.playCut(1); advanceUntilIdle()
        assertEquals(1, vm.playing.value)
        assertEquals(cut.last - cut.first + 1, env.lengths.single())
        vm.playTake(); advanceUntilIdle()
        assertEquals(CreateVoiceViewModel.WHOLE_TAKE, vm.playing.value)
        assertEquals(1, env.playing)
        vm.playTake(); advanceUntilIdle()
        assertEquals(null, vm.playing.value)
    }

    @Test
    fun review_testsEachPart_andKeepsTheOneThatSoundsMostLikeTheTake() = runTest(main) {
        longTake()
        trial.speech = { n -> FloatArray(2400) { n.toFloat() } }
        speechEmbedding = { v -> if (v == 2f) floatArrayOf(1f, 0f) else floatArrayOf(0.6f, 0.8f) } // part 2 is closest
        val vm = vm(Recorder { longRaw() })
        readCorrectly(vm); vm.start(); advanceUntilIdle()
        val r = vm.state.value as CreateVoiceState.Review
        assertTrue("cuts ${r.cuts}", r.cuts.size >= 2)
        assertEquals(r.cuts.size, trial.calls)
        assertEquals(null, r.testing)
        assertEquals(1, r.cut)
        assertEquals(1f, r.scores[1]!!, 1e-6f)
        assertEquals(0.6f, r.scores[0]!!, 1e-6f)
        assertEquals(null, keepAlive.current)
        assertTrue(trial.released >= 1)
        assertTrue(trial.texts.all { it.isNotBlank() })

        val asrCalls = asr.calls
        vm.chooseCut(0) // its words are already known: no new transcription, no wait
        assertEquals(false, (vm.state.value as CreateVoiceState.Review).cutBusy)
        assertEquals(asrCalls, asr.calls)
        vm.chooseCut(1)

        vm.accept(); advanceUntilIdle()
        readCorrectly(vm); vm.start(); advanceUntilIdle()
        vm.accept(); advanceUntilIdle()
        vm.setName("Priya"); vm.save(); advanceUntilIdle()
        assertEquals(r.cuts[1], env.saved.single().second.first { it.lang == Lang.HI }.promptRange24k)
    }

    @Test
    fun useThisTake_waitsForTheTest_skipKeepsTheCurrentPart() = runTest(main) {
        longTake()
        trial.hang = true
        val vm = vm(Recorder { longRaw() })
        readCorrectly(vm); vm.start(); advanceUntilIdle()
        assertEquals(0, (vm.state.value as CreateVoiceState.Review).testing)
        assertEquals(Work.CHECKING_TAKE, keepAlive.current?.work)
        vm.accept(); advanceUntilIdle()
        assertTrue(vm.state.value is CreateVoiceState.Review)
        vm.skipTest(); advanceUntilIdle()
        val r = vm.state.value as CreateVoiceState.Review
        assertEquals(null, r.testing)
        assertEquals(0, r.cut)
        assertEquals(null, keepAlive.current)
        vm.accept(); advanceUntilIdle()
        assertEquals(Lang.EN, (vm.state.value as CreateVoiceState.Ready).lang)
    }

    @Test
    fun choosingAPartDuringTheTest_stopsTheTest() = runTest(main) {
        longTake()
        trial.hang = true
        val vm = vm(Recorder { longRaw() })
        readCorrectly(vm); vm.start(); advanceUntilIdle()
        vm.chooseCut(1); advanceUntilIdle()
        val r = vm.state.value as CreateVoiceState.Review
        assertEquals(null, r.testing)
        assertEquals(1, r.cut)
    }

    @Test
    fun withoutTheLiveEngine_part1IsUsed_withANote() = runTest(main) {
        longTake()
        val vm = vm(Recorder { longRaw() }) // the fake trial says the engine is missing
        readCorrectly(vm); vm.start(); advanceUntilIdle()
        val r = vm.state.value as CreateVoiceState.Review
        assertEquals(0, r.cut)
        assertEquals(null, r.testing)
        assertEquals("Install the DhVaani model to compare the parts. Part 1 is used.", r.testNote)
    }
}
