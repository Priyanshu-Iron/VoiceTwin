package com.voicetwin.detector

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voicetwin.audio.AudioDecoder
import com.voicetwin.audio.Pcm
import com.voicetwin.engine.api.MissingModelException
import com.voicetwin.engine.api.PackPaths
import com.voicetwin.safety.AudioSealPack
import com.voicetwin.safety.WatermarkDetector
import com.voicetwin.safety.WatermarkResult
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Verdict { VOICETWIN, OTHER, NONE }

sealed interface DetectPhase {
    data object Idle : DetectPhase
    data object Checking : DetectPhase
    /** [percent] is the mean watermark probability, 0–100. */
    data class Result(val verdict: Verdict, val percent: Int) : DetectPhase
    data class MissingModels(val packIds: List<String>) : DetectPhase
    data class Failed(val message: String) : DetectPhase
}

/** File decoding and AudioSeal detection, behind a seam for tests. */
interface DetectorBackend {
    fun missingPacks(): List<String>
    suspend fun decode(uri: String): Pcm
    suspend fun detect(pcm: Pcm): WatermarkResult
}

class RealDetectorBackend @Inject constructor(
    private val decoder: AudioDecoder,
    private val detector: WatermarkDetector,
    private val paths: PackPaths,
) : DetectorBackend {
    override fun missingPacks() = if (AudioSealPack.isInstalled(paths)) emptyList() else listOf(AudioSealPack.ID)
    override suspend fun decode(uri: String) = decoder.decode(Uri.parse(uri))
    override suspend fun detect(pcm: Pcm) = withContext(Dispatchers.Default) { detector.detect(pcm.samples, pcm.sampleRate) }
}

@HiltViewModel
class DetectorViewModel @Inject constructor(private val backend: DetectorBackend) : ViewModel() {
    private val _ui = MutableStateFlow<DetectPhase>(DetectPhase.Idle)
    val ui: StateFlow<DetectPhase> = _ui.asStateFlow()
    private var job: Job? = null

    /** Checks the audio file at content [uri] for the VoiceTwin watermark. */
    fun check(uri: String) {
        val missing = backend.missingPacks()
        if (missing.isNotEmpty()) {
            _ui.value = DetectPhase.MissingModels(missing)
            return
        }
        job?.cancel()
        _ui.value = DetectPhase.Checking
        job = viewModelScope.launch {
            val pcm = try {
                backend.decode(uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.value = DetectPhase.Failed("Could not read this audio file.")
                return@launch
            }
            if (pcm.samples.isEmpty()) {
                _ui.value = DetectPhase.Failed("This file has no audio.")
                return@launch
            }
            _ui.value = try {
                val r = backend.detect(pcm)
                val verdict = when {
                    r.isVoiceTwin -> Verdict.VOICETWIN
                    r.probability > 0.5f -> Verdict.OTHER
                    else -> Verdict.NONE
                }
                DetectPhase.Result(verdict, (r.probability * 100).roundToInt().coerceIn(0, 100))
            } catch (e: CancellationException) {
                throw e
            } catch (e: MissingModelException) {
                DetectPhase.MissingModels(e.packIds)
            } catch (e: Exception) {
                DetectPhase.Failed("Could not check this file. Please try again.")
            }
        }
    }
}
