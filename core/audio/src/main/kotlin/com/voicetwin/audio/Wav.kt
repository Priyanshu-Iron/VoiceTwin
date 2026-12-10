package com.voicetwin.audio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** Mono float PCM in [-1, 1] at [sampleRate]. */
class Pcm(val samples: FloatArray, val sampleRate: Int)

/** Minimal RIFF/WAVE reader and writer: PCM16, mono only. */
object Wav {
    fun write(file: File, samples: FloatArray, sampleRate: Int) {
        val data = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) data.putShort((s * 32768f).roundToInt().coerceIn(-32768, 32767).toShort())
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII)); putInt(36 + samples.size * 2)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII)); putInt(16)
            putShort(1); putShort(1); putInt(sampleRate); putInt(sampleRate * 2); putShort(2); putShort(16)
            put("data".toByteArray(Charsets.US_ASCII)); putInt(samples.size * 2)
        }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.outputStream().use { it.write(header.array()); it.write(data.array()) }
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { "cannot rename $tmp to $file" }
        }
    }

    fun read(file: File): Pcm {
        val bb = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        require(bb.remaining() >= 12 && tag(bb) == "RIFF") { "not a RIFF file" }
        bb.int
        require(tag(bb) == "WAVE") { "not a WAVE file" }
        var sampleRate = -1
        while (bb.remaining() >= 8) {
            val id = tag(bb)
            val size = bb.int
            require(size >= 0 && size <= bb.remaining()) { "truncated chunk $id" }
            when (id) {
                "fmt " -> {
                    val start = bb.position()
                    val format = bb.short.toInt()
                    val channels = bb.short.toInt()
                    sampleRate = bb.int
                    bb.int; bb.short
                    val bits = bb.short.toInt()
                    require(format == 1 && bits == 16) { "only PCM16 supported (format=$format bits=$bits)" }
                    require(channels == 1) { "only mono supported (channels=$channels)" }
                    bb.position(start + size)
                }
                "data" -> {
                    require(sampleRate > 0) { "data before fmt" }
                    val n = size / 2
                    return Pcm(FloatArray(n) { bb.short / 32768f }, sampleRate)
                }
                else -> bb.position(bb.position() + size)
            }
            if (size % 2 == 1 && bb.hasRemaining()) bb.get()
        }
        throw IllegalArgumentException("no data chunk")
    }

    private fun tag(bb: ByteBuffer): String = String(ByteArray(4).also { bb.get(it) }, Charsets.US_ASCII)
}
