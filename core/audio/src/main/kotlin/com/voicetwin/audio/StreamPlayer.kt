package com.voicetwin.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/**
 * Streams generated chunks (one per sentence) to an AudioTrack as they arrive and suspends until
 * the last one has been heard. Cancelling stops playback at once and drops buffered audio.
 */
class StreamPlayer @Inject constructor() {
    suspend fun play(chunks: Flow<FloatArray>, sampleRate: Int, onChunk: (index: Int) -> Unit = {}) {
        var track: AudioTrack? = null
        var frames = 0L
        try {
            var index = 0
            chunks.collect { chunk ->
                onChunk(index++)
                if (chunk.isEmpty()) return@collect
                val t = track ?: newTrack(sampleRate).also { track = it; it.play() }
                withContext(Dispatchers.IO) {
                    var off = 0
                    while (off < chunk.size) {
                        ensureActive()
                        val n = t.write(chunk, off, minOf(WRITE_FRAMES, chunk.size - off), AudioTrack.WRITE_BLOCKING)
                        check(n >= 0) { "AudioTrack write failed: $n" }
                        off += n
                    }
                }
                frames += chunk.size
            }
            val t = track ?: return
            // Pad with silence so the last real samples leave the buffer, then wait for them.
            withContext(Dispatchers.IO) { t.write(FloatArray(sampleRate / 10), 0, sampleRate / 10, AudioTrack.WRITE_BLOCKING) }
            val deadline = System.nanoTime() + (frames * 1000 / sampleRate + 2000) * 1_000_000
            while (t.playbackHeadPosition.toLong() and 0xffffffffL < frames && System.nanoTime() < deadline) delay(20)
        } finally {
            track?.let {
                runCatching { it.pause(); it.flush(); it.stop() }
                it.release()
            }
        }
    }

    private fun newTrack(sampleRate: Int): AudioTrack {
        val min = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(min, sampleRate / 5 * 4))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    private companion object {
        const val WRITE_FRAMES = 2400
    }
}
