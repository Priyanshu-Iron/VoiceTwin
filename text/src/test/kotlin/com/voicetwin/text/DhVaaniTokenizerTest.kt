package com.voicetwin.text

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.io.File

class DhVaaniTokenizerTest {
    private val vectors = Json.parseToJsonElement(
        checkNotNull(javaClass.getResourceAsStream("/dhvaani_vectors.json")).bufferedReader(Charsets.UTF_8).readText()
    ).jsonObject
    private val vocab = vectors["vocab"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet()
    private val tok = DhVaaniTokenizer(vocab)

    @Test
    fun matchesPython_allCases() {
        for (c in vectors["cases"]!!.jsonArray) {
            val o = c.jsonObject
            val text = o["text"]!!.jsonPrimitive.content
            val expected = o["tokens"]!!.jsonArray.map { it.jsonPrimitive.content }.toTypedArray()
            assertArrayEquals("text=$text", expected, tok.tokens(text))
        }
    }

    @Test
    fun empty_isFullStop() {
        assertArrayEquals(arrayOf("."), tok.tokens(""))
        assertArrayEquals(arrayOf("."), tok.tokens("   "))
    }

    @Test
    fun unknown_isDropped() {
        assertArrayEquals(arrayOf("र", "ा", "म", "."), tok.tokens("राम🙂"))
    }

    @Test
    fun endPunctuation_notDoubled() {
        assertArrayEquals(arrayOf("र", "ा", "म", "?"), tok.tokens("राम?"))
    }

    @Test
    fun load_readsTabSeparatedTokensFile() {
        val f = File.createTempFile("tokens", ".txt").apply { deleteOnExit() }
        f.writeText("_\t0\n \t1\nर\t2\nा\t3\nम\t4\n.\t5\n", Charsets.UTF_8)
        assertArrayEquals(arrayOf("र", "ा", "म", " ", "र", "ा", "म", "."), DhVaaniTokenizer.load(f).tokens("राम राम"))
    }
}
