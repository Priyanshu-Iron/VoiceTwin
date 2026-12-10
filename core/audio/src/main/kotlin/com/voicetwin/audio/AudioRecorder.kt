package com.voicetwin.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.math.log10
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

sealed interface RecorderEvent {
    data class Level(val dbfs: Float, val elapsedMs: Long) : RecorderEvent
    class Finished(val samples48k: FloatArray) : RecorderEvent
}

class RecorderException(val reason: Reason, msg: String) : Exception(msg) {
    enum class Reason { NO_PERMISSION, INIT_FAILED, READ_FAILED }
}

interface TakeRecorder {
    /**
     * Records 48 kHz mono until [stop] turns true or [maxMs] elapses, emitting a [RecorderEvent.Level]
     * per 50 ms and a final [RecorderEvent.Finished]. Cancelling collection releases the mic and
     * discards the audio.
     */
    fun record(maxMs: Long, stop: StateFlow<Boolean>): Flow<RecorderEvent>
}

class AudioRecorder @Inject constructor(@ApplicationContext private val ctx: Context) : TakeRecorder {

    @SuppressLint("MissingPermission") // checked explicitly below
    override fun record(maxMs: Long, stop: StateFlow<Boolean>): Flow<RecorderEvent> = flow {
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw RecorderException(RecorderException.Reason.NO_PERMISSION, "microphone permission not granted")
        }
        val minBuf = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) throw RecorderException(RecorderException.Reason.INIT_FAILED, "48 kHz mono capture unsupported")
        val rec = try {
            AudioRecord(source(), SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, SR / 10 * 2))
        } catch (e: SecurityException) {
            throw RecorderException(RecorderException.Reason.NO_PERMISSION, e.message ?: "permission denied")
        }
        try {
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                throw RecorderException(RecorderException.Reason.INIT_FAILED, "AudioRecord not initialised")
            }
            rec.startRecording()
            if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw RecorderException(RecorderException.Reason.INIT_FAILED, "microphone busy")
            }
            val maxSamples = (maxMs * SR / 1000).toInt()
            val out = FloatArray(maxSamples)
            val chunk = ShortArray(CHUNK)
            var total = 0
            while (total < maxSamples && !stop.value) {
                currentCoroutineContext().ensureActive()
                val n = rec.read(chunk, 0, minOf(CHUNK, maxSamples - total))
                if (n < 0) throw RecorderException(RecorderException.Reason.READ_FAILED, "read error $n")
                var sum = 0.0
                for (i in 0 until n) {
                    val v = chunk[i] / 32768f
                    out[total + i] = v
                    sum += v.toDouble() * v
                }
                total += n
                val dbfs = if (n == 0 || sum == 0.0) -90f else (10 * log10(sum / n)).toFloat().coerceAtLeast(-90f)
                emit(RecorderEvent.Level(dbfs, total * 1000L / SR))
            }
            emit(RecorderEvent.Finished(out.copyOf(total)))
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
    }.flowOn(Dispatchers.IO)

    /** UNPROCESSED where supported, else VOICE_RECOGNITION: both avoid AGC and noise suppression. */
    private fun source(): Int {
        val am = ctx.getSystemService(AudioManager::class.java)
        val unprocessed = am?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        return if (unprocessed) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION
    }

    private companion object {
        const val SR = 48000
        const val CHUNK = 2400 // 50 ms
    }
}
