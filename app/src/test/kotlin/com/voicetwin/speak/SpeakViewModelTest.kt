package com.voicetwin.speak

import androidx.lifecycle.SavedStateHandle
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.MissingModelException
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.SynthParams
import com.voicetwin.engine.api.VoiceProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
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
        val calls = mutableListOf<Triple<Lang, String, SynthParams>>()
        var events: (Lang) -> Flow<SpeakEvent> = { flow { emit(SpeakEvent.Sentence(0, 1)); emit(SpeakEvent.Done) } }
        var released = false
        override fun missingPacks(lang: Lang) = missing[lang].orEmpty()
        override fun speak(voice: VoiceProfile, lang: Lang, text: String, params: SynthParams): Flow<SpeakEvent> {
            calls += Triple(lang, text, params)
            return events(lang)
        }
        override fun release() { released = true }
    }

    private val voices = MutableStateFlow(listOf(voice))
    private val synth = FakeSynth()
    private fun vm(id: String = "v1") = SpeakViewModel(SavedStateHandle(mapOf("voiceId" to id)), VoiceSource { voices }, synth)

    @Test
    fun speak_devanagari_usesHi_balanced8() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        vm.setText("आज मौसम अच्छा है।")
        vm.speak(); advanceUntilIdle()
        assertEquals(Lang.HI, synth.calls.single().first)
        assertEquals(8, synth.calls.single().third.numSteps)
        assertEquals(SpeakPhase.Idle, vm.ui.value.phase)
    }

    @Test
    fun speak_latin_usesEn_fast4_withSpeed() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        vm.setText("Good morning.")
        vm.setSpeed(1.2f)
        vm.speak(); advanceUntilIdle()
        val (lang, _, p) = synth.calls.single()
        assertEquals(Lang.EN, lang)
        assertEquals(4, p.numSteps)
        assertEquals(1.2f, p.speed)
    }

    @Test
    fun chosenPreset_overridesLanguageDefault() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        vm.setText("Hello.")
        vm.setPreset(StepsPreset.QUALITY)
        vm.speak(); advanceUntilIdle()
        assertEquals(16, synth.calls.single().third.numSteps)
    }

    @Test
    fun emojiOnly_showsNothingToSpeak() = runTest(main) {
        val vm = vm(); advanceUntilIdle()
        vm.setText("🙂 123")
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
}
