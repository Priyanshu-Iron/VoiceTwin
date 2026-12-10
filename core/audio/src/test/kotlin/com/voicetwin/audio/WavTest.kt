package com.voicetwin.audio

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WavTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun roundTrip_pcm16_within1lsb() {
        val x = FloatArray(1000) { kotlin.math.sin(it * 0.05).toFloat() * 0.8f }
        val f = File(tmp.root, "a.wav")
        Wav.write(f, x, 24000)
        val pcm = Wav.read(f)
        assertEquals(24000, pcm.sampleRate)
        assertEquals(x.size, pcm.samples.size)
        for (i in x.indices) assertEquals(x[i], pcm.samples[i], 1f / 32768f + 1e-7f)
    }

    @Test
    fun write_clampsOutOfRange() {
        val f = File(tmp.root, "c.wav")
        Wav.write(f, floatArrayOf(1.5f, -1.5f), 16000)
        val raw = f.readBytes()
        val bb = ByteBuffer.wrap(raw, 44, 4).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(32767, bb.short.toInt())
        assertEquals(-32768, bb.short.toInt())
    }

    @Test
    fun comment_writesListInfoIcmt_andReadSkipsIt() {
        val f = File(tmp.root, "m.wav")
        val x = floatArrayOf(0.5f, -0.5f, 0.25f)
        Wav.write(f, x, 24000, comment = "AI-generated voice (VoiceTwin)")
        val raw = f.readBytes()
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(raw.size - 8, bb.getInt(4))
        val text = String(raw, Charsets.US_ASCII)
        val list = text.indexOf("LIST")
        assertEquals("INFO", text.substring(list + 8, list + 12))
        assertEquals("ICMT", text.substring(list + 12, list + 16))
        val icmtSize = bb.getInt(list + 16)
        assertEquals("AI-generated voice (VoiceTwin)".length + 1, icmtSize)
        assertEquals("AI-generated voice (VoiceTwin)\u0000", text.substring(list + 20, list + 20 + icmtSize))
        val listSize = bb.getInt(list + 4)
        assertEquals(0, listSize % 2)
        assertEquals(4 + 8 + icmtSize + icmtSize % 2, listSize)
        val pcm = Wav.read(f)
        assertEquals(3, pcm.samples.size)
        assertEquals(0.25f, pcm.samples[2], 1e-4f)
        assertEquals(Wav.encode(x, 24000, "AI-generated voice (VoiceTwin)").toList(), raw.toList())
    }

    @Test
    fun noComment_isPlain44ByteHeader() {
        assertEquals(44 + 4, Wav.encode(floatArrayOf(0f, 0f), 16000).size)
    }

    @Test
    fun read_skipsUnknownChunks() {
        val f = File(tmp.root, "l.wav")
        f.writeBytes(riff(listOf(fmt(1, 1, 16000, 16), chunk("LIST", ByteArray(10) { 7 }), chunk("data", shorts(16384, -16384)))))
        val pcm = Wav.read(f)
        assertEquals(16000, pcm.sampleRate)
        assertEquals(0.5f, pcm.samples[0], 1e-6f)
        assertEquals(-0.5f, pcm.samples[1], 1e-6f)
    }

    @Test
    fun read_rejectsNonPcm16() {
        val float = File(tmp.root, "f.wav").apply { writeBytes(riff(listOf(fmt(3, 1, 16000, 32), chunk("data", ByteArray(8))))) }
        val stereo = File(tmp.root, "s.wav").apply { writeBytes(riff(listOf(fmt(1, 2, 16000, 16), chunk("data", ByteArray(8))))) }
        assertThrows(IllegalArgumentException::class.java) { Wav.read(float) }
        assertThrows(IllegalArgumentException::class.java) { Wav.read(stereo) }
    }

    private fun le(n: Int, bytes: Int) = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
        if (bytes == 2) putShort(n.toShort()) else putInt(n)
    }.array()

    private fun chunk(id: String, body: ByteArray): ByteArray =
        id.toByteArray(Charsets.US_ASCII) + le(body.size, 4) + body + (if (body.size % 2 == 1) byteArrayOf(0) else byteArrayOf())

    private fun fmt(format: Int, ch: Int, sr: Int, bits: Int) = chunk(
        "fmt ",
        le(format, 2) + le(ch, 2) + le(sr, 4) + le(sr * ch * bits / 8, 4) + le(ch * bits / 8, 2) + le(bits, 2),
    )

    private fun shorts(vararg v: Int) = ByteArrayOutputStream().apply { v.forEach { write(le(it, 2)) } }.toByteArray()

    private fun riff(chunks: List<ByteArray>): ByteArray {
        val body = "WAVE".toByteArray(Charsets.US_ASCII) + chunks.reduce { a, b -> a + b }
        return "RIFF".toByteArray(Charsets.US_ASCII) + le(body.size, 4) + body
    }
}
