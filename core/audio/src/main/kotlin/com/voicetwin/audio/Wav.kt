package com.voicetwin.audio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** Mono float PCM in [-1, 1] at [sampleRate]. */
class Pcm(val samples: FloatArray, val sampleRate: Int)

/** Minimal RIFF/WAVE reader and writer: PCM16, mono only. */
object Wav {
    /** Writes PCM16 mono atomically; [comment] adds a `LIST/INFO/ICMT` chunk (ASCII). */
    fun write(file: File, samples: FloatArray, sampleRate: Int, comment: String? = null) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(encode(samples, sampleRate, comment))
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { "cannot rename $tmp to $file" }
        }
    }

    /** The complete WAV file: RIFF header, `fmt `, optional `LIST/INFO/ICMT`, then `data`. */
    fun encode(samples: FloatArray, sampleRate: Int, comment: String? = null): ByteArray {
        val list = comment?.let { listInfo(it) } ?: ByteArray(0)
        val dataBytes = samples.size * 2
        val bb = ByteBuffer.allocate(44 + list.size + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII)); bb.putInt(36 + list.size + dataBytes)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII)); bb.putInt(16)
        bb.putShort(1); bb.putShort(1); bb.putInt(sampleRate); bb.putInt(sampleRate * 2); bb.putShort(2); bb.putShort(16)
        bb.put(list)
        bb.put("data".toByteArray(Charsets.US_ASCII)); bb.putInt(dataBytes)
        for (s in samples) bb.putShort((s * 32768f).roundToInt().coerceIn(-32768, 32767).toShort())
        return bb.array()
    }

    private fun listInfo(comment: String): ByteArray {
        val text = comment.toByteArray(Charsets.US_ASCII) + 0
        val pad = text.size % 2
        val listSize = 4 + 8 + text.size + pad
        return ByteBuffer.allocate(8 + listSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("LIST".toByteArray(Charsets.US_ASCII)); putInt(listSize)
            put("INFO".toByteArray(Charsets.US_ASCII))
            put("ICMT".toByteArray(Charsets.US_ASCII)); putInt(text.size); put(text)
        }.array()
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
