package com.voicetwin.text

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IndicF5TokenizerTest {
    @get:Rule val tmp = TemporaryFolder()

    private val vectors = Json.parseToJsonElement(
        checkNotNull(javaClass.getResourceAsStream("/indicf5_vectors.json")).bufferedReader().readText(),
    ).jsonObject
    private val vocab = vectors["vocab"]!!.jsonObject.mapValues { it.value.jsonPrimitive.int }
    private val tok = IndicF5Tokenizer(vocab)
    private val cases = vectors["cases"]!!.jsonArray.map { it.jsonObject }

    private fun JsonObject.s(k: String) = this[k]!!.jsonPrimitive.content

    @Test
    fun matchesPythonVectors_idsAndNormalizedRef() {
        for (c in cases) {
            assertEquals(c.s("ref"), c.s("normRef"), tok.normalizeRef(c.s("ref")))
            val want = c["ids"]!!.jsonArray.map { it.jsonPrimitive.long }.toLongArray()
            assertArrayEquals(c.s("gen").take(40), want, tok.ids(c.s("ref"), c.s("gen")))
        }
    }

    @Test
    fun matchesPythonVectors_duration() {
        for (c in cases) {
            val f = IndicF5Tokenizer.duration(
                c["refSamples"]!!.jsonPrimitive.int, c.s("normRef"), c.s("gen"),
                c["speed"]!!.jsonPrimitive.float, c["ids"]!!.jsonArray.size,
            )
            assertEquals(c.s("gen").take(40), F5Frames(c["refFrames"]!!.jsonPrimitive.int, c["condLen"]!!.jsonPrimitive.int, c["total"]!!.jsonPrimitive.int), f)
        }
    }

    @Test
    fun duration_clampsTo4096() {
        val f = IndicF5Tokenizer.duration(24_000 * 15, "क. ", "भारत ".repeat(2000), 1f, 10)
        assertEquals(4096, f.total)
    }

    @Test
    fun normalizeRef_cases() {
        // F5: ". " is appended, then " " again because the last char is 1 byte (so ".  ").
        assertEquals("नमस्ते.  ", tok.normalizeRef("नमस्ते"))
        assertEquals("नमस्ते.  ", tok.normalizeRef("  नमस्ते.  "))
        assertEquals("नमस्ते।.  ", tok.normalizeRef("नमस्ते।"))
        assertEquals("Hi.  ", tok.normalizeRef("Hi."))
    }

    @Test
    fun latinRun_getsLeadingSpace_andUnknownIsZero() {
        val t = IndicF5Tokenizer(mapOf(" " to 0, "a" to 1, "b" to 2, "क" to 3, "." to 4))
        // "क" + "ab" -> क, " ", a, b ; "😀" unknown -> 0
        assertArrayEquals(longArrayOf(3, 0, 1, 2, 0), t.chars("कab😀").map { t.idOf(it) }.toLongArray())
        assertEquals(listOf("क", " ", "a", "b", "😀"), t.chars("कab😀"))
        assertEquals(listOf("a", "-", " ", "b", "b"), t.chars("a-bb"))
        assertEquals(listOf(":", "a", "b"), t.chars(":ab"))
    }

    @Test
    fun load_readsLineIndex() {
        val f = File(tmp.root, "vocab.txt").apply { writeText(" \n!\nक\n", Charsets.UTF_8) }
        val t = IndicF5Tokenizer.load(f)
        assertArrayEquals(longArrayOf(2, 1), t.ids("", "क!").takeLast(2).toLongArray())
    }
}
