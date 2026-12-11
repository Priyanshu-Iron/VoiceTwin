package com.voicetwin.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.VoiceProfile
import com.voicetwin.speak.SpeakActions
import com.voicetwin.speak.SpeakContent
import com.voicetwin.speak.SpeakPhase
import com.voicetwin.speak.SpeakUi
import com.voicetwin.speak.SpokenLine
import com.voicetwin.speak.LiveLevels
import com.voicetwin.speak.StepsPreset
import com.voicetwin.ui.theme.VoiceTwinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import com.voicetwin.speak.Clip
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertTextEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpeakScreenTest {
    @get:Rule val rule = createComposeRule()

    private val voice = VoiceProfile("v1", "Priya", mapOf(Lang.EN to ReferenceClip(Lang.EN, "/e.wav", "hi")), 1L, true)

    private class Recorder : SpeakActions {
        val log = mutableListOf<String>()
        override fun setText(t: String) { log += "text:$t" }
        override fun setPreset(p: StepsPreset) { log += "preset:${p.name}" }
        override fun setSpeed(s: Float) { log += "speed" }
        override fun speak() { log += "speak" }
        override fun cancel() { log += "cancel" }
        override fun openModels() { log += "models" }
        override fun dismiss() { log += "dismiss" }
        override fun save() { log += "save" }
        override fun share() { log += "share" }
        override fun setHighQuality(on: Boolean) { log += "hq:$on" }
        override fun playClip(id: String) { log += "play:$id" }
        override fun saveClip(id: String) { log += "save:$id" }
        override fun shareClip(id: String) { log += "share:$id" }
        override fun deleteClip(id: String) { log += "delete:$id" }
    }

    private fun show(ui: SpeakUi, a: SpeakActions = Recorder()) = rule.setContent { VoiceTwinTheme { SpeakContent(ui, a) } }

    @Test
    fun idle_showsTextPresetsAndSpeak() {
        val a = Recorder()
        // Hold the text in state like the real screen; a fixed "" makes the field resync on focus loss.
        var text by mutableStateOf("")
        val actions = object : SpeakActions by a {
            override fun setText(t: String) { a.setText(t); text = t }
        }
        rule.setContent { VoiceTwinTheme { SpeakContent(SpeakUi(voice = voice, phase = SpeakPhase.Idle, text = text), actions) } }
        rule.onNodeWithTag("text").performTextInput("Hello")
        rule.onNodeWithTag("preset:QUALITY").performClick()
        rule.onNodeWithTag("speed").assertIsDisplayed()
        assertEquals(listOf("text:Hello", "preset:QUALITY"), a.log)
    }

    @Test
    fun idle_emptyText_speakDisabled() {
        show(SpeakUi(voice = voice, phase = SpeakPhase.Idle, text = " "))
        rule.onNodeWithTag("speak").assertIsNotEnabled()
    }

    @Test
    fun speaking_showsProgressAndCancel() {
        val a = Recorder()
        show(SpeakUi(voice = voice, phase = SpeakPhase.Speaking(1, 3), text = "a. b. c."), a)
        rule.onNodeWithTag("progress").assertIsDisplayed()
        rule.onNodeWithText("Sentence 1 of 3").assertIsDisplayed()
        rule.onNodeWithTag("cancel").performClick()
        assertEquals(listOf("cancel"), a.log)
    }

    @Test
    fun speaking_beforeFirstSentence_showsPreparing() {
        show(SpeakUi(voice = voice, phase = SpeakPhase.Speaking(0, 2), text = "a. b."))
        rule.onNodeWithText("Preparing the first sentence…").assertIsDisplayed()
    }

    @Test
    fun missingModels_showsSetup() {
        val a = Recorder()
        show(SpeakUi(voice = voice, phase = SpeakPhase.MissingModels(listOf("dhvaani-hi"))), a)
        rule.onNodeWithTag("missingPacks").assertIsDisplayed()
        rule.onNodeWithTag("setupModels").performClick()
        assertEquals(listOf("models"), a.log)
    }

    @Test
    fun message_isShown() {
        show(SpeakUi(voice = voice, phase = SpeakPhase.Idle, text = "🙂", message = "Nothing to speak"))
        rule.onNodeWithTag("message").assertIsDisplayed()
    }

    @Test
    fun noVoice_showsNotFound() {
        show(SpeakUi(phase = SpeakPhase.NoVoice))
        rule.onNodeWithText("This voice no longer exists.").assertIsDisplayed()
    }

    @Test
    fun noAudioYet_hidesSaveAndShare() {
        show(SpeakUi(voice = voice, phase = SpeakPhase.Idle, text = "Hi."))
        rule.onNodeWithTag("save").assertDoesNotExist()
        rule.onNodeWithTag("share").assertDoesNotExist()
    }

    @Test
    fun afterAudio_saveAndShareAct_andInfoShown() {
        val a = Recorder()
        show(SpeakUi(voice = voice, phase = SpeakPhase.Idle, text = "Hi.", canSave = true, info = "Saved to Music/VoiceTwin"), a)
        rule.onNodeWithTag("save").performClick()
        rule.onNodeWithTag("share").performClick()
        rule.onNodeWithText("Saved to Music/VoiceTwin").assertIsDisplayed()
        assertEquals(listOf("save", "share"), a.log)
    }

    @Test
    fun hqSwitch_toggles() {
        val a = Recorder()
        show(SpeakUi(voice = voice, phase = SpeakPhase.Idle, text = "नमस्ते", highQuality = false), a)
        rule.onNodeWithText("High quality Hindi (slow)").assertIsDisplayed()
        rule.onNodeWithTag("hq").performClick()
        assertEquals(listOf("hq:true"), a.log)
    }

    private val mixed = listOf(
        SpokenLine("Good morning.", Lang.EN, "ZipVoice"),
        SpokenLine("आज मौसम अच्छा है।", Lang.HI, "DhVaani"),
    )

    @Test
    fun speaking_showsEverySentence_andWhoIsSpeakingNow() {
        val live = LiveLevels(1, 40, FloatArray(80) { (it % 10) / 10f })
        show(SpeakUi(voice = voice, phase = SpeakPhase.Speaking(2, 2), text = "x", lines = mixed, live = live))
        rule.onNodeWithText("Good morning.").assertIsDisplayed()
        rule.onNodeWithText("आज मौसम अच्छा है।").assertIsDisplayed()
        rule.onNodeWithText("Speaking Hindi with DhVaani").assertIsDisplayed()
        rule.onNodeWithTag("stage").assertIsDisplayed()
    }

    @Test
    fun afterSpeaking_showsFirstAudioTime() {
        show(SpeakUi(voice = voice, phase = SpeakPhase.Idle, text = "x", lines = mixed, firstAudioMs = 1_840, canSave = true))
        rule.onNodeWithText("First audio in 1.8 s").assertIsDisplayed()
    }

    @Test
    fun idle_stageNamesTheVoice() {
        show(SpeakUi(voice = voice, phase = SpeakPhase.Idle, text = ""))
        rule.onNodeWithTag("stage").assertIsDisplayed()
        rule.onNodeWithText("Priya").assertIsDisplayed()
    }

    @Test
    fun clips_listNewestFirst_andPlayReadsStopWhilePlaying() {
        val a = Recorder()
        val clips = listOf(Clip("2-0000abcd", "Bye for now.", "ZipVoice", 1200, 2_000), Clip("1-0000abcd", "आज मौसम अच्छा है।", "DhVaani", 2400, 1_000, match = 0.804f))
        var playing by mutableStateOf<String?>(null)
        rule.setContent { VoiceTwinTheme { SpeakContent(SpeakUi(voice = voice, phase = SpeakPhase.Idle, clips = clips, playingClip = playing), a) } }
        rule.onNodeWithTag("clips").performScrollTo()
        rule.onNodeWithText("आज मौसम अच्छा है।").assertExists()
        rule.onNodeWithTag("match:1-0000abcd").assertTextEquals("Voice match 80%")
        rule.onNodeWithTag("match:2-0000abcd").assertTextEquals("Too short for voice match") // 1.2 s
        rule.onNodeWithTag("playClip:1-0000abcd").performScrollTo().assertTextEquals("Play").performClick()
        rule.onNodeWithTag("saveClip:1-0000abcd").performClick()
        rule.onNodeWithTag("deleteClip:2-0000abcd").performScrollTo().performClick()
        assertEquals(listOf("play:1-0000abcd", "save:1-0000abcd", "delete:2-0000abcd"), a.log)
        playing = "1-0000abcd"
        rule.onNodeWithTag("playClip:1-0000abcd").assertTextEquals("Stop")
    }

    @Test
    fun noClips_noList() {
        show(SpeakUi(voice = voice, phase = SpeakPhase.Idle))
        rule.onNodeWithTag("clips").assertDoesNotExist()
    }
}
