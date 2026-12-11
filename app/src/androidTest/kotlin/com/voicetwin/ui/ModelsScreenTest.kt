package com.voicetwin.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.voicetwin.models.Download
import com.voicetwin.models.PackEntry
import com.voicetwin.models.PackFile
import com.voicetwin.models.PackState
import com.voicetwin.ui.models.ModelsActions
import com.voicetwin.ui.models.ModelsScreen
import com.voicetwin.ui.theme.VoiceTwinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ModelsScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun pack(id: String, engine: String, nc: Boolean = false, importOnly: Boolean = false) = PackEntry(
        id = id, engine = engine, title = "Title $id", license = "MIT", licenseUrl = "https://example.org/$id",
        nonCommercial = nc, gated = importOnly, importOnly = importOnly,
        downloads = if (importOnly) emptyList() else listOf(Download("https://example.org/$id.bin", "0".repeat(64), 10)),
        files = listOf(PackFile("$id.bin", "0".repeat(64), 10_000_000)),
    )

    private class Recorder : ModelsActions {
        val calls = mutableListOf<String>()
        override fun download(id: String) { calls += "download:$id" }
        override fun import(id: String) { calls += "import:$id" }
        override fun cancel(id: String) { calls += "cancel:$id" }
        override fun verify(id: String) { calls += "verify:$id" }
        override fun delete(id: String) { calls += "delete:$id" }
    }

    private fun show(rows: List<Pair<PackEntry, PackState>>, actions: ModelsActions = Recorder()) {
        rule.setContent { VoiceTwinTheme { ModelsScreen(rows = rows, actions = actions) } }
    }

    @Test
    fun showsNonCommercialBadge_forNcPack() {
        show(listOf(pack("nc", "en", nc = true) to PackState.NotInstalled, pack("free", "shared") to PackState.NotInstalled))
        rule.onNodeWithTag("nc:nc").assertIsDisplayed()
        rule.onNodeWithTag("nc:free").assertDoesNotExist()
    }

    @Test
    fun importOnlyPack_showsImportNotDownload() {
        val rec = Recorder()
        show(listOf(pack("gated", "hi", nc = true, importOnly = true) to PackState.NotInstalled), rec)
        rule.onNodeWithTag("download:gated").assertDoesNotExist()
        rule.onNodeWithTag("import:gated").assertIsDisplayed().performClick()
        assertEquals(listOf("import:gated"), rec.calls)
    }

    @Test
    fun downloadingState_showsProgressAndCancel() {
        val rec = Recorder()
        show(listOf(pack("p", "asr") to PackState.Downloading(done = 2_500_000, total = 10_000_000)), rec)
        rule.onNodeWithTag("progress:p").assertIsDisplayed()
        rule.onNodeWithTag("download:p").assertDoesNotExist()
        rule.onNodeWithTag("cancel:p").assertIsDisplayed().performClick()
        assertEquals(listOf("cancel:p"), rec.calls)
    }

    @Test
    fun delete_requiresConfirmation() {
        val rec = Recorder()
        show(listOf(pack("p", "safety") to PackState.Installed(10_000_000)), rec)
        rule.onNodeWithTag("delete:p").performClick()
        assertTrue("delete must wait for confirmation", rec.calls.isEmpty())
        rule.onNodeWithText("Delete Title p?").assertIsDisplayed()
        rule.onNodeWithTag("confirmDelete").performClick()
        assertEquals(listOf("delete:p"), rec.calls)
        rule.onNodeWithText("Delete Title p?").assertDoesNotExist()
    }
}
