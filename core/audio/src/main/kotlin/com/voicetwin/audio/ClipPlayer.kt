package com.voicetwin.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Plays one short clip (e.g. a recorded take) and suspends until it ends; cancel stops it. */
class ClipPlayer @Inject constructor() {
    suspend fun play(samples: FloatArray, sampleRate: Int) {
        if (samples.isEmpty()) return
        withContext(Dispatchers.IO) {
            val track = AudioTrack.Builder()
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
                .setBufferSizeInBytes(samples.size * 4)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            try {
                track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
                track.play()
                val deadline = System.nanoTime() + (samples.size * 1000L / sampleRate + 2000) * 1_000_000
                while (track.playbackHeadPosition < samples.size && System.nanoTime() < deadline) delay(20)
            } finally {
                runCatching { track.stop() }
                track.release()
            }
        }
    }
}
