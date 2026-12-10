package com.voicetwin.audio

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AudioDecoderTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val decoder = AudioDecoder(ctx)

    /** PCM16 interleaved WAV with [channels] channels. */
    private fun wav(name: String, frames: Int, rate: Int, channels: Int, sample: (frame: Int, ch: Int) -> Float): File {
        val data = ByteBuffer.allocate(frames * channels * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) for (c in 0 until channels) data.putShort((sample(i, c) * 32767).toInt().toShort())
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + data.capacity()); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(channels.toShort()); putInt(rate)
            putInt(rate * channels * 2); putShort((channels * 2).toShort()); putShort(16)
            put("data".toByteArray()); putInt(data.capacity())
        }
        return File(ctx.cacheDir, name).apply { writeBytes(h.array() + data.array()) }
    }

    @Test
    fun stereo48k_wav_isMonoAverage() = runBlocking<Unit> {
        val f = wav("st.wav", 48_000, 48_000, 2) { i, c -> if (c == 0) 0.5f else 0.1f * sin(2 * PI * 300 * i / 48_000).toFloat() }
        val pcm = decoder.decode(Uri.fromFile(f))
        assertEquals(48_000, pcm.sampleRate)
        assertEquals(48_000, pcm.samples.size)
        assertEquals(0.25f, pcm.samples[0], 2e-3f)
        val i = 1234
        assertEquals((0.5f + 0.1f * sin(2 * PI * 300 * i / 48_000).toFloat()) / 2, pcm.samples[i], 2e-3f)
        f.delete()
    }

    @Test
    fun mono24k_roundTrip() = runBlocking<Unit> {
        val x = FloatArray(24_000) { 0.3f * sin(2 * PI * 220 * it / 24_000).toFloat() }
        val f = File(ctx.cacheDir, "m.wav").also { Wav.write(it, x, 24_000, comment = "AI-generated voice (VoiceTwin)") }
        val pcm = decoder.decode(Uri.fromFile(f))
        assertEquals(24_000, pcm.sampleRate)
        assertEquals(x.size, pcm.samples.size)
        for (k in 0 until x.size step 501) assertEquals(x[k], pcm.samples[k], 2e-4f)
        f.delete()
    }

    @Test
    fun maxSeconds_truncates() = runBlocking<Unit> {
        val f = wav("long.wav", 16_000 * 5, 16_000, 1) { i, _ -> 0.1f * sin(i * 0.1).toFloat() }
        assertEquals(16_000 * 2, decoder.decode(Uri.fromFile(f), maxSeconds = 2).samples.size)
        f.delete()
    }

    @Test
    fun notAudio_throws() {
        val f = File(ctx.cacheDir, "x.wav").apply { writeText("not audio at all") }
        assertThrows(Exception::class.java) { runBlocking { decoder.decode(Uri.fromFile(f)) } }
        f.delete()
    }
}
