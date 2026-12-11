package com.voicetwin.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.VoiceProfile
import com.voicetwin.ui.theme.VoiceTwinTheme
import com.voicetwin.voices.VoicesContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import androidx.compose.ui.test.performScrollTo
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VoicesScreenTest {
    @get:Rule val rule = createComposeRule()

    private val voice = VoiceProfile(
        "v1", "Priya",
        mapOf(Lang.HI to ReferenceClip(Lang.HI, "/x/ref_hi_24k.wav", "नमस्ते"), Lang.EN to ReferenceClip(Lang.EN, "/x/ref_en_24k.wav", "hello")),
        1_700_000_000_000, consentVerified = true,
    )

    @Test
    fun voicesList_showsProfilesAndConsentChip() {
        rule.setContent { VoiceTwinTheme { VoicesContent(listOf(voice), {}, {}) } }
        rule.onNodeWithText("Priya").assertIsDisplayed()
        rule.onNodeWithTag("consent:v1").assertIsDisplayed()
        rule.onNodeWithText("Hindi").assertIsDisplayed()
        rule.onNodeWithText("English").assertIsDisplayed()
    }

    @Test
    fun deleteVoice_requiresConfirmation() {
        val deleted = mutableListOf<String>()
        rule.setContent { VoiceTwinTheme { VoicesContent(listOf(voice), {}, { deleted += it }) } }
        rule.onNodeWithTag("delete:v1").performClick()
        assertTrue(deleted.isEmpty())
        rule.onNodeWithText("Delete Priya?").assertIsDisplayed()
        rule.onNodeWithTag("confirmDelete").performClick()
        assertEquals(listOf("v1"), deleted)
    }

    @Test
    fun speakButton_opensSpeak() {
        var opened: String? = null
        rule.setContent { VoiceTwinTheme { VoicesContent(listOf(voice), {}, {}, onSpeak = { opened = it }) } }
        rule.onNodeWithTag("speak:v1").performClick()
        assertEquals("v1", opened)
    }

    @Test
    fun useForSystemTts_setsActive() {
        var chosen: String? = null
        rule.setContent { VoiceTwinTheme { VoicesContent(listOf(voice), {}, {}, onUseForTts = { chosen = it }) } }
        rule.onNodeWithTag("tts:v1").performClick()
        assertEquals("v1", chosen)
    }

    @Test
    fun activeVoice_showsChipAndSettingsLink() {
        var opened = false
        rule.setContent { VoiceTwinTheme { VoicesContent(listOf(voice), {}, {}, ttsActive = "v1", onOpenTtsSettings = { opened = true }) } }
        rule.onNodeWithTag("ttsActive:v1").assertIsDisplayed()
        rule.onNodeWithTag("tts:v1").assertDoesNotExist()
        rule.onNodeWithTag("openTtsSettings").performClick()
        assertTrue(opened)
    }

    @Test
    fun recordOneLanguageAgain_opensRetakeForThatLanguage() {
        val asked = mutableListOf<Pair<String, Lang>>()
        rule.setContent { VoiceTwinTheme { VoicesContent(listOf(voice), {}, {}, onRetake = { id, l -> asked += id to l }) } }
        rule.onNodeWithTag("retake:v1:HI").performScrollTo().performClick()
        assertEquals(listOf("v1" to Lang.HI), asked)
    }
}
