package com.voicetwin.engine.indicf5

import com.voicetwin.audio.Resampler
import com.voicetwin.audio.Wav
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.MissingModelException
import com.voicetwin.engine.api.PackPaths
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.SynthParams
import com.voicetwin.engine.api.VoiceCloneEngine
import com.voicetwin.text.IndicF5Tokenizer
import com.voicetwin.text.Sentences
import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The exported IndicF5 graphs plus the Vocos vocoder. Arrays are row-major `frames × 100` mels. */
interface IndicF5Backend {
    /** Log-mel of 24 kHz audio: `(N/256 + 1) × 100`. */
    fun mel(audio24k: FloatArray): FloatArray

    /** One CFG-combined velocity evaluation at flow time [t]; [text] has [frames] entries (−1 padded). */
    fun velocity(x: FloatArray, cond: FloatArray, text: LongArray, frames: Int, t: Float): FloatArray

    /** Vocos + ISTFT: 24 kHz audio of `256·(frames − 1)` samples. */
    fun vocode(mel: FloatArray, frames: Int): FloatArray

    fun release()
}

data class IndicF5Files(val mel: File, val step: File, val vocab: File, val vocos: File)

fun interface IndicF5BackendFactory {
    fun create(files: IndicF5Files): IndicF5Backend
}

/**
 * IndicF5 (F5-TTS v0, 337M) "High quality" Hindi engine: the Euler loop over the exported velocity
 * graph runs here, so any step count 4–32 works. Algorithm and constants: `tools/indicf5_ref.py`,
 * plan P6 Global Constraints. One chunk per sentence; cancellation is checked between steps.
 */
class IndicF5Engine(
    private val paths: PackPaths,
    private val factory: IndicF5BackendFactory = IndicF5BackendFactory { OrtIndicF5Backend(it) },
    private val readRef: (String) -> Pair<FloatArray, Int> = { p -> Wav.read(File(p)).let { it.samples to it.sampleRate } },
    private val compute: CoroutineDispatcher = Dispatchers.Default,
    private val seed: Long? = null,
) : VoiceCloneEngine {
    override val id: String = ENGINE_ID
    override val languages: Set<Lang> = setOf(Lang.HI)
    override val sampleRate: Int = 24000

    private val mutex = Mutex()
    private val state = Any()
    private var backend: IndicF5Backend? = null
    private var tokenizer: IndicF5Tokenizer? = null
    private var busy = false
    private var releaseAfter = false

    /** Required packs that are not installed: `indicf5-hi` and the shared `vocos-24k`. */
    fun missing(): List<String> = buildList {
        if (FILES.any { paths.pathOf(PACK, it) == null }) add(PACK)
        if (paths.pathOf(VOCOS_PACK, VOCOS_FILE) == null) add(VOCOS_PACK)
    }

    override suspend fun load() = withContext(compute) { mutex.withLock { ensureLoaded() }; Unit }

    override fun unload() = synchronized(state) {
        if (busy) {
            releaseAfter = true
        } else {
            backend?.release()
            backend = null
        }
    }

    override fun synthesize(text: String, ref: ReferenceClip, params: SynthParams): Flow<FloatArray> = flow {
        val sentences = Sentences.split(text)
        if (sentences.isEmpty()) return@flow
        val prompt = prepareRef(ref)
        val rng = seed?.let { Random(it) } ?: Random()
        var refMel: FloatArray? = null
        for (sentence in sentences) {
            val chunk = mutex.withLock {
                val b = acquireBusy()
                try {
                    val tok = checkNotNull(tokenizer)
                    val mel = refMel ?: b.mel(prompt.audio).also { refMel = it }
                    generate(b, tok, prompt, mel, ref.text, sentence, params, rng)
                } finally {
                    synchronized(state) {
                        busy = false
                        if (releaseAfter) {
                            releaseAfter = false
                            backend?.release()
                            backend = null
                        }
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            if (chunk.isNotEmpty()) emit(chunk)
        }
    }.flowOn(compute)

    /** 24 kHz, at most 15 s, boosted to RMS 0.1 if quieter (output is scaled back by [Prompt.outScale]). */
    private class Prompt(val audio: FloatArray, val outScale: Float)

    private fun prepareRef(ref: ReferenceClip): Prompt {
        val (raw, sr) = readRef(ref.wavPath)
        var x = if (sr == sampleRate) raw else Resampler.resample(raw, sr, sampleRate)
        if (x.size > MAX_REF_SAMPLES) x = x.copyOf(MAX_REF_SAMPLES)
        val rms = sqrt(x.sumOf { it.toDouble() * it } / maxOf(1, x.size)).toFloat()
        if (rms <= 0f || rms >= TARGET_RMS) return Prompt(x, 1f)
        val g = TARGET_RMS / rms
        return Prompt(FloatArray(x.size) { x[it] * g }, rms / TARGET_RMS)
    }

    private suspend fun generate(
        b: IndicF5Backend, tok: IndicF5Tokenizer, prompt: Prompt, refMel: FloatArray,
        refText: String, sentence: String, params: SynthParams, rng: Random,
    ): FloatArray {
        val ids = tok.ids(refText, sentence)
        val f = IndicF5Tokenizer.duration(prompt.audio.size, tok.normalizeRef(refText), sentence, params.speed, ids.size)
        val total = f.total
        val cond = FloatArray(total * MEL)
        refMel.copyInto(cond, 0, 0, minOf(refMel.size, total * MEL))
        val text = LongArray(total) { if (it < ids.size) ids[it] else -1L }
        val x = FloatArray(total * MEL) { rng.nextGaussian().toFloat() }
        val ts = schedule(params.numSteps)
        for (k in 0 until params.numSteps) {
            currentCoroutineContext().ensureActive()
            val v = b.velocity(x, cond, text, total, ts[k])
            val dt = ts[k + 1] - ts[k]
            for (i in x.indices) x[i] += dt * v[i]
        }
        currentCoroutineContext().ensureActive()
        cond.copyInto(x, 0, 0, minOf(f.condLen, total) * MEL)
        val genFrames = total - f.refFrames
        if (genFrames < 2) return FloatArray(0)
        val wav = b.vocode(x.copyOfRange(f.refFrames * MEL, total * MEL), genFrames)
        if (prompt.outScale != 1f) for (i in wav.indices) wav[i] *= prompt.outScale
        return wav
    }

    /** The loaded backend, marked busy under the lock [unload] takes, so it cannot be freed mid-call. */
    private fun acquireBusy(): IndicF5Backend {
        while (true) {
            ensureLoaded()
            synchronized(state) { backend?.let { busy = true; return it } }
        }
    }

    private fun ensureLoaded(): IndicF5Backend {
        synchronized(state) { backend?.let { return it } }
        val missing = missing()
        if (missing.isNotEmpty()) throw MissingModelException(missing)
        val files = IndicF5Files(
            mel = checkNotNull(paths.pathOf(PACK, MEL_FILE)),
            step = checkNotNull(paths.pathOf(PACK, STEP_FILE)),
            vocab = checkNotNull(paths.pathOf(PACK, VOCAB_FILE)),
            vocos = checkNotNull(paths.pathOf(VOCOS_PACK, VOCOS_FILE)),
        )
        tokenizer = IndicF5Tokenizer.load(files.vocab)
        val b = factory.create(files)
        synchronized(state) { backend = b }
        return b
    }

    companion object {
        const val ENGINE_ID = "indicf5-hi"
        const val PACK = "indicf5-hi"
        const val MEL_FILE = "indicf5_mel.onnx"
        const val STEP_FILE = "indicf5_step_int8.onnx"
        const val VOCAB_FILE = "vocab.txt"
        const val VOCOS_PACK = "vocos-24k"
        const val VOCOS_FILE = "vocos_24khz.onnx"
        val FILES = listOf(MEL_FILE, STEP_FILE, VOCAB_FILE)
        const val MEL = 100
        const val TARGET_RMS = 0.1f
        const val SWAY = -1f
        const val MAX_REF_SAMPLES = 24000 * 15

        /** `t_k = k/steps`, then sway: `t + s·(cos(π/2·t) − 1 + t)` with s = −1. */
        fun schedule(steps: Int): FloatArray = FloatArray(steps + 1) { k ->
            val t = k.toDouble() / steps
            (t + SWAY * (cos(PI / 2 * t) - 1 + t)).toFloat()
        }
    }
}
