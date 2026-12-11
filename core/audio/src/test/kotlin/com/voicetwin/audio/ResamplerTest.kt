package com.voicetwin.audio

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ResamplerTest {
    private val vectors = Json.parseToJsonElement(
        checkNotNull(javaClass.getResourceAsStream("/resample_vectors.json")).bufferedReader().readText()
    ).jsonObject

    @Test
    fun matchesScipy_allCases() {
        val input = vectors["input"]!!.jsonArray.map { it.jsonPrimitive.float }.toFloatArray()
        for (c in vectors["cases"]!!.jsonArray) {
            val o = c.jsonObject
            val from = o["from"]!!.jsonPrimitive.int
            val to = o["to"]!!.jsonPrimitive.int
            val expected = o["output"]!!.jsonArray.map { it.jsonPrimitive.float }.toFloatArray()
            val got = Resampler.resample(input, from, to)
            assertEquals("length $from->$to", expected.size, got.size)
            var maxDiff = 0f
            for (i in got.indices) maxDiff = maxOf(maxDiff, kotlin.math.abs(got[i] - expected[i]))
            assertTrue("$from->$to max diff $maxDiff", maxDiff < 1e-5f)
        }
    }

    @Test
    fun sameRate_returnsCopy() {
        val x = floatArrayOf(0.1f, 0.2f, 0.3f)
        val y = Resampler.resample(x, 16000, 16000)
        assertArrayEquals(x, y, 0f)
        assertNotSame(x, y)
    }
}
