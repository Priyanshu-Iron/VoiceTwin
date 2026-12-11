package com.voicetwin.audio

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class IstftTest {
    private val v = Json.parseToJsonElement(
        checkNotNull(javaClass.getResourceAsStream("/istft_vectors.json")).bufferedReader().readText(),
    ).jsonObject

    private fun arr(k: String) = v[k]!!.jsonArray.map { it.jsonPrimitive.float }.toFloatArray()

    @Test
    fun istft_matchesTorch() {
        val frames = v["frames"]!!.jsonPrimitive.int
        val y = Istft.vocos(arr("mag"), arr("cos"), arr("sin"), frames)
        val want = arr("out")
        assertEquals(want.size, y.size)
        var worst = 0f
        for (i in y.indices) worst = maxOf(worst, kotlin.math.abs(y[i] - want[i]))
        assert(worst < 1e-4f) { "max abs error $worst" }
    }

    @Test
    fun istft_length() {
        val frames = 5
        val z = FloatArray(513 * frames)
        assertEquals(256 * (frames - 1), Istft.vocos(z, z, z, frames).size)
    }

    @Test
    fun singleFrame_isEmpty() {
        val z = FloatArray(513)
        assertEquals(0, Istft.vocos(z, z, z, 1).size)
    }
}
