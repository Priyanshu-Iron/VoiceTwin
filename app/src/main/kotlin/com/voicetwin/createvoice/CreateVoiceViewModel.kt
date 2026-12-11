package com.voicetwin.createvoice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voicetwin.engine.api.MissingModelException
import com.voicetwin.audio.RecorderEvent
import com.voicetwin.audio.RecorderException
import com.voicetwin.audio.TakeRecorder
import com.voicetwin.background.KeepAlive
import com.voicetwin.background.Work
import com.voicetwin.engine.api.Lang
import com.voicetwin.safety.ConsentPool
import com.voicetwin.voices.NewTake
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface CreateVoiceState {
    data object Checking : CreateVoiceState
    data class MissingModels(val packIds: List<String>) : CreateVoiceState
    /** [prompts]: everyday sentences to read after the consent [sentence]. */
    data class Ready(val lang: Lang, val sentence: String, val prompts: List<String> = emptyList()) : CreateVoiceState
    data class Recording(val lang: Lang, val sentence: String, val dbfs: Float, val elapsedMs: Long, val prompts: List<String> = emptyList()) : CreateVoiceState
    data class Processing(val lang: Lang) : CreateVoiceState
    data class Rejected(val lang: Lang, val sentence: String, val reasons: List<RejectReason>, val transcript: String?) : CreateVoiceState
    data class Review(val lang: Lang, val refText: String, val transcript: String, val consentCer: Float, val speakerSim: Float?) : CreateVoiceState
    data class Naming(val name: String) : CreateVoiceState
    data object Saving : CreateVoiceState
    data class Saved(val profileId: String) : CreateVoiceState
    data class Failed(val message: String) : CreateVoiceState
}

/** Create Voice: Hindi take then English take, each consent-checked; the second must match the first speaker. */
@HiltViewModel
class CreateVoiceViewModel @Inject constructor(
    private val recorder: TakeRecorder,
    private val processor: TakeProcessing,
    private val pool: ConsentPool,
    private val env: CreateVoiceEnv,
    private val keepAlive: KeepAlive,
) : ViewModel() {
    private val _state = MutableStateFlow<CreateVoiceState>(CreateVoiceState.Checking)
    val state: StateFlow<CreateVoiceState> = _state.asStateFlow()
    private val _playing = MutableStateFlow(false)

    /** True while the take under review is playing (the Play button reads Stop). */
    val playing: StateFlow<Boolean> = _playing.asStateFlow()
    private var playJob: Job? = null

    private val used = mutableSetOf<String>()
    private val accepted = mutableMapOf<Lang, NewTake>()
    private var firstEmbedding: FloatArray? = null
    private var pending: Pair<NewTake, FloatArray>? = null
    private var stopFlag = MutableStateFlow(false)
    private var recordJob: Job? = null
    private var lastName = ""

    init { recheckModels() }

    fun recheckModels() {
        viewModelScope.launch {
            val missing = env.missingPacks()
            _state.value = if (missing.isNotEmpty()) CreateVoiceState.MissingModels(missing) else ready(nextLang())
        }
    }

    fun start() {
        val s = _state.value as? CreateVoiceState.Ready ?: return
        stopPlayback()
        stopFlag = MutableStateFlow(false)
        _state.value = CreateVoiceState.Recording(s.lang, s.sentence, -90f, 0, s.prompts)
        recordJob = viewModelScope.launch {
            try {
                recorder.record(MAX_MS, stopFlag).collect { ev ->
                    when (ev) {
                        is RecorderEvent.Level -> _state.value = CreateVoiceState.Recording(s.lang, s.sentence, ev.dbfs, ev.elapsedMs, s.prompts)
                        is RecorderEvent.Finished -> process(s.lang, s.sentence, ev.samples48k, s.prompts)
                    }
                }
            } catch (e: RecorderException) {
                _state.value = CreateVoiceState.Failed(e.message ?: "Recording failed")
            }
        }
    }

    fun stop() { stopFlag.value = true }

    /** The screen went to the background: a take being recorded is discarded and playback stops. */
    fun onBackground() {
        cancelRecording()
        stopPlayback()
    }

    /** A take being recorded is discarded (the consent take is read on screen, never in the background). */
    fun cancelRecording() {
        val s = _state.value as? CreateVoiceState.Recording ?: return
        recordJob?.cancel()
        recordJob = null
        _state.value = CreateVoiceState.Ready(s.lang, s.sentence, s.prompts)
    }

    fun retry() {
        stopPlayback()
        when (val s = _state.value) {
            is CreateVoiceState.Rejected -> _state.value = ready(s.lang)
            is CreateVoiceState.Review -> { pending = null; _state.value = ready(s.lang) }
            is CreateVoiceState.Failed ->
                _state.value = if (accepted.size == 2) CreateVoiceState.Naming(lastName) else ready(nextLang())
            else -> Unit
        }
    }

    fun editRefText(text: String) {
        val s = _state.value as? CreateVoiceState.Review ?: return
        _state.value = s.copy(refText = text)
    }

    /** Plays the take under review; tapping again while it plays stops it. */
    fun playTake() {
        if (playJob?.isActive == true) {
            stopPlayback()
            return
        }
        val take = pending?.first ?: return
        _playing.value = true
        playJob = viewModelScope.launch {
            try {
                env.play(take.ref24k, 24000)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A playback error only ends the playback; the take itself is fine.
            } finally {
                _playing.value = false
            }
        }
    }

    fun stopPlayback() {
        playJob?.cancel()
        playJob = null
        _playing.value = false
    }

    fun accept() {
        val s = _state.value as? CreateVoiceState.Review ?: return
        val (take, emb) = pending ?: return
        if (s.refText.isBlank()) return
        stopPlayback()
        accepted[s.lang] = take.withRefText(s.refText.trim())
        if (s.lang == Lang.HI) firstEmbedding = emb
        pending = null
        _state.value = if (accepted.size == 2) CreateVoiceState.Naming(lastName) else ready(nextLang())
    }

    fun setName(name: String) {
        if (_state.value is CreateVoiceState.Naming) {
            lastName = name.take(MAX_NAME)
            _state.value = CreateVoiceState.Naming(lastName)
        }
    }

    fun save() {
        val s = _state.value as? CreateVoiceState.Naming ?: return
        if (s.name.isBlank()) return
        _state.value = CreateVoiceState.Saving
        viewModelScope.launch {
            _state.value = try {
                CreateVoiceState.Saved(env.save(s.name, listOf(accepted.getValue(Lang.HI), accepted.getValue(Lang.EN))).id)
            } catch (e: Exception) {
                CreateVoiceState.Failed("Could not save the voice: ${e.message}")
            }
        }
    }

    override fun onCleared() {
        env.release()
    }

    private suspend fun process(lang: Lang, sentence: String, raw: FloatArray, prompts: List<String>) {
        _state.value = CreateVoiceState.Processing(lang)
        // Checking a take keeps going if the user switches apps meanwhile.
        keepAlive.hold(Work.CHECKING_TAKE, "Checking your ${if (lang == Lang.HI) "Hindi" else "English"} take")
        val outcome = try {
            processor.process(raw, lang, sentence, if (lang == Lang.HI) null else firstEmbedding, prompts)
        } catch (e: CancellationException) {
            throw e
        } catch (e: MissingModelException) {
            _state.value = CreateVoiceState.MissingModels(e.packIds)
            return
        } catch (e: Exception) {
            _state.value = CreateVoiceState.Failed("Processing failed: ${e.message}")
            return
        } finally {
            keepAlive.release(Work.CHECKING_TAKE)
        }
        _state.value = when (outcome) {
            is TakeOutcome.Rejected -> CreateVoiceState.Rejected(lang, sentence, outcome.reasons, outcome.transcript)
            is TakeOutcome.Accepted -> {
                pending = outcome.take to outcome.embedding
                CreateVoiceState.Review(lang, outcome.take.refText, outcome.take.asrText, outcome.take.consentCer, outcome.take.speakerSim)
            }
        }
    }

    private fun nextLang() = if (Lang.HI !in accepted) Lang.HI else Lang.EN

    private fun ready(lang: Lang): CreateVoiceState.Ready {
        val sentence = pool.pick(lang, Random.Default, exclude = used)
        used += sentence
        val prompts = ReadingPrompts.pick(lang, Random.Default, exclude = used)
        used += prompts
        return CreateVoiceState.Ready(lang, sentence, prompts)
    }

    /** Same take with the user-confirmed text; the engine prompt cut stays (its text is re-aligned on save). */
    private fun NewTake.withRefText(text: String) = NewTake(
        lang, ref24k, raw48k, text, asrText, consentSentence, consentCer, speakerSim, snrDb, speechSec,
        promptRange24k = promptRange24k, promptAsr = promptAsr,
    )

    companion object {
        const val MAX_MS = 15_000L
        const val MIN_MS = 6_000L
        const val MAX_NAME = 40
    }
}
