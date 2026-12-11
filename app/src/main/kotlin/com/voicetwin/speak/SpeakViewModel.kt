package com.voicetwin.speak

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voicetwin.background.KeepAlive
import com.voicetwin.background.Work
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.MissingModelException
import com.voicetwin.engine.api.SynthParams
import com.voicetwin.engine.api.VoiceProfile
import com.voicetwin.text.Sentences
import com.voicetwin.text.TextPlanner
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class StepsPreset(val steps: Int, val label: String) { FAST(4, "Fast"), BALANCED(8, "Balanced"), QUALITY(16, "Quality") }

sealed interface SpeakPhase {
    data object Loading : SpeakPhase
    data object NoVoice : SpeakPhase
    data object Idle : SpeakPhase
    /** [sentence] sentences have started out of [count] (0 while the first is being generated). */
    data class Speaking(val sentence: Int, val count: Int) : SpeakPhase
    data class MissingModels(val packIds: List<String>) : SpeakPhase
    data class Failed(val message: String) : SpeakPhase
}

data class SpeakUi(
    val voice: VoiceProfile? = null,
    val text: String = "",
    /** null = the language default (English Fast 4, Hindi Balanced 8, IndicF5 Quality 16; design §8.4). */
    val preset: StepsPreset? = null,
    /** Hindi through IndicF5 ("High quality (slow)") instead of DhVaani. */
    val highQuality: Boolean = false,
    val speed: Float = 1f,
    val phase: SpeakPhase = SpeakPhase.Loading,
    val message: String? = null,
    /** True once the last Speak produced audio (complete or cancelled part-way): Save/Share act on it. */
    val canSave: Boolean = false,
    /** Neutral notices such as "Saved to Music/VoiceTwin". */
    val info: String? = null,
    /** Every sentence of the last Speak, in playback order (index = SpeakEvent.Sentence.index). */
    val lines: List<SpokenLine> = emptyList(),
    /** Loudness of the sentence now playing, for the live waveform. */
    val live: LiveLevels? = null,
    /** Time from tapping Speak to the first audio of the last Speak. */
    val firstAudioMs: Long? = null,
    /** Finished Speaks in this voice, newest first: they replay without generating again. */
    val clips: List<Clip> = emptyList(),
    /** The clip playing now, if any. */
    val playingClip: String? = null,
)

/** One sentence as spoken: its normalised [text], [lang], and the [engine] that speaks it. */
data class SpokenLine(val text: String, val lang: Lang, val engine: String)

/** The envelope ([Levels.envelope]) of sentence [sentence], which started playing at the time it was set. */
class LiveLevels(val sentence: Int, val perSecond: Int, val values: FloatArray)

/** Monotonic milliseconds, for the first-audio time. */
fun interface SpeakClock {
    fun nowMs(): Long
}

fun interface VoiceSource {
    fun voices(): Flow<List<VoiceProfile>>
}

@HiltViewModel
class SpeakViewModel @Inject constructor(
    savedState: SavedStateHandle,
    voices: VoiceSource,
    private val synth: Synthesizer,
    private val planner: TextPlanner,
    private val store: OutputStore,
    private val clock: SpeakClock,
    private val keepAlive: KeepAlive,
    private val clips: ClipLibrary,
    private val playback: ClipPlayback,
    private val match: VoiceMatch,
) : ViewModel() {
    private val voiceId: String = checkNotNull(savedState["voiceId"])
    private val _ui = MutableStateFlow(SpeakUi())
    val ui: StateFlow<SpeakUi> = _ui.asStateFlow()
    private var job: Job? = null
    private var clipJob: Job? = null
    private var prepareJob: Job? = null
    private var idleJob: Job? = null
    private val shareChannel = Channel<String>(Channel.BUFFERED)

    /** One-shot content:// URIs to hand to the share sheet. */
    val shares: Flow<String> = shareChannel.receiveAsFlow()

    init {
        // Stop on the speaking notification (the app may be in the background).
        viewModelScope.launch {
            keepAlive.stopRequests.collect {
                if (job != null) cancel()
                stopClip()
            }
        }
        viewModelScope.launch {
            clips.clips(voiceId).collect { list -> _ui.update { it.copy(clips = list) } }
        }
        viewModelScope.launch {
            voices.voices().collect { list ->
                val v = list.firstOrNull { it.id == voiceId }
                _ui.update { u ->
                    when {
                        v == null -> u.copy(voice = null, phase = SpeakPhase.NoVoice)
                        u.phase == SpeakPhase.Loading || u.phase == SpeakPhase.NoVoice -> u.copy(voice = v, phase = SpeakPhase.Idle)
                        else -> u.copy(voice = v)
                    }
                }
            }
        }
    }

    fun setText(t: String) {
        _ui.update { it.copy(text = t, message = null, info = null) }
        prepareSoon()
    }

    /**
     * Loads the engine for what is being typed (after a short pause in typing), so the first audio
     * does not wait for the model to load. Only while idle; the idle timer is reset.
     */
    private fun prepareSoon() {
        prepareJob?.cancel()
        prepareJob = viewModelScope.launch {
            delay(PREPARE_AFTER_MS)
            val u = _ui.value
            if (u.phase !is SpeakPhase.Idle) return@launch
            val lang = planner.plan(u.text).firstOrNull()?.lang ?: return@launch
            if (u.voice?.promptFor(lang) == null) return@launch
            idleJob?.cancel()
            try {
                synth.prepare(lang, u.highQuality)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Speak reports a load failure properly; warming up is best effort.
            }
            releaseWhenIdle()
        }
    }

    /** Frees the loaded engine (1-2 GB) after [IDLE_RELEASE_MS] without speaking, so the phone stays smooth and cool. */
    private fun releaseWhenIdle() {
        idleJob?.cancel()
        idleJob = viewModelScope.launch {
            delay(IDLE_RELEASE_MS)
            if (_ui.value.phase !is SpeakPhase.Speaking) synth.release()
        }
    }
    fun setPreset(p: StepsPreset) = _ui.update { it.copy(preset = p) }
    fun setSpeed(s: Float) = _ui.update { it.copy(speed = s.coerceIn(MIN_SPEED, MAX_SPEED)) }
    fun setHighQuality(on: Boolean) {
        _ui.update { it.copy(highQuality = on) }
        prepareSoon()
    }
    fun dismiss() = _ui.update { if (it.phase is SpeakPhase.Failed || it.phase is SpeakPhase.MissingModels) it.copy(phase = SpeakPhase.Idle) else it }

    fun speak() {
        val u = _ui.value
        val voice = u.voice ?: return
        if (u.phase is SpeakPhase.Speaking) return
        val plan = planner.plan(u.text)
        if (plan.isEmpty()) {
            _ui.update { it.copy(message = "Nothing to speak") }
            return
        }
        val langs = plan.map { it.lang }.distinct()
        langs.firstOrNull { voice.promptFor(it) == null }?.let { lang ->
            _ui.update { it.copy(phase = SpeakPhase.Failed("This voice has no ${if (lang == Lang.HI) "Hindi" else "English"} recording.")) }
            return
        }
        val hq = u.highQuality
        stopClip()
        prepareJob?.cancel()
        idleJob?.cancel()
        val missing = langs.flatMap { synth.missingPacks(it, hq) }.distinct()
        if (missing.isNotEmpty()) {
            _ui.update { it.copy(phase = SpeakPhase.MissingModels(missing)) }
            return
        }
        val paramsFor = { lang: Lang ->
            val preset = u.preset ?: when {
                lang == Lang.EN -> StepsPreset.FAST
                hq -> StepsPreset.QUALITY
                else -> StepsPreset.BALANCED
            }
            SynthParams(preset.steps, u.speed)
        }
        val lines = plan.flatMap { p -> Sentences.split(p.text).map { SpokenLine(it, p.lang, engineName(p.lang, hq)) } }
        val started = clock.nowMs()
        var heard = 0
        _ui.update {
            it.copy(
                phase = SpeakPhase.Speaking(0, plan.sumOf { p -> p.sentences }), message = null, info = null, canSave = false,
                lines = lines, live = null, firstAudioMs = null,
            )
        }
        val title = "Speaking with ${voice.name}"
        // Speaking keeps going when the user switches apps; the notification has Stop.
        keepAlive.hold(Work.SPEAKING, title, "Preparing the first sentence")
        job = viewModelScope.launch {
            try {
                synth.speak(voice, plan, paramsFor, hq).collect { e ->
                    when (e) {
                        is SpeakEvent.Sentence -> {
                            val first = if (_ui.value.firstAudioMs == null) clock.nowMs() - started else _ui.value.firstAudioMs
                            // The sentence now starting is the tail of the output so far (the synthesizer records it before playing).
                            val live = synth.lastOutput()?.let { out ->
                                val from = heard.coerceAtMost(out.samples.size)
                                heard = out.samples.size
                                LiveLevels(e.index, Levels.PER_SECOND, Levels.envelope(out.samples.copyOfRange(from, out.samples.size), out.sampleRate))
                            }
                            _ui.update { it.copy(phase = SpeakPhase.Speaking(e.index + 1, e.count), live = live, firstAudioMs = first) }
                            keepAlive.hold(Work.SPEAKING, title, "Sentence ${e.index + 1} of ${e.count}")
                        }
                        SpeakEvent.Done -> {
                            _ui.update { it.copy(phase = SpeakPhase.Idle) }
                            // Only a Speak that ran to the end is kept (a stopped one can still be saved or shared).
                            keep(voice, u.text.trim(), lines)
                        }
                    }
                }
                _ui.update { if (it.phase is SpeakPhase.Speaking) it.copy(phase = SpeakPhase.Idle) else it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: MissingModelException) {
                _ui.update { it.copy(phase = SpeakPhase.MissingModels(e.packIds)) }
            } catch (e: TooHotException) {
                _ui.update { it.copy(phase = SpeakPhase.Failed(TOO_HOT)) }
            } catch (e: Exception) {
                _ui.update { it.copy(phase = SpeakPhase.Failed("Could not speak this text. Please try again.")) }
            } finally {
                // A Speak tapped right after Stop owns the notice now: only the current job ends it.
                if (job == null || job === coroutineContext[Job]) {
                    keepAlive.release(Work.SPEAKING)
                    releaseWhenIdle()
                }
                _ui.update { it.copy(canSave = synth.lastOutput() != null) }
            }
        }
    }

    fun save() {
        if (!_ui.value.canSave) return
        val pcm = synth.lastOutput() ?: return
        viewModelScope.launch {
            try {
                val clip = store.save(pcm.samples, pcm.sampleRate)
                _ui.update { it.copy(info = "Saved to ${clip.location}", message = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(message = "Could not save the clip.") }
            }
        }
    }

    fun share() {
        if (!_ui.value.canSave) return
        val pcm = synth.lastOutput() ?: return
        viewModelScope.launch {
            try {
                shareChannel.send(store.shareCopy(pcm.samples, pcm.sampleRate).uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(message = "Could not prepare the clip for sharing.") }
            }
        }
    }

    /**
     * Keeps the finished Speak as a clip, then scores how close it is to the voice's recording in
     * the clip's main language. Failing either does not fail the Speak.
     */
    private suspend fun keep(voice: VoiceProfile, text: String, lines: List<SpokenLine>) {
        val pcm = synth.lastOutput() ?: return
        try {
            val clip = clips.add(voiceId, text, lines.map { it.engine }.distinct().joinToString(" + "), pcm)
            if (clip.durationMs < VOICE_MATCH_MIN_MS) return
            val lang = lines.groupingBy { it.lang }.eachCount().maxByOrNull { it.value }?.key ?: return
            match.score(voice, lang, pcm)?.let { clips.setMatch(voiceId, clip.id, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _ui.update { it.copy(message = "Could not keep this clip to play again.") }
        }
    }

    /** Plays clip [id] again (no generation); tapping the playing clip stops it. */
    fun playClip(id: String) {
        if (_ui.value.playingClip == id) {
            stopClip()
            return
        }
        if (_ui.value.phase is SpeakPhase.Speaking) return
        stopClip()
        _ui.update { it.copy(playingClip = id) }
        clipJob = viewModelScope.launch {
            try {
                val pcm = clips.load(voiceId, id)
                keepAlive.hold(Work.PLAYING, "Playing a clip", _ui.value.voice?.name)
                playback.play(pcm.samples, pcm.sampleRate)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(message = "Could not play this clip.") }
            } finally {
                // Another clip tapped right after owns the notice and the highlight now.
                if (clipJob == null || clipJob === coroutineContext[Job]) {
                    keepAlive.release(Work.PLAYING)
                    _ui.update { if (it.playingClip == id) it.copy(playingClip = null) else it }
                    clipJob = null
                }
            }
        }
    }

    fun stopClip() {
        clipJob?.cancel()
        clipJob = null
        keepAlive.release(Work.PLAYING)
        _ui.update { it.copy(playingClip = null) }
    }

    fun saveClip(id: String) = viewModelScope.launch {
        try {
            val pcm = clips.load(voiceId, id)
            val saved = store.save(pcm.samples, pcm.sampleRate)
            _ui.update { it.copy(info = "Saved to ${saved.location}", message = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _ui.update { it.copy(message = "Could not save the clip.") }
        }
    }

    fun shareClip(id: String) = viewModelScope.launch {
        try {
            val pcm = clips.load(voiceId, id)
            shareChannel.send(store.shareCopy(pcm.samples, pcm.sampleRate).uri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _ui.update { it.copy(message = "Could not prepare the clip for sharing.") }
        }
    }

    fun deleteClip(id: String) {
        if (_ui.value.playingClip == id) stopClip()
        viewModelScope.launch {
            try {
                clips.delete(voiceId, id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(message = "Could not delete the clip.") }
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _ui.update { (if (it.phase is SpeakPhase.Speaking) it.copy(phase = SpeakPhase.Idle) else it).copy(canSave = synth.lastOutput() != null) }
    }

    override fun onCleared() {
        job?.cancel()
        // Leaving Speak: nothing here will use the engine soon (system TTS loads its own when asked).
        synth.release()
    }

    companion object {
        fun engineName(lang: Lang, highQuality: Boolean): String = when {
            lang == Lang.EN -> "ZipVoice"
            highQuality -> "IndicF5"
            else -> "DhVaani"
        }

        const val PREPARE_AFTER_MS = 700L
        const val IDLE_RELEASE_MS = 120_000L
        const val TOO_HOT = "The phone is too hot, so VoiceTwin stopped speaking. Let it cool for a few minutes, then try again."
        const val MIN_SPEED = 0.7f
        const val MAX_SPEED = 1.3f
    }
}
