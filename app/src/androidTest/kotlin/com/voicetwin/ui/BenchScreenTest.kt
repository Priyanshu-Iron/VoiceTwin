package com.voicetwin.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.voicetwin.bench.BenchActions
import com.voicetwin.bench.BenchCase
import com.voicetwin.bench.BenchContent
import com.voicetwin.bench.BenchResult
import com.voicetwin.bench.BenchUi
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.VoiceProfile
import com.voicetwin.ui.theme.VoiceTwinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BenchScreenTest {
    @get:Rule val rule = createComposeRule()

    private val voice = VoiceProfile("v1", "Priya", mapOf(Lang.EN to ReferenceClip(Lang.EN, "/e.wav", "hi")), 1L, true)

    private class Recorder : BenchActions {
        val log = mutableListOf<String>()
        override fun select(id: String) { log += "select:$id" }
        override fun run() { log += "run" }
        override fun cancel() { log += "cancel" }
        override fun export() { log += "export" }
        override fun createVoice() { log += "create" }
    }

    private fun show(ui: BenchUi, a: BenchActions = Recorder()) = rule.setContent { VoiceTwinTheme { BenchContent(ui, a) } }

    @Test
    fun noVoices_offersCreate() {
        val a = Recorder()
        show(BenchUi(voices = emptyList()), a)
        rule.onNodeWithText("Create a voice first to run benchmarks.").assertIsDisplayed()
        rule.onNodeWithTag("createVoice").performClick()
        assertEquals(listOf("create"), a.log)
    }

    @Test
    fun results_tableShowsRtfAndSimilarity() {
        val rows = listOf(
            BenchResult(BenchCase("zipvoice-en", Lang.EN, 4, "t"), "ok", coldLoadMs = 812, firstAudioMs = 900, totalMs = 1500, audioSec = 2.5, rtf = 0.6, peakRssMb = 410.0, rssReset = true, similarity = 0.71),
            BenchResult(BenchCase("indicf5-hi", Lang.HI, 16, "t"), "skipped", note = "missing packs: indicf5-hi"),
        )
        val a = Recorder()
        show(BenchUi(voices = listOf(voice), selected = "v1", rows = rows, total = 2), a)
        rule.onNodeWithTag("row:zipvoice-en:4").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("RTF 0.60 · first audio 0.90 s · load 0.81 s").assertIsDisplayed()
        rule.onNodeWithText("Peak RAM 410 MB · similarity 0.71").assertIsDisplayed()
        rule.onNodeWithText("Skipped: missing packs: indicf5-hi").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("export").performScrollTo().performClick()
        rule.onNodeWithTag("run").performClick()
        assertEquals(listOf("export", "run"), a.log)
    }

    @Test
    fun running_showsProgressAndStop() {
        val a = Recorder()
        show(BenchUi(voices = listOf(voice), selected = "v1", running = true, total = 6), a)
        rule.onNodeWithText("Running case 1 of 6…").assertIsDisplayed()
        rule.onNodeWithTag("export").assertIsNotEnabled()
        rule.onNodeWithTag("stopBench").performClick()
        assertEquals(listOf("cancel"), a.log)
    }
}
