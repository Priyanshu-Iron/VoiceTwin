package com.voicetwin.detector

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.voicetwin.audio.AudioDecoder
import com.voicetwin.audio.Resampler
import com.voicetwin.audio.Wav
import com.voicetwin.engine.api.PackPaths
import com.voicetwin.nativelib.OrtSessionFactory
import com.voicetwin.safety.AudioSealPack
import com.voicetwin.safety.WatermarkDetector
import com.voicetwin.safety.Watermarker
import com.voicetwin.speak.OutputNames
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** File → AudioDecoder → real AudioSeal detector, for files VoiceTwin wrote and an AAC re-encode of one. */
@RunWith(AndroidJUnit4::class)
class DetectorRealTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File("/data/local/tmp/voicetwin")
    private val paths = PackPaths { p, f -> File(root, "$p/$f").takeIf { it.canRead() } }
    private val backend = RealDetectorBackend(AudioDecoder(ctx), WatermarkDetector { AudioSealPack.model(paths, OrtSessionFactory()) }, paths)

    private fun clips(): Pair<FloatArray, FloatArray> {
        val x = Wav.read(File(root, "test/en.wav")).let { Resampler.resample(it.samples, it.sampleRate, 24_000) }
        return x to Watermarker { AudioSealPack.model(paths, OrtSessionFactory()) }.apply(x)
    }

    private suspend fun verdict(f: File): Verdict {
        val pcm = backend.decode(Uri.fromFile(f).toString())
        val r = backend.detect(pcm)
        Log.i("WatermarkRT", "${f.name} p=${r.probability} msg=0x${r.message.toString(16)} rate=${pcm.sampleRate}")
        return when {
            r.isVoiceTwin -> Verdict.VOICETWIN
            r.probability > 0.5f -> Verdict.OTHER
            else -> Verdict.NONE
        }
    }

    @Test
    fun savedWav_isVoiceTwin_cleanIsNot() = runBlocking<Unit> {
        assumeTrue(backend.missingPacks().isEmpty() && File(root, "test/en.wav").isFile)
        val (clean, marked) = clips()
        val a = File(ctx.cacheDir, "marked.wav").also { Wav.write(it, marked, 24_000, OutputNames.COMMENT) }
        val b = File(ctx.cacheDir, "clean.wav").also { Wav.write(it, clean, 24_000) }
        assertEquals(Verdict.VOICETWIN, verdict(a))
        assertEquals(Verdict.NONE, verdict(b))
        a.delete(); b.delete()
    }

    @Test
    fun aacReencode_isStillVoiceTwin() = runBlocking<Unit> {
        assumeTrue(backend.missingPacks().isEmpty() && File(root, "test/en.wav").isFile)
        val (_, marked) = clips()
        val m4a = File(ctx.cacheDir, "marked.m4a")
        encodeAac(marked, 24_000, m4a)
        assertEquals(Verdict.VOICETWIN, verdict(m4a))
        m4a.delete()
    }

    /** Mono AAC-LC 128 kb/s in an MP4 container via MediaCodec + MediaMuxer. */
    private fun encodeAac(x: FloatArray, rate: Int, out: File) {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val mux = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        val pcm = ByteBuffer.allocate(x.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in x) pcm.putShort((s * 32767).toInt().coerceIn(-32768, 32767).toShort())
        pcm.flip()
        val info = MediaCodec.BufferInfo()
        var inDone = false
        var framesIn = 0L
        while (true) {
            if (!inDone) {
                val i = codec.dequeueInputBuffer(10_000)
                if (i >= 0) {
                    val buf = codec.getInputBuffer(i)!!
                    val n = minOf(buf.remaining(), pcm.remaining(), 2048 * 2)
                    if (n <= 0) {
                        codec.queueInputBuffer(i, 0, 0, framesIn * 1_000_000 / rate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inDone = true
                    } else {
                        val slice = pcm.slice().apply { limit(n) }
                        buf.put(slice)
                        pcm.position(pcm.position() + n)
                        codec.queueInputBuffer(i, 0, n, framesIn * 1_000_000 / rate, 0)
                        framesIn += n / 2
                    }
                }
            }
            val o = codec.dequeueOutputBuffer(info, 10_000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = mux.addTrack(codec.outputFormat); mux.start()
            } else if (o >= 0) {
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                    mux.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
                }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        codec.stop(); codec.release()
        mux.stop(); mux.release()
    }
}
