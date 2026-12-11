package com.voicetwin.engine.zipvoice

import com.voicetwin.audio.Wav
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.MissingModelException
import com.voicetwin.engine.api.PackPaths
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.SynthParams
import com.voicetwin.engine.api.VoiceCloneEngine
import com.voicetwin.text.DhVaaniTokenizer
import com.voicetwin.text.Sentences
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * ZipVoice-family voice cloning through sherpa-onnx: [ZipVoiceVariant.EN] (lexicon front-end) and
 * [ZipVoiceVariant.HI] (DhVaani, character tokens passed as `GenerationConfig.tokens`).
 * Generation runs one sentence at a time behind a [Mutex]; cancelling collection makes the native
 * callback return 0. [unload] during a generation defers the release until that sentence ends.
 */
class ZipVoiceEngine(
    private val variant: ZipVoiceVariant,
    private val paths: PackPaths,
    private val factory: TtsBackendFactory = TtsBackendFactory { v, f -> SherpaTtsBackend(v, f) },
    private val readRef: (String) -> Pair<FloatArray, Int> = { p -> Wav.read(File(p)).let { it.samples to it.sampleRate } },
    private val compute: CoroutineDispatcher = Dispatchers.Default,
    /** Where English writes its [UnknownWords] lexicon: the app's cache dir on Android. */
    private val scratch: File = File(System.getProperty("java.io.tmpdir") ?: "."),
) : VoiceCloneEngine {
    override val id: String = variant.engineId
    override val languages: Set<Lang> = setOf(variant.lang)
    override val sampleRate: Int = 24000

    private val mutex = Mutex()
    private val state = Any()
    private var backend: TtsBackend? = null
    private var tokenizer: DhVaaniTokenizer? = null
    @Volatile private var words: UnknownWords? = null
    private var busy = false
    private var releaseAfter = false

    /** Required packs that are not installed. */
    fun missing(): List<String> =
        variant.packs.filter { pack -> variant.files().any { it.startsWith("$pack/") && resolve(it) == null } }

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
        val (refAudio, refSr) = readRef(ref.wavPath)
        val job = currentCoroutineContext().job
        var promptTokens: Array<String>? = null
        for (sentence in sentences) {
            val chunk = mutex.withLock {
                val b = acquireBusy()
                try {
                    val tokens = tokenizer?.let { tok ->
                        val p = promptTokens ?: tok.tokens(ref.text).also { promptTokens = it }
                        arrayOf(p, tok.tokens(sentence))
                    }
                    // English: words the lexicon lacks (names, Hindi in Latin letters) would be skipped.
                    val spell = words
                    val say = spell?.rewrite(sentence) ?: sentence
                    val refText = spell?.rewrite(ref.text) ?: ref.text
                    b.generate(TtsRequest(say, refAudio, refSr, refText, params.numSteps, params.speed, tokens)) { job.isActive }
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

    /** The loaded backend, marked busy under the lock [unload] takes, so it cannot be freed mid-call. */
    private fun acquireBusy(): TtsBackend {
        while (true) {
            ensureLoaded()
            synchronized(state) { backend?.let { busy = true; return it } }
        }
    }

    private fun ensureLoaded(): TtsBackend {
        synchronized(state) { backend?.let { return it } }
        val missing = missing()
        if (missing.isNotEmpty()) throw MissingModelException(missing)
        val files = variant.files().associateWith { checkNotNull(resolve(it)) }.toMutableMap()
        if (variant == ZipVoiceVariant.EN) {
            if (words == null) words = UnknownWords.load(variant.lexicons.map { files.getValue(it) })
            files[UNKNOWN_SOUNDS] = File(scratch, "voicetwin-unknown-sounds.txt").apply {
                parentFile?.mkdirs()
                writeText(UnknownWords.lexicon(), Charsets.UTF_8)
            }
        }
        val b = factory.create(variant, files)
        if (variant == ZipVoiceVariant.HI) tokenizer = DhVaaniTokenizer.load(files.getValue(variant.tokens))
        synchronized(state) { backend = b }
        return b
    }

    private fun resolve(key: String): File? = paths.pathOf(key.substringBefore('/'), key.substringAfter('/'))
}
