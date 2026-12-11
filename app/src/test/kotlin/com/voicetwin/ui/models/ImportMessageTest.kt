package com.voicetwin.ui.models

import com.voicetwin.models.FailReason
import com.voicetwin.models.InstallResult
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class ImportMessageTest {
    private val titles = mapOf("dhvaani-hi" to "Hindi voice cloning (DhVaani)", "indicf5-hi" to "High quality Hindi (IndicF5)")
    private fun title(id: String) = titles.getValue(id)

    @Test
    fun rightZip_saysImported() {
        val m = ModelsViewModel.importMessage("indicf5-hi", InstallResult.Ok(File("/m/indicf5-hi"), 1), ::title)
        assertEquals("Imported High quality Hindi (IndicF5)", m)
    }

    @Test
    fun otherPacksZip_saysWhatGotInstalled_andWhichFileThisRowNeeds() {
        val m = ModelsViewModel.importMessage("dhvaani-hi", InstallResult.Ok(File("/m/indicf5-hi"), 1), ::title)
        assertEquals(
            "That file was the High quality Hindi (IndicF5) pack, so that is what got installed. " +
                "For Hindi voice cloning (DhVaani), import dhvaani-hi.zip.",
            m,
        )
    }

    @Test
    fun failure_saysWhy() {
        val m = ModelsViewModel.importMessage("dhvaani-hi", InstallResult.Failed(FailReason.CHECKSUM, "fm_decoder_int8.onnx"), ::title)
        assertEquals("Import failed (CHECKSUM): fm_decoder_int8.onnx", m)
    }
}
