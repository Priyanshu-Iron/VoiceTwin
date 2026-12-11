package com.voicetwin.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupTest {
    private val titles = mapOf("dhvaani-hi" to "Hindi voice cloning (DhVaani)", "indicf5-hi" to "High quality Hindi (IndicF5)")

    @Test
    fun missingDhVaani_flagsSpeakHindi_byItsModelsName() {
        val items = Setup.items(emptyList(), emptyList(), listOf("dhvaani-hi"), emptyList()) { titles.getValue(it) }
        val hindi = items.first { it.title == "Speak Hindi" }
        assertEquals(listOf("Hindi voice cloning (DhVaani)"), hindi.missing)
        assertTrue(Setup.needsAttention(items))
    }

    @Test
    fun onlyTheOptionalPackMissing_needsNoAttention() {
        val items = Setup.items(emptyList(), emptyList(), emptyList(), listOf("indicf5-hi"))
        assertTrue(items.last().optional)
        assertFalse(items.last().ready)
        assertFalse(Setup.needsAttention(items))
    }
}
