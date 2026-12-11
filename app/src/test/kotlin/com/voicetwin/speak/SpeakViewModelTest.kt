package com.voicetwin.speak

import androidx.lifecycle.SavedStateHandle
import com.voicetwin.audio.Pcm
import com.voicetwin.background.FakeKeepAlive
import com.voicetwin.background.Work
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.MissingModelException
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.SynthParams
import com.voicetwin.engine.api.VoiceProfile
import com.voicetwin.text.TextPlanner
import com.voicetwin.text.Utterance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpeakViewModelTest {
    private val main = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(main)
    @After fun tearDown() = Dispatchers.resetMain()

    private val voice = VoiceProfile(
        "v1", "Priya",
        mapOf(Lang.HI to ReferenceClip(Lang.HI, "/hi.wav", "नमस्ते"), Lang.EN to ReferenceClip(Lang.EN, "/en.wav", "hello")),
        1L, consentVerified = true,
    )

    private class FakeSynth : Synthesizer {
        var missing = emptyMap<Lang, List<String>>()
        var missingHq = emptyList<String>()
        val hqFlags = mutableListOf<Boolean>()
        val calls = mutableListOf<Pair<List<Utterance>, (Lang) -> SynthParams>>()
        val missingAsked = mutableListOf<Lang>()
        var events: (List<Utterance>) -> Flow<SpeakEvent> = { flow { emit(SpeakEvent.Sentence(0, 1)); emit(SpeakEvent.Done) } }
        var released = false
        var output: Pcm? = null
        override fun lastOutput(): Pcm? = output
        override fun missingPacks(lang: Lang, highQuality: Boolean): List<String> {
            missingAsked += lang
            return missing[lang].orEmpty() + if (highQuality && lang == Lang.HI) missingHq else emptyList()
        }
        override fun speak(voice: VoiceProfile, plan: List<Utterance>, paramsFor: (Lang) -> SynthParams, highQuality: Boolean): Flow<SpeakEvent> {
            calls += plan to paramsFor
            hqFlags += highQuality
            return events(plan)
        }
        override fun release() { released = true }
        val prepared = mutableListOf<Pair<Lang, Boolean>>()
        override suspend fun prepare(lang: Lang, highQuality: Boolean) { prepared += lang to highQuality; released = false }
    }

    private class FakeStore : OutputStore {
        val saved = mutableListOf<Int>()
        val shared = mutableListOf<Int>()
        var fail = false
        override suspend fun save(samples: FloatArray, sampleRate: Int): SavedClip {
            if (fail) throw java.io.IOException("disk full")
            saved += samples.size
            return SavedClip("content://media/1", "VoiceTwin_x_AI-generated.wav", "Music/VoiceTwin")
        }
        override suspend fun shareCopy(samples: FloatArray, sampleRate: Int): SavedClip {
            shared += samples.size
            return SavedClip("content://share/2", "VoiceTwin_x_AI-generated.wav", "cache")
        }
    }

    private val voices = MutableStateFlow(listOf(voice))
    private val synth = FakeSynth()
    private val store = FakeStore()
    private var nowMs = 0L
    private val keepAlive = FakeKeepAlive()

    private class FakeClips : ClipLibrary {
        val all = MutableStateFlow<Map<String, List<Pair<Clip, Pcm>>>>(emptyMap())
        var failAdd = false
        override fun clips(voiceId: String) = all.map { m -> m[voiceId].orEmpty().map { it.first } }
        override suspend fun add(voiceId: String, text: String, engine: String, pcm: Pcm): Clip {
            if (failAdd) throw java.io.IOException("disk full")
            val c = Clip("${all.value[voiceId].orEmpty().size}-0000abcd", text, engine, pcm.samples.size * 1000L / pcm.sampleRate, 0)
            all.update { m -> m + (voiceId to listOf(c to pcm) + m[voiceId].orEmpty()) }
            return c
        }
        override suspend fun load(voiceId: String, clipId: String) = all.value.getValue(voiceId).first { it.first.id == clipId }.second
        override suspend fun delete(voiceId: String, clipId: String) = all.update { m -> m + (voiceId to m[voiceId].orEmpty().filter { it.first.id != clipId }) }
        override suspend fun setMatch(voiceId: String, clipId: String, match: Float) =
            all.update { m -> m + (voiceId to m[voiceId].orEmpty().map { (c, p) -> (if (c.id == clipId) c.copy(match = match) else c) to p }) }
    }

    private var score: Float? = 0.8f
    private val scoredLangs = mutableListOf<Lang>()

    /** Plays until cancelled. */
    private class FakePlayback : ClipPlayback {
        var playing = 0
        val played = mutableListOf<Int>()
        override suspend fun play(samples: FloatArray, sampleRate: Int) {
            played += samples.size; playing++
            try { awaitCancellation() } finally { playing-- }
        }
    }

    private val clips = FakeClips()
    private val playback = FakePlayback()
    private fun vm(id: String = "v1") = SpeakViewModel(
        SavedStateHandle(mapOf("voiceId" to id)), VoiceSource { voices }, synth, TextPlanner(), store, SpeakClock { nowMs }, keepAlive, clips, playback,
        VoiceMatch { _, lang, _ -> scoredLangs += lang; score },
    )

    @Test
    fun speak_devanagari_usesHi_balanced8() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        vm.setText("आज मौसम अच्छा है।")
        vm.speak(); advanceUntilIdle()
        val (plan, params) = synth.calls.single()
        assertEquals(Lang.HI, plan.single().lang)
        assertEquals(8, params(Lang.HI).numSteps)
        assertEquals(SpeakPhase.Idle, vm.ui.value.phase)
    }

    @Test
    fun speak_latin_usesEn_fast4_withSpeed() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        vm.setText("Good morning.")
        vm.setSpeed(1.2f)
        vm.speak(); advanceUntilIdle()
        val (plan, params) = synth.calls.single()
        assertEquals(Lang.EN, plan.single().lang)
        assertEquals(4, params(Lang.EN).numSteps)
        assertEquals(1.2f, params(Lang.EN).speed)
    }

    @Test
    fun chosenPreset_overridesLanguageDefault() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        vm.setText("Hello.")
        vm.setPreset(StepsPreset.QUALITY)
        vm.speak(); advanceUntilIdle()
        assertEquals(16, synth.calls.single().second(Lang.EN).numSteps)
    }

    @Test
    fun emojiOnly_showsNothingToSpeak() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        vm.setText("🙂 !!")
        vm.speak(); advanceUntilIdle()
        assertTrue(synth.calls.isEmpty())
        assertEquals("Nothing to speak", vm.ui.value.message)
    }

    @Test
    fun missingPacks_showsMissing() = runTest(main) {
        synth.missing = mapOf(Lang.HI to listOf("dhvaani-hi"))
        val vm = vm(); advanceUntilIdle()
        vm.setText("नमस्ते")
        vm.speak(); advanceUntilIdle()
        assertEquals(SpeakPhase.MissingModels(listOf("dhvaani-hi")), vm.ui.value.phase)
        assertTrue(synth.calls.isEmpty())
    }

    @Test
    fun missingModelDuringSpeak_showsMissing() = runTest(main) {
        synth.events = { flow { throw MissingModelException(listOf("vocos-24k")) } }
        val vm = vm(); advanceUntilIdle()
        vm.setText("Hello.")
        vm.speak(); advanceUntilIdle()
        assertEquals(SpeakPhase.MissingModels(listOf("vocos-24k")), vm.ui.value.phase)
    }

    @Test
    fun progress_updatesPerSentence_thenIdle() = runTest(main) {
        val gate = MutableSharedFlow<SpeakEvent>()
        synth.events = { gate }
        val vm = vm(); advanceUntilIdle()
        vm.setText("One. Two.")
        vm.speak(); advanceUntilIdle()
        assertEquals(SpeakPhase.Speaking(0, 2), vm.ui.value.phase)
        gate.emit(SpeakEvent.Sentence(1, 2)); advanceUntilIdle()
        assertEquals(SpeakPhase.Speaking(2, 2), vm.ui.value.phase)
        gate.emit(SpeakEvent.Done); advanceUntilIdle()
        assertEquals(SpeakPhase.Idle, vm.ui.value.phase)
    }

    @Test
    fun cancel_returnsToIdle() = runTest(main) {
        synth.events = { flow { awaitCancellation() } }
        val vm = vm(); advanceUntilIdle()
        vm.setText("Hello.")
        vm.speak(); advanceUntilIdle()
        assertTrue(vm.ui.value.phase is SpeakPhase.Speaking)
        vm.cancel(); advanceUntilIdle()
        assertEquals(SpeakPhase.Idle, vm.ui.value.phase)
    }

    @Test
    fun synthError_showsFailed() = runTest(main) {
        synth.events = { flow { throw IllegalStateException("boom") } }
        val vm = vm(); advanceUntilIdle()
        vm.setText("Hello.")
        vm.speak(); advanceUntilIdle()
        assertTrue(vm.ui.value.phase is SpeakPhase.Failed)
    }

    @Test
    fun unknownVoice_showsNoVoice() = runTest(main) {
        val vm = vm("nope"); advanceUntilIdle()
        assertEquals(SpeakPhase.NoVoice, vm.ui.value.phase)
    }

    @Test
    fun voiceWithoutThatLanguage_fails() = runTest(main) {
        voices.value = listOf(voice.copy(refs = voice.refs - Lang.HI))
        val vm = vm(); advanceUntilIdle()
        vm.setText("नमस्ते")
        vm.speak(); advanceUntilIdle()
        assertTrue(vm.ui.value.phase is SpeakPhase.Failed)
        assertTrue(synth.calls.isEmpty())
    }

    @Test
    fun speakWhileSpeaking_isIgnored() = runTest(main) {
        synth.events = { flow { awaitCancellation() } }
        val vm = vm(); advanceUntilIdle()
        vm.setText("Hello.")
        vm.speak(); advanceUntilIdle()
        vm.speak(); advanceUntilIdle()
        assertEquals(1, synth.calls.size)
    }

    @Test
    fun mixedPlan_checksMissingForBothLanguages() = runTest(main) {
        synth.missing = mapOf(Lang.EN to listOf("zipvoice-en"))
        val vm = vm(); advanceUntilIdle()
        vm.setText("नमस्ते। How are you?")
        vm.speak(); advanceUntilIdle()
        assertEquals(setOf(Lang.HI, Lang.EN), synth.missingAsked.toSet())
        assertEquals(SpeakPhase.MissingModels(listOf("zipvoice-en")), vm.ui.value.phase)
    }

    @Test
    fun mixedPlan_progressCountsAllSentences_andDefaultsPerLanguage() = runTest(main) {
        synth.events = { flow { awaitCancellation() } }
        val vm = vm(); advanceUntilIdle()
        vm.setText("नमस्ते। How are you? Fine.")
        vm.speak(); advanceUntilIdle()
        assertEquals(SpeakPhase.Speaking(0, 3), vm.ui.value.phase)
        val (plan, params) = synth.calls.single()
        assertEquals(listOf(Lang.HI, Lang.EN), plan.map { it.lang })
        assertEquals(8, params(Lang.HI).numSteps)
        assertEquals(4, params(Lang.EN).numSteps)
        vm.cancel(); advanceUntilIdle()
    }

    @Test
    fun hinglish_speaksHindi() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        vm.setText("kya haal hai")
        vm.speak(); advanceUntilIdle()
        assertEquals(Lang.HI, synth.calls.single().first.single().lang)
    }

    @Test
    fun digitsOnly_areSpoken() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        vm.setText("123")
        vm.speak(); advanceUntilIdle()
        assertEquals("one hundred twenty three", synth.calls.single().first.single().text)
    }

    @Test
    fun save_disabledUntilAudio() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        assertFalse(vm.ui.value.canSave)
        vm.save(); advanceUntilIdle()
        assertTrue(store.saved.isEmpty())
        vm.setText("Hello.")
        synth.output = Pcm(FloatArray(2400), 24000)
        vm.speak(); advanceUntilIdle()
        assertTrue(vm.ui.value.canSave)
    }

    @Test
    fun save_writesAndShowsInfo() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        vm.setText("Hello.")
        synth.output = Pcm(FloatArray(2400), 24000)
        vm.speak(); advanceUntilIdle()
        vm.save(); advanceUntilIdle()
        assertEquals(listOf(2400), store.saved)
        assertEquals("Saved to Music/VoiceTwin", vm.ui.value.info)
    }

    @Test
    fun save_failure_showsMessage() = runTest(main) {
        store.fail = true
        val vm = vm(); advanceUntilIdle()
        vm.setText("Hello.")
        synth.output = Pcm(FloatArray(2400), 24000)
        vm.speak(); advanceUntilIdle()
        vm.save(); advanceUntilIdle()
        assertEquals("Could not save the clip.", vm.ui.value.message)
    }

    @Test
    fun share_emitsUri() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        vm.setText("Hello.")
        synth.output = Pcm(FloatArray(2400), 24000)
        vm.speak(); advanceUntilIdle()
        val uri = async { vm.shares.first() }
        vm.share(); advanceUntilIdle()
        assertEquals("content://share/2", uri.await())
        assertEquals(listOf(2400), store.shared)
    }

    @Test
    fun cancel_keepsPartialOutputSavable() = runTest(main) {
        synth.events = { flow { awaitCancellation() } }
        val vm = vm(); advanceUntilIdle()
        vm.setText("Hello.")
        vm.speak(); advanceUntilIdle()
        assertFalse(vm.ui.value.canSave)
        synth.output = Pcm(FloatArray(100), 24000)
        vm.cancel(); advanceUntilIdle()
        assertTrue(vm.ui.value.canSave)
    }

    @Test
    fun newSpeak_clearsSaveUntilDone() = runTest(main) {
        val gate = MutableSharedFlow<SpeakEvent>()
        synth.output = Pcm(FloatArray(100), 24000)
        val vm = vm(); advanceUntilIdle()
        vm.setText("Hello.")
        vm.speak(); advanceUntilIdle()
        assertTrue(vm.ui.value.canSave)
        synth.events = { flow { gate.collect { emit(it) } } }
        vm.speak(); advanceUntilIdle()
        assertFalse(vm.ui.value.canSave)
        vm.cancel(); advanceUntilIdle()
    }

    @Test
    fun missingAudioSeal_blocksSpeak() = runTest(main) {
        synth.missing = mapOf(Lang.EN to listOf("audioseal"))
        val vm = vm(); advanceUntilIdle()
        vm.setText("Hello.")
        vm.speak(); advanceUntilIdle()
        assertEquals(SpeakPhase.MissingModels(listOf("audioseal")), vm.ui.value.phase)
        assertTrue(synth.calls.isEmpty())
    }

    @Test
    fun hq_routesHindiToIndicF5_default16() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        vm.setHighQuality(true)
        vm.setText("आज मौसम अच्छा है। Good morning.")
        vm.speak(); advanceUntilIdle()
        assertEquals(listOf(true), synth.hqFlags)
        val params = synth.calls.single().second
        assertEquals(16, params(Lang.HI).numSteps)
        assertEquals(4, params(Lang.EN).numSteps)
    }

    @Test
    fun hq_off_byDefault() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        assertFalse(vm.ui.value.highQuality)
        vm.setText("आज मौसम अच्छा है।")
        vm.speak(); advanceUntilIdle()
        assertEquals(listOf(false), synth.hqFlags)
        assertEquals(8, synth.calls.single().second(Lang.HI).numSteps)
    }

    @Test
    fun hq_missingPack_showsMissing() = runTest(main) {
        synth.missingHq = listOf("indicf5-hi")
        val vm = vm(); advanceUntilIdle()
        vm.setHighQuality(true)
        vm.setText("आज मौसम अच्छा है।")
        vm.speak(); advanceUntilIdle()
        assertEquals(SpeakPhase.MissingModels(listOf("indicf5-hi")), vm.ui.value.phase)
    }

    @Test
    fun speak_listsEverySentence_withItsLanguageAndEngine() = runTest(main) {
        synth.events = { flow { awaitCancellation() } }
        val vm = vm(); advanceUntilIdle()
        vm.setText("नमस्ते। How are you? Fine.")
        vm.speak(); advanceUntilIdle()
        val lines = vm.ui.value.lines
        assertEquals(listOf(Lang.HI to "DhVaani", Lang.EN to "ZipVoice", Lang.EN to "ZipVoice"), lines.map { it.lang to it.engine })
        assertEquals("How are you?", lines[1].text)
        vm.cancel(); advanceUntilIdle()
    }

    @Test
    fun hq_namesIndicF5_forHindiLines() = runTest(main) {
        synth.events = { flow { awaitCancellation() } }
        val vm = vm(); advanceUntilIdle()
        vm.setHighQuality(true)
        vm.setText("आज मौसम अच्छा है। Good morning.")
        vm.speak(); advanceUntilIdle()
        assertEquals(listOf("IndicF5", "ZipVoice"), vm.ui.value.lines.map { it.engine })
        vm.cancel(); advanceUntilIdle()
    }

    @Test
    fun eachSentence_getsTheLevelsOfItsOwnAudio() = runTest(main) {
        val gate = MutableSharedFlow<SpeakEvent>()
        synth.events = { gate }
        val vm = vm(); advanceUntilIdle()
        vm.setText("One. Two.")
        vm.speak(); advanceUntilIdle()
        assertEquals(null, vm.ui.value.live)
        synth.output = Pcm(FloatArray(24000) { 0.3f }, 24000)
        gate.emit(SpeakEvent.Sentence(0, 2)); advanceUntilIdle()
        assertEquals(0, vm.ui.value.live?.sentence)
        assertEquals(Levels.PER_SECOND, vm.ui.value.live?.values?.size)
        synth.output = Pcm(FloatArray(24000 + 12000) { 0.3f }, 24000)
        gate.emit(SpeakEvent.Sentence(1, 2)); advanceUntilIdle()
        assertEquals(1, vm.ui.value.live?.sentence)
        assertEquals(Levels.PER_SECOND / 2, vm.ui.value.live?.values?.size)
        gate.emit(SpeakEvent.Done); advanceUntilIdle()
    }

    @Test
    fun firstAudio_isTimedFromSpeak() = runTest(main) {
        val gate = MutableSharedFlow<SpeakEvent>()
        synth.events = { gate }
        val vm = vm(); advanceUntilIdle()
        vm.setText("One. Two.")
        nowMs = 10_000
        vm.speak(); advanceUntilIdle()
        assertEquals(null, vm.ui.value.firstAudioMs)
        nowMs = 11_800
        gate.emit(SpeakEvent.Sentence(0, 2)); advanceUntilIdle()
        nowMs = 15_000
        gate.emit(SpeakEvent.Sentence(1, 2)); advanceUntilIdle()
        assertEquals(1_800L, vm.ui.value.firstAudioMs)
        gate.emit(SpeakEvent.Done); advanceUntilIdle()
        assertEquals(1_800L, vm.ui.value.firstAudioMs)
    }

    @Test
    fun tooHot_stopsWithAClearMessage() = runTest(main) {
        synth.events = { flow { emit(SpeakEvent.Sentence(0, 2)); throw TooHotException() } }
        val vm = vm(); advanceUntilIdle()
        vm.setText("One. Two.")
        vm.speak(); advanceUntilIdle()
        assertEquals(SpeakPhase.Failed(SpeakViewModel.TOO_HOT), vm.ui.value.phase)
    }

    @Test
    fun speaking_keepsTheAppAliveWithProgress_thenReleases() = runTest(main) {
        val gate = MutableSharedFlow<Unit>()
        synth.events = { flow { emit(SpeakEvent.Sentence(0, 2)); gate.first(); emit(SpeakEvent.Sentence(1, 2)); emit(SpeakEvent.Done) } }
        val vm = vm(); advanceUntilIdle()
        vm.setText("One. Two.")
        vm.speak(); advanceUntilIdle()
        assertEquals(FakeKeepAlive.Notice(Work.SPEAKING, "Speaking with Priya", "Sentence 1 of 2"), keepAlive.current)
        assertEquals("Preparing the first sentence", keepAlive.held.first().text)
        gate.emit(Unit); advanceUntilIdle()
        assertEquals(SpeakPhase.Idle, vm.ui.value.phase)
        assertEquals(null, keepAlive.current)
    }

    @Test
    fun stopOnTheNotification_stopsSpeaking() = runTest(main) {
        synth.events = { flow { awaitCancellation() } }
        val vm = vm(); advanceUntilIdle()
        vm.setText("Hello.")
        vm.speak(); advanceUntilIdle()
        keepAlive.stop(); advanceUntilIdle()
        assertEquals(SpeakPhase.Idle, vm.ui.value.phase)
        assertEquals(null, keepAlive.current)
    }

    @Test
    fun cancelAndFailure_releaseTheKeepAlive() = runTest(main) {
        synth.events = { flow { awaitCancellation() } }
        val vm = vm(); advanceUntilIdle()
        vm.setText("Hello.")
        vm.speak(); advanceUntilIdle()
        vm.cancel(); advanceUntilIdle()
        assertEquals(null, keepAlive.current)
        synth.events = { flow { throw IllegalStateException("boom") } }
        vm.speak(); advanceUntilIdle()
        assertTrue(vm.ui.value.phase is SpeakPhase.Failed)
        assertEquals(null, keepAlive.current)
    }

    @Test
    fun speakRightAfterStop_keepsTheNewNotice() = runTest(main) {
        synth.events = { flow { awaitCancellation() } }
        val vm = vm(); advanceUntilIdle()
        vm.setText("Hello.")
        vm.speak(); advanceUntilIdle()
        vm.cancel()
        vm.speak(); advanceUntilIdle()
        assertEquals(Work.SPEAKING, keepAlive.current?.work)
        vm.cancel(); advanceUntilIdle()
    }

    private fun kotlinx.coroutines.test.TestScope.spokenClip(
        vm: SpeakViewModel, text: String = "आज मौसम अच्छा है।", samples: Int = 4800,
    ): Clip {
        vm.setText(text)
        synth.output = Pcm(FloatArray(samples), 24000)
        vm.speak(); advanceUntilIdle()
        return vm.ui.value.clips.first()
    }

    @Test
    fun finishedSpeak_isKeptAsAClip() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        val c = spokenClip(vm)
        assertEquals("आज मौसम अच्छा है।", c.text)
        assertEquals("DhVaani", c.engine)
        assertEquals(200L, c.durationMs)
        assertEquals(SpeakPhase.Idle, vm.ui.value.phase)
    }

    @Test
    fun mixedSpeak_namesBothEngines() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        assertEquals("DhVaani + ZipVoice", spokenClip(vm, "नमस्ते। How are you?").engine)
    }

    @Test
    fun stoppedSpeak_isNotKept() = runTest(main) {
        synth.events = { flow { emit(SpeakEvent.Sentence(0, 2)); awaitCancellation() } }
        synth.output = Pcm(FloatArray(4800), 24000)
        val vm = vm(); advanceUntilIdle()
        vm.setText("One. Two.")
        vm.speak(); advanceUntilIdle()
        vm.cancel(); advanceUntilIdle()
        assertTrue(vm.ui.value.clips.isEmpty())
        assertTrue(vm.ui.value.canSave)
    }

    @Test
    fun playClip_replaysWithoutGenerating_andTappingAgainStops() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        val c = spokenClip(vm)
        vm.playClip(c.id); advanceUntilIdle()
        assertEquals(1, synth.calls.size)
        assertEquals(listOf(4800), playback.played)
        assertEquals(c.id, vm.ui.value.playingClip)
        assertEquals(Work.PLAYING, keepAlive.current?.work)
        vm.playClip(c.id); advanceUntilIdle()
        assertEquals(0, playback.playing)
        assertEquals(null, vm.ui.value.playingClip)
        assertEquals(null, keepAlive.current)
    }

    @Test
    fun anotherClip_replacesThePlayingOne() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        val a = spokenClip(vm, "Hello.")
        val b = spokenClip(vm, "Bye.")
        vm.playClip(a.id); advanceUntilIdle()
        vm.playClip(b.id); advanceUntilIdle()
        assertEquals(1, playback.playing)
        assertEquals(b.id, vm.ui.value.playingClip)
        assertEquals(Work.PLAYING, keepAlive.current?.work)
        vm.stopClip(); advanceUntilIdle()
    }

    @Test
    fun speaking_stopsAPlayingClip_andStopOnTheNotificationStopsAClip() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        val c = spokenClip(vm)
        vm.playClip(c.id); advanceUntilIdle()
        vm.speak(); advanceUntilIdle()
        assertEquals(0, playback.playing)
        vm.playClip(c.id); advanceUntilIdle()
        keepAlive.stop(); advanceUntilIdle()
        assertEquals(0, playback.playing)
        assertEquals(null, vm.ui.value.playingClip)
    }

    @Test
    fun deleteClip_stopsItAndRemovesIt() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        val c = spokenClip(vm)
        vm.playClip(c.id); advanceUntilIdle()
        vm.deleteClip(c.id); advanceUntilIdle()
        assertEquals(0, playback.playing)
        assertTrue(vm.ui.value.clips.isEmpty())
    }

    @Test
    fun saveAndShareClip_useTheKeptAudio() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        val c = spokenClip(vm)
        synth.output = null
        vm.saveClip(c.id); advanceUntilIdle()
        assertEquals(listOf(4800), store.saved)
        val uri = async { vm.shares.first() }
        vm.shareClip(c.id); advanceUntilIdle()
        assertEquals("content://share/2", uri.await())
    }

    @Test
    fun keepingFails_speakStillSucceeds_withANote() = runTest(main) {
        clips.failAdd = true
        val vm = vm(); advanceUntilIdle()
        vm.setText("Hello.")
        synth.output = Pcm(FloatArray(4800), 24000)
        vm.speak(); advanceUntilIdle()
        assertEquals(SpeakPhase.Idle, vm.ui.value.phase)
        assertEquals("Could not keep this clip to play again.", vm.ui.value.message)
    }

    @Test
    fun keptClip_getsAVoiceMatch_inItsMainLanguage() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        val c = spokenClip(vm, "नमस्ते। आप कैसे हैं? How are you?", samples = 3 * 24000)
        assertEquals(0.8f, c.match!!, 1e-6f)
        assertEquals(listOf(Lang.HI), scoredLangs)
    }

    @Test
    fun clipUnderTwoSeconds_isNotScored() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        assertEquals(null, spokenClip(vm, "Hello.", samples = 24000 * 19 / 10).match)
        assertEquals(emptyList<Lang>(), scoredLangs)
    }

    @Test
    fun unmeasurableMatch_leavesTheClipUnscored() = runTest(main) {
        score = null
        val vm = vm(); advanceUntilIdle()
        assertEquals(null, spokenClip(vm, "Hello.", samples = 3 * 24000).match)
    }

    @Test
    fun typing_loadsThatLanguagesEngine_afterAShortPause() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        vm.setText("नम")
        advanceTimeBy(300)
        vm.setText("नमस्ते")
        advanceTimeBy(SpeakViewModel.PREPARE_AFTER_MS - 1); runCurrent()
        assertTrue(synth.prepared.isEmpty())
        advanceTimeBy(2); runCurrent()
        assertEquals(listOf(Lang.HI to false), synth.prepared)
        vm.setHighQuality(true)
        advanceTimeBy(SpeakViewModel.PREPARE_AFTER_MS + 1); runCurrent()
        assertEquals(Lang.HI to true, synth.prepared.last())
    }

    @Test
    fun engineIsFreed_afterTwoIdleMinutes_notWhileInUse() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        vm.setText("Hello.")
        vm.speak(); runCurrent()
        assertFalse(synth.released)
        advanceTimeBy(SpeakViewModel.IDLE_RELEASE_MS - 1_000); runCurrent()
        assertFalse(synth.released)
        vm.speak(); runCurrent() // speaking again restarts the idle clock
        advanceTimeBy(SpeakViewModel.IDLE_RELEASE_MS - 1_000); runCurrent()
        assertFalse(synth.released)
        advanceTimeBy(2_000); runCurrent()
        assertTrue(synth.released)
    }

    @Test
    fun noRecordingForTheTypedLanguage_nothingIsLoaded() = runTest(main) {
        voices.value = listOf(voice.copy(refs = mapOf(Lang.EN to voice.refs.getValue(Lang.EN))))
        val vm = vm(); advanceUntilIdle()
        vm.setText("नमस्ते")
        advanceTimeBy(SpeakViewModel.PREPARE_AFTER_MS + 1); runCurrent()
        assertTrue(synth.prepared.isEmpty())
    }
}

