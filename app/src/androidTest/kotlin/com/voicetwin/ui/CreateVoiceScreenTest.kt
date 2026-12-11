package com.voicetwin.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.voicetwin.createvoice.CreateVoiceActions
import com.voicetwin.createvoice.CreateVoiceContent
import com.voicetwin.createvoice.CreateVoiceState
import com.voicetwin.createvoice.RejectReason
import com.voicetwin.createvoice.message
import com.voicetwin.engine.api.Lang
import com.voicetwin.ui.theme.VoiceTwinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import androidx.compose.ui.test.performScrollTo
import com.voicetwin.createvoice.CreateVoiceViewModel
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CreateVoiceScreenTest {
    @get:Rule val rule = createComposeRule()

    private class Rec : CreateVoiceActions {
        val calls = mutableListOf<String>()
        override fun start() { calls += "start" }
        override fun stop() { calls += "stop" }
        override fun retry() { calls += "retry" }
        override fun editRefText(text: String) { calls += "edit" }
        override fun play() { calls += "play" }
        override fun playCut(index: Int) { calls += "playCut:$index" }
        override fun chooseCut(index: Int) { calls += "cut:$index" }
        override fun skipTest() { calls += "skipTest" }
        override fun accept() { calls += "accept" }
        override fun setName(name: String) { calls += "name" }
        override fun save() { calls += "save" }
        override fun openModels() { calls += "models" }
        override fun openSettings() { calls += "settings" }
    }

    private val sentence = "मेरी सहमति है कि इस ऐप में मेरी आवाज़ की नकल बने, आज आसमान में हल्के बादल हैं।"

    private fun show(state: CreateVoiceState, micDenied: Boolean = false, rec: Rec = Rec()): Rec {
        rule.setContent { VoiceTwinTheme { CreateVoiceContent(state, micDenied, rec) } }
        return rec
    }

    @Test
    fun ready_showsConsentSentence() {
        val rec = show(CreateVoiceState.Ready(Lang.HI, sentence))
        rule.onNodeWithText(sentence).assertIsDisplayed()
        rule.onNodeWithTag("startRecording").performClick()
        assertEquals(listOf("start"), rec.calls)
    }

    @Test
    fun recording_stopDisabledBefore6s() {
        var state by mutableStateOf<CreateVoiceState>(CreateVoiceState.Recording(Lang.HI, sentence, -20f, 3000))
        rule.setContent { VoiceTwinTheme { CreateVoiceContent(state, false, Rec()) } }
        rule.onNodeWithTag("stopRecording").assertIsNotEnabled()
        state = CreateVoiceState.Recording(Lang.HI, sentence, -20f, 6500)
        rule.onNodeWithTag("stopRecording").assertIsEnabled()
        rule.onNodeWithTag("level").assertIsDisplayed()
    }

    @Test
    fun rejected_showsReasonCopy_andRetry() {
        val rec = show(CreateVoiceState.Rejected(Lang.EN, "s", listOf(RejectReason.TOO_NOISY, RejectReason.CONSENT_MISMATCH), "hello"))
        rule.onNodeWithText("• ${RejectReason.TOO_NOISY.message()}").assertIsDisplayed()
        rule.onNodeWithText("• ${RejectReason.CONSENT_MISMATCH.message()}").assertIsDisplayed()
        rule.onNodeWithTag("retry").performClick()
        assertEquals(listOf("retry"), rec.calls)
    }

    @Test
    fun review_acceptDisabledWhenRefTextBlank() {
        show(CreateVoiceState.Review(Lang.HI, "  ", "asr text", 0.05f, null))
        rule.onNodeWithTag("accept").assertIsNotEnabled()
    }

    @Test
    fun missingModels_showsInstallPrompt() {
        val rec = show(CreateVoiceState.MissingModels(listOf("asr-omni", "silero-vad")))
        rule.onNodeWithTag("missingPacks").assertIsDisplayed()
        rule.onNodeWithTag("setupModels").performClick()
        assertEquals(listOf("models"), rec.calls)
    }

    @Test
    fun micDenied_showsExplanationAndSettings() {
        val rec = show(CreateVoiceState.Ready(Lang.HI, sentence), micDenied = true)
        rule.onNodeWithTag("micDenied").assertIsDisplayed()
        rule.onNodeWithTag("openSettings").performClick()
        assertEquals(listOf("settings"), rec.calls)
    }

    @Test
    fun ready_andRecording_showTheSentencesToRead() {
        val prompts = listOf("आज सुबह मैंने गरम चाय के साथ नाश्ता किया।", "मेरे घर के पास एक छोटा सा बगीचा है।")
        var state by mutableStateOf<CreateVoiceState>(CreateVoiceState.Ready(Lang.HI, sentence, prompts))
        rule.setContent { VoiceTwinTheme { CreateVoiceContent(state, false, Rec()) } }
        prompts.forEach { rule.onNodeWithText(it).assertExists() }
        state = CreateVoiceState.Recording(Lang.HI, sentence, -20f, 2000, prompts)
        prompts.forEach { rule.onNodeWithText(it).assertExists() }
    }

    @Test
    fun review_playButtonReadsStopWhilePlaying() {
        var playing by mutableStateOf<Int?>(null)
        val rec = Rec()
        rule.setContent { VoiceTwinTheme { CreateVoiceContent(CreateVoiceState.Review(Lang.HI, "text", "asr text", 0.05f, null), false, rec, playing = playing) } }
        rule.onNodeWithTag("play").assertTextEquals("Play").performClick()
        assertEquals(listOf("play"), rec.calls)
        playing = CreateVoiceViewModel.WHOLE_TAKE
        rule.onNodeWithTag("play").assertTextEquals("Stop")
    }

    @Test
    fun review_letsYouPickAndPlayThePartTheVoiceCopies() {
        val rec = Rec()
        var state by mutableStateOf<CreateVoiceState>(
            CreateVoiceState.Review(Lang.HI, "text", "asr", 0.05f, null, cuts = listOf(0..119999, 120000..239999), cut = 0),
        )
        rule.setContent { VoiceTwinTheme { CreateVoiceContent(state, false, rec, playing = 1) } }
        rule.onNodeWithTag("cuts").performScrollTo()
        rule.onNodeWithText("Part 2, 5.0 to 10.0 s").assertExists()
        rule.onNodeWithTag("playCut:1").assertTextEquals("Stop")
        rule.onNodeWithTag("cut:1").performClick()
        rule.onNodeWithTag("playCut:0").performClick()
        assertEquals(listOf("cut:1", "playCut:0"), rec.calls)
        state = (state as CreateVoiceState.Review).copy(cut = 1, cutBusy = true)
        rule.onNodeWithTag("accept").assertIsNotEnabled()
    }

    @Test
    fun review_oneCut_noPicker() {
        show(CreateVoiceState.Review(Lang.HI, "text", "asr", 0.05f, null, cuts = listOf(0..119999)))
        rule.onNodeWithTag("cuts").assertDoesNotExist()
    }

    @Test
    fun review_whileThePartsAreTested_showsProgress_waits_andCanSkip() {
        val rec = Rec()
        var state by mutableStateOf<CreateVoiceState>(
            CreateVoiceState.Review(
                Lang.HI, "text", "asr", 0.05f, null, cuts = listOf(0..119999, 120000..239999, 240000..359999),
                scores = listOf(0.61f, null, null), testing = 1,
            ),
        )
        rule.setContent { VoiceTwinTheme { CreateVoiceContent(state, false, rec) } }
        rule.onNodeWithTag("cuts").performScrollTo()
        rule.onNodeWithTag("cutsNote").assertTextEquals("Testing part 2 of 3: speaking a test sentence from each part to find the one that sounds most like you.")
        rule.onNodeWithTag("cutScore:0", useUnmergedTree = true).assertTextEquals("Voice match 61%")
        rule.onNodeWithTag("accept").assertIsNotEnabled()
        rule.onNodeWithTag("skipTest").performClick()
        assertEquals(listOf("skipTest"), rec.calls)

        state = (state as CreateVoiceState.Review).copy(scores = listOf(0.61f, 0.77f, 0.70f), testing = null, cut = 1)
        rule.onNodeWithTag("cutScore:1", useUnmergedTree = true).assertTextEquals("Voice match 77%, best")
        rule.onNodeWithTag("cutScore:2", useUnmergedTree = true).assertTextEquals("Voice match 70%")
        rule.onNodeWithTag("skipTest").assertDoesNotExist()
        rule.onNodeWithTag("accept").assertIsEnabled()
    }
}
