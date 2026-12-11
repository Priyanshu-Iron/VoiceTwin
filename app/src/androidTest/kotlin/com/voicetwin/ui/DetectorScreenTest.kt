package com.voicetwin.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.voicetwin.detector.DetectPhase
import com.voicetwin.detector.DetectorContent
import com.voicetwin.detector.Verdict
import com.voicetwin.ui.theme.VoiceTwinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DetectorScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun show(phase: DetectPhase, onPick: () -> Unit = {}, onModels: () -> Unit = {}) =
        rule.setContent { VoiceTwinTheme { DetectorContent(phase, onPick, onModels) } }

    @Test
    fun idle_pickButtonActs() {
        var picked = 0
        show(DetectPhase.Idle, onPick = { picked++ })
        rule.onNodeWithTag("pick").performClick()
        assertEquals(1, picked)
    }

    @Test
    fun voiceTwinResult_showsLikelyAndProbability() {
        show(DetectPhase.Result(Verdict.VOICETWIN, 97))
        rule.onNodeWithTag("result").assertIsDisplayed()
        rule.onNodeWithText("AI-generated (VoiceTwin) likely").assertIsDisplayed()
        rule.onNodeWithText("Watermark probability 97 %").assertIsDisplayed()
    }

    @Test
    fun noneResult_showsNotFound() {
        show(DetectPhase.Result(Verdict.NONE, 1))
        rule.onNodeWithText("No VoiceTwin watermark found").assertIsDisplayed()
        rule.onNodeWithTag("probability").assertIsDisplayed()
    }

    @Test
    fun missingModels_offersSetup() {
        var opened = 0
        show(DetectPhase.MissingModels(listOf("audioseal")), onModels = { opened++ })
        rule.onNodeWithTag("setupModels").performClick()
        assertEquals(1, opened)
    }
}
