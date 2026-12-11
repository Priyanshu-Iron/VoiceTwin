package com.voicetwin.ui

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.voicetwin.ui.home.HomeActions
import com.voicetwin.ui.home.HomeScreen
import com.voicetwin.ui.home.Setup
import com.voicetwin.ui.theme.VoiceTwinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeScreenTest {
    @get:Rule val rule = createComposeRule()

    private var opened = 0
    private val actions = HomeActions({}, {}, { opened++ }, {}, {})

    @Test
    fun missingHindiPack_showsTheChecklist_andOpensModels() {
        val items = Setup.items(emptyList(), emptyList(), listOf("Hindi voice cloning (DhVaani)"), emptyList())
        rule.setContent { VoiceTwinTheme { HomeScreen(actions, items) } }
        rule.onNodeWithTag("setup").performScrollTo()
        rule.onNodeWithText("Needs Hindi voice cloning (DhVaani)").assertExists()
        rule.onNodeWithTag("setup").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun everythingNeededInstalled_noChecklist() {
        rule.setContent { VoiceTwinTheme { HomeScreen(actions, Setup.items(emptyList(), emptyList(), emptyList(), listOf("IndicF5"))) } }
        rule.onNodeWithTag("setup").assertDoesNotExist()
    }
}
