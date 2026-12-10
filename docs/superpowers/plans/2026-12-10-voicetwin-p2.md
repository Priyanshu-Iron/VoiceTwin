# VoiceTwin P2 Implementation Plan — Create Voice

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** a "Create Voice" flow. The user records a Hindi take and an English take, each starting with a random consent sentence. Each take is quality-gated, VAD-trimmed, resampled, RMS-normalised, transcribed offline with Whisper, consent-checked and speaker-checked, then saved as a `VoiceProfile` in Room with its files under `filesDir/voices/<id>/`.

**Architecture:**
- **`:core:audio`:** WAV, resampler, gates, recorder, player. The DSP is pure Kotlin and tested on the JVM.
- **`:asr`:** sherpa-onnx Silero VAD, Whisper and the speaker embedder, behind small interfaces in `:engine:api`.
- **`:safety`:** the consent pool and matcher.
- **`:core:voices`:** Room plus the file layout.
- **`:app`:** `TakeProcessor` (the pipeline, tested on the JVM with fakes), the Create Voice state machine and the screens.
- **Plan decision:** the consent matcher and the second-take speaker check are built here, not in P5. They are part of the same Create Voice flow, and this means no profile can reach the P3 engines without verified consent (spec anti-goal §2). P5 keeps AudioSeal, the detector and MediaStore.

**Tech Stack:** Kotlin 2.4.21, Compose + Material 3, Hilt, Room (latest stable, verified on Google Maven when Task 2.6 starts), AudioRecord/AudioTrack, sherpa-onnx 2.0.4 (`Vad`, `OfflineRecognizer`, `SpeakerEmbeddingExtractor`), JUnit4, Compose UI test.

**Spec:**
- `docs/superpowers/specs/2026-12-10-voicetwin-design.md`: §6 modules and interfaces, §8.3 Create Voice, §12 testing, §14 user decisions.
- `docs/original-brief.md`.
- Builds on `docs/superpowers/plans/2026-12-10-voicetwin-p0-p1.md` (P1 is done).

> **Ruling (Task 2.4, measured):** Whisper is replaced by Omnilingual ASR 300M v2 int8, pack `asr-omni`, used for both languages. Required packs are `silero-vad`, `asr-omni` and `spk-wespeaker`. Read "Whisper" below as this transcriber. Evidence: `docs/spikes/2026-12-asr-hindi-eval.md`.

## Global Constraints

- Everything in the P0–P1 plan's Global Constraints still applies: package `com.voicetwin`, the ABIs, no network except the model downloader, the main thread never blocks, sherpa-onnx 2.0.4, third-party file rules, HF token rules, and the commit trailer `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Capture: AudioRecord at **48 kHz, 16-bit, mono**. Resample to **24 kHz** (engine reference) and **16 kHz** (VAD, ASR, speaker).
- Reject the take if any of these is true:
  - clipping: more than **0.1 %** of samples at full scale;
  - speech RMS below **−35 dBFS**;
  - SNR below **15 dB**, with the noise floor taken from VAD-silent audio;
  - less than **3 s** of speech.
- VAD trim keeps **100 ms** margins. Normalise RMS to **0.1**.
- Consent passes when the CER is **below 0.25**. Normalisation: NFC, lowercase, strip punctuation, collapse whitespace, fold Devanagari nukta.
- Speaker check: cosine similarity of 2nd take vs 1st take **≥ 0.5**.
- Consent pool: **50 hi + 50 en** sentences. Takes per profile: **one HI then one EN**, recorded in one session (§14).
- Files:
  - `filesDir/voices/<id>/ref_<lang>_24k.wav` (engine reference);
  - `raw_<lang>_48k.wav` and `asr_<lang>.txt` (audit trail);
  - `<lang>` is `hi` or `en`.
- Recordings never leave the device. No sharing, no backup (`allowBackup=false` stays). Logs never contain transcripts or audio.
- Required packs for Create Voice: `silero-vad`, `whisper-small` (HI), `whisper-tiny` (EN), `spk-wespeaker`.
- At most one Whisper model in memory at a time. All ASR objects are released when Create Voice closes.
- Every native call runs on `Dispatchers.Default` behind a `Mutex`.

## Review Focus

1. **Microphone permission denied, including "don't ask again".** The screen explains why it needs the mic and offers "Open settings". No crash, no empty recording. *(Task 2.8: `micDenied_showsExplanationAndSettings`)*
2. **The app goes to the background, or the screen rotates, mid-recording.** Recording stops, the take is discarded, the AudioRecord is released and the state returns to Ready. The view model survives rotation. *(Task 2.3: `cancel_releasesRecorder`; Task 2.8: `backgroundDuringRecording_discardsTake`)*
3. **A required pack is missing or corrupt** (deleted on the Models screen, or never installed). Create Voice shows the missing packs and a "Set up models" button, never a crash. *(Task 2.4: `factory_missingPack_throwsMissingModel`; Task 2.8: `missingModels_showsInstallPrompt`)*
4. **A crash or I/O failure halfway through saving.** No profile row exists without its files, and no orphan directory survives a restart. *(Task 2.6: `save_failureLeavesNothing`, `cleanup_removesOrphansAndTmp`)*
5. **The mic returns pure digital silence or a constant DC offset** (common on the emulator). The take is rejected as too quiet / no speech, never with a NaN or infinite SNR. *(Task 2.2: `digitalSilence_rejected_noNaN`, `dcOffset_rejectedTooQuiet`)*

---

### Task 2.1: `:core:audio` — WAV I/O and scipy-equivalent resampler

**Files:**
- Create:
  - `core/audio/build.gradle.kts`, using plugin `voicetwin.android.library`, namespace `com.voicetwin.audio`, and test dependency junit. Add `include(":core:audio")` to `settings.gradle.kts`.
  - `core/audio/src/main/kotlin/com/voicetwin/audio/Wav.kt`
  - `core/audio/src/main/kotlin/com/voicetwin/audio/Resampler.kt`
  - `tools/make_audio_vectors.py`
- Test: `core/audio/src/test/kotlin/com/voicetwin/audio/WavTest.kt`, `ResamplerTest.kt`, and `core/audio/src/test/resources/resample_vectors.json` (generated, committed).

**Interfaces:**
- Produces:
  - `object Wav { fun write(file: File, samples: FloatArray, sampleRate: Int); fun read(file: File): Pcm }`
  - `data class Pcm(val samples: FloatArray, val sampleRate: Int)`
  - `object Resampler { fun resample(x: FloatArray, fromRate: Int, toRate: Int): FloatArray }`

- [ ] **Step 1:** Write `tools/make_audio_vectors.py`. It runs with `python -I`, using the venv's numpy 2.4.6 and scipy 1.17.1.
  - Input: 4,800 samples at 48 kHz, made of `0.5*sin(2π·440t) + 0.3*sin(2π·7000t) + 0.05*N(0,1)` with seed 0.
  - For each (from, to) in `[(48000,24000), (48000,16000), (24000,16000), (16000,24000), (44100,16000)]`, compute `scipy.signal.resample_poly(x, up, down)` with up/down reduced by their gcd.
  - Write `{"input": [...], "cases": [{"from":…, "to":…, "output":[…]}]}` with values rounded to 7 decimals.
  - Run it and commit the JSON.
- [ ] **Step 2: Write the failing tests.**
  - `WavTest`:
    - `roundTrip_pcm16_within1lsb`: max abs diff ≤ 1/32768, and the header sample rate is preserved.
    - `write_clampsOutOfRange`: 1.5 → 32767 and −1.5 → −32768.
    - `read_skipsUnknownChunks`: a hand-built RIFF with a `LIST` chunk before `data` reads the right samples.
    - `read_rejectsNonPcm16`: format 3 or stereo → `IllegalArgumentException`.
  - `ResamplerTest`:
    - `matchesScipy_allCases`: max abs diff < 1e-5 for every case, and the output length equals scipy's.
    - `sameRate_returnsCopy`.
- [ ] **Step 3:** Run `./gradlew :core:audio:testDebugUnitTest` → FAIL (unresolved references).
- [ ] **Step 4:** Implement.
  - **Resampler:** port `resample_poly` from `tools/.venv/Lib/site-packages/scipy/signal/_signaltools.py`, together with `firwin`'s Kaiser design. Read the source; do not execute it.
    - Default window `('kaiser', 5.0)`, `half_len = 10*max(up,down)`, taps scaled by `up`, and the same pre/post padding and trimming as scipy.
    - Compute in `Double` and return `Float`. Do the polyphase work directly: never materialise the upsampled signal.
  - **Wav:** RIFF/WAVE, PCM16 little-endian, mono only. Skip any chunk that isn't `fmt ` or `data`. Writing is atomic: write `file.tmp`, then rename.
- [ ] **Step 5:** Run → PASS.
- [ ] **Step 6:** Commit: `feat(audio): wav io and scipy-equivalent resampler`.

### Task 2.2: Quality gates, trim and normalisation

**Files:**
- Create: `core/audio/src/main/kotlin/com/voicetwin/audio/Quality.kt`, `core/audio/src/main/kotlin/com/voicetwin/audio/Preprocess.kt`
- Test: `core/audio/src/test/kotlin/com/voicetwin/audio/QualityGateTest.kt`, `PreprocessTest.kt`

**Interfaces:**
- Consumes: speech segments as `List<IntRange>` of 16 kHz sample indices (from Task 2.4's `SpeechDetector`).
- Produces:
  - `enum class QualityIssue { NO_SPEECH, CLIPPING, TOO_QUIET, TOO_NOISY, TOO_SHORT }`
  - `data class QualityReport(val issues: List<QualityIssue>, val speechSec: Float, val speechDbfs: Float, val snrDb: Float, val clippedFraction: Float)`, where `ok` = `issues.isEmpty()`
  - `object QualityGate { fun check(raw48k: FloatArray, x16k: FloatArray, speech: List<IntRange>): QualityReport }`
  - `object Preprocess { fun speechSpan(speech: List<IntRange>, length16k: Int, marginMs: Int = 100): IntRange; fun normalizeRms(x: FloatArray, target: Float = 0.1f, peakCeiling: Float = 0.99f): FloatArray }`

**Rules** (fix these exactly):
- **dBFS:** `20·log10(rms)`.
- **Clipping:** the fraction of `raw48k` samples with `|x| ≥ 0.999`. CLIPPING if it is > 0.001.
- **Speech RMS:** taken over the `x16k` samples inside `speech`. TOO_QUIET if it is < −35 dBFS.
- **Noise:** the `x16k` samples outside `speech`, excluding 100 ms next to each segment.
  - If that is ≥ 0.3 s of audio, the noise RMS is its RMS.
  - Otherwise, it is the RMS of the quietest 10 % of 20 ms frames (at least 1 frame).
  - `snr = 20·log10(speechRms / max(noiseRms, 1e-6))`, clamped to [0, 60]. TOO_NOISY if it is < 15.
- **Speech length:** total speech < 3.0 s → TOO_SHORT.
- **Empty `speech`:** NO_SPEECH only, with `speechSec` = 0, `speechDbfs` = −120 and `snrDb` = 0.
- **Span:** from the first segment's start minus the margin to the last segment's end plus the margin, clamped to the clip. Internal pauses are kept.
- **Normalise:** apply a gain to reach RMS `target`. If that puts the peak above `peakCeiling`, scale down to the ceiling instead. Silence (RMS = 0) is returned unchanged.

- [ ] **Step 1: Write the failing tests.** All use synthetic signals (sine bursts at known RMS plus seeded noise).
  - `cleanSpeech_passes`: 4 s of −20 dBFS speech, −60 dBFS noise → no issues; `snrDb` between 38 and 42.
  - `clipped_rejected`: 0.5 % of samples set to 1.0 → `CLIPPING`.
  - `quiet_rejected`: speech at −40 dBFS → `TOO_QUIET`.
  - `noisy_rejected`: speech at −20 dBFS, noise at −30 dBFS → `TOO_NOISY`.
  - `short_rejected`: 2.5 s of speech → `TOO_SHORT`.
  - `digitalSilence_rejected_noNaN`: all zeros with empty segments → `[NO_SPEECH]`, and every float is finite.
  - `dcOffset_rejectedTooQuiet`: constant 0.001 with one segment covering 4 s → contains `TOO_QUIET`; `snrDb` is finite.
  - `multipleIssues_allReported`: quiet and short → both.
  - `speechSpan_addsMarginsAndClamps`.
  - `normalizeRms_hitsTarget` (±1 %).
  - `normalizeRms_respectsPeakCeiling`.
  - `normalizeRms_silenceUnchanged`.
- [ ] **Step 2:** Run → FAIL. **Step 3:** Implement. **Step 4:** Run → PASS.
- [ ] **Step 5:** Commit: `feat(audio): quality gates, vad span trim, rms normalisation`.

### Task 2.3: Recorder and clip player

**Files:**
- Create: `core/audio/src/main/kotlin/com/voicetwin/audio/AudioRecorder.kt`, `core/audio/src/main/kotlin/com/voicetwin/audio/ClipPlayer.kt`
- Modify:
  - `core/audio/build.gradle.kts`: add coroutines, `javax.inject`, and androidTest dependencies (androidx test runner/junit, `androidx.test:rules`, coroutines-test).
  - `gradle/libs.versions.toml`: add `androidx-test-rules`.
- Test: `core/audio/src/androidTest/kotlin/com/voicetwin/audio/RecorderPlayerTest.kt`, plus `core/audio/src/androidTest/AndroidManifest.xml` with `RECORD_AUDIO`.

**Interfaces:**
- Produces:
  - `interface TakeRecorder { fun record(maxMs: Long, stop: StateFlow<Boolean>): Flow<RecorderEvent> }`
  - `sealed interface RecorderEvent { data class Level(val dbfs: Float, val elapsedMs: Long); class Finished(val samples48k: FloatArray) }`
  - `class RecorderException(val reason: Reason, msg: String) : Exception(msg)`, with `enum Reason { NO_PERMISSION, INIT_FAILED, READ_FAILED }`
  - `class AudioRecorder @Inject constructor(@ApplicationContext ctx: Context) : TakeRecorder`
  - `class ClipPlayer @Inject constructor() { suspend fun play(samples: FloatArray, sampleRate: Int) }`

**Behaviour:**
- **Audio source:** `UNPROCESSED` when `AudioManager.getProperty(PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"`, otherwise `VOICE_RECOGNITION`. Both avoid AGC and noise suppression, which damage a cloning reference.
- **Format and buffer:** 48 kHz, mono, PCM16. Buffer = max(minBufferSize, 100 ms).
- **Level events:** read 2,400-sample (50 ms) chunks and emit a `Level` for each. Level = chunk dBFS, floored at −90.
- **Finishing:** emit `Finished` when `stop` turns true or when `maxMs` is reached.
- **Cancelling the collector** stops and releases the AudioRecord and discards the samples.
- **Threading:** runs on `Dispatchers.IO`.
- **ClipPlayer:** AudioTrack `MODE_STATIC`, float PCM. It suspends until playback ends; cancelling stops and releases the AudioTrack.

- [ ] **Step 1: Write the failing instrumented tests.** Use `GrantPermissionRule` for `RECORD_AUDIO`.
  - `record_oneSecond_returnsAbout48kSamples`: set `stop` after 1,000 ms; size in [38,400, 76,800]; at least 10 `Level` events.
  - `record_maxMs_finishesItself`: `maxMs` = 500, so it finishes without `stop`.
  - `cancel_releasesRecorder`: cancel mid-recording, then a second `record` succeeds. This proves the AudioRecord was released.
  - `player_playsAndReturns`: 0.3 s of silence at 24 kHz completes within 2 s.
  - `player_cancelStopsPromptly`: 5 s clip, cancel after 200 ms → the job completes within 500 ms.
- [ ] **Step 2:** Run `./gradlew :core:audio:connectedDebugAndroidTest` → FAIL. **Step 3:** Implement. **Step 4:** Run → PASS on the emulator.
- [ ] **Step 5:** Commit: `feat(audio): 48 kHz recorder with levels, clip player`.

### Task 2.4: `:asr` — Silero VAD, Whisper transcriber, speaker embedder

**Files:**
- Modify:
  - `engine/api/src/main/kotlin/com/voicetwin/engine/api/Api.kt`: add the two interfaces below.
  - `settings.gradle.kts`: add `include(":asr")`.
- Create:
  - `asr/build.gradle.kts`, using plugins `voicetwin.android.library` and `voicetwin.hilt`, namespace `com.voicetwin.asr`. Dependencies: `:engine:api`, `:core:native`, `:core:models`, coroutines. androidTest: `:core:audio`.
  - `asr/src/main/kotlin/com/voicetwin/asr/SileroSpeechDetector.kt`
  - `asr/src/main/kotlin/com/voicetwin/asr/WhisperTranscriber.kt`
  - `asr/src/main/kotlin/com/voicetwin/asr/SherpaSpeakerEmbedder.kt`
  - `asr/src/main/kotlin/com/voicetwin/asr/AsrFactory.kt`
  - `asr/src/main/kotlin/com/voicetwin/asr/di/AsrModule.kt`
  - `tools/push_test_models.py`
- Test: `asr/src/androidTest/kotlin/com/voicetwin/asr/AsrInstrumentedTest.kt`, `asr/src/test/kotlin/com/voicetwin/asr/AsrFactoryTest.kt`

**Interfaces:**
- Produces (in `:engine:api`):
  - `interface SpeechDetector { suspend fun segments(samples16k: FloatArray): List<IntRange> }`
  - `interface SpeakerEmbedder { suspend fun embed(samples16k: FloatArray): FloatArray }`
- Produces (in `:asr`):
  - `class MissingModelException(val packIds: List<String>) : Exception()`
  - `class AsrFactory @Inject constructor(paths: PackPaths)` with:
    - `fun detector(): SpeechDetector`
    - `fun transcriber(): Transcriber`
    - `fun embedder(): SpeakerEmbedder`
    - `fun missing(): List<String>`: required packs that are not installed
    - `fun release()`
  - `fun interface PackPaths { fun pathOf(packId: String, file: String): File? }`. The Hilt binding is `ModelRepository::pathOf`; this keeps the factory JVM-testable.
  - `const val` pack ids: `VAD_PACK = "silero-vad"`, `ASR_HI_PACK = "whisper-small"`, `ASR_EN_PACK = "whisper-tiny"`, `SPK_PACK = "spk-wespeaker"`.
  - `AsrModule` provides `SpeechDetector`, `Transcriber` and `SpeakerEmbedder` (unscoped, delegating to the singleton `AsrFactory`) and `PackPaths`.

**sherpa-onnx 2.0.4 API** (verified by javap on the vendored AAR; pass `null` for AssetManager to load from files):
- `Vad(null, VadModelConfig(sileroVadModelConfig = SileroVadModelConfig(model, threshold = 0.5f, minSilenceDuration = 0.25f, minSpeechDuration = 0.25f, windowSize = 512, maxSpeechDuration = 20f), sampleRate = 16000, numThreads = 1))`.
  - Call `acceptWaveform` in 512-sample chunks, then `flush()`.
  - Drain with `while (!empty()) { front(); pop() }`. Each `SpeechSegment(start, samples)` becomes `start until start + samples.size`.
  - Call `reset()` before each use.
- `OfflineRecognizer(null, OfflineRecognizerConfig(featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80), modelConfig = OfflineModelConfig(whisper = OfflineWhisperModelConfig(encoder, decoder, language = "hi"|"en", task = "transcribe"), tokens = …, modelType = "whisper", numThreads = 2)))`.
  - Then `createStream()`, `acceptWaveform(samples, 16000)`, `decode(stream)`, `getResult(stream).text.trim()`, then release the stream.
- `SpeakerEmbeddingExtractor(null, SpeakerEmbeddingExtractorConfig(model, numThreads = 2))`.
  - Then `createStream()`, `acceptWaveform(samples, 16000)`, `inputFinished()`. Check `isReady` before `compute(stream)`.

**Rules:**
- **Which Whisper model:** `lang == HI` → whisper-small; `EN` → whisper-tiny; `null` → whisper-small with `language = ""`.
- **One Whisper at a time:** switching language releases the previous recognizer.
- **Sample rate:** `transcribe` requires `sr == 16000` (`require`).
- **Threading:** each object is created lazily, cached in `AsrFactory`, guarded by a `Mutex`, and runs on `Dispatchers.Default`.
- **Missing pack:** if `pathOf` returns null for any file, throw `MissingModelException(listOf(packId))`.

- [ ] **Step 1:** Write `tools/push_test_models.py --serial <id>`.
  - Push the four packs from `tools/.cache/models/` to `/data/local/tmp/voicetwin/<packId>/`, keeping the manifest's file paths.
  - Push `whisper-tiny/…/test_wavs/0.wav` and its `trans.txt` line to `/data/local/tmp/voicetwin/test/en.wav` and `en.txt`.
  - If they exist, push `tools/spike/ref/hi.wav` and `hi.txt` to `test/hi.wav` and `hi.txt`. They are pushed, never committed.
  - Then confirm the app can read them: the test's first assertion does this.
  - Fallback, only if SELinux denies the read: copy the files into the test package's files directory with `adb shell run-as`. Record this as a ruling if it's needed.
- [ ] **Step 2: Write the failing tests.**
  - JVM tests (`AsrFactoryTest`, with fake `PackPaths`):
    - `factory_missingPack_throwsMissingModel`;
    - `missing_listsOnlyUninstalled`.
  - Instrumented tests (models under `/data/local/tmp/voicetwin`):
    - `vad_findsSpeechInEnglishWav`: at least 1 segment, total speech within ±25 % of the clip length minus its leading and trailing silence.
    - `vad_silence_noSegments`: 3 s of zeros → empty list.
    - `whisperTiny_transcribesEnglish`: CER < 0.15 against `en.txt` (lowercase, punctuation stripped).
    - `whisperSmall_transcribesHindi`: CER < 0.35 against `hi.txt`. Use `assumeTrue` only when `test/hi.wav` is absent, and record any skip in the ledger.
    - `embedder_sameSpeakerHalves_above06`: the embedding of the first half of `en.wav` vs the second half gives cosine > 0.6; its dimension is the extractor's `dim()`.
    - `transcriber_switchLanguage_releasesPrevious`: calling hi then en then hi works without an out-of-memory error.
- [ ] **Step 3:** Run `./gradlew :asr:testDebugUnitTest :asr:connectedDebugAndroidTest` → FAIL. **Step 4:** Implement. **Step 5:** Run → PASS. The XML must show `skipped="0"`, except the hi test when no recording exists.
- [ ] **Step 6:** Commit: `feat(asr): silero vad, whisper transcriber, speaker embedder`.

### Task 2.5: `:safety` — consent pool and matcher

**Files:**
- Create:
  - `safety/build.gradle.kts`, using plugin `voicetwin.android.library`, namespace `com.voicetwin.safety`. Dependency: `:engine:api`. Add `include(":safety")`.
  - `safety/src/main/resources/consent_hi.txt` and `consent_en.txt` (one sentence per line).
  - `safety/src/main/kotlin/com/voicetwin/safety/ConsentPool.kt`
  - `safety/src/main/kotlin/com/voicetwin/safety/ConsentMatcher.kt`
- Test: `safety/src/test/kotlin/com/voicetwin/safety/ConsentPoolTest.kt`, `ConsentMatcherTest.kt`

**Interfaces:**
- Produces:
  - `class ConsentPool(val hi: List<String>, val en: List<String>)` with `companion fun load(): ConsentPool` and `fun pick(lang: Lang, random: Random, exclude: Set<String> = emptySet()): String`
  - `object ConsentText { fun normalize(s: String): String }`
  - `data class ConsentResult(val cer: Float, val passed: Boolean)`
  - `object ConsentMatcher { const val MAX_CER = 0.25f; fun match(sentence: String, transcript: String): ConsentResult }`
  - `object SpeakerCheck { const val MIN_SIM = 0.5f; fun cosine(a: FloatArray, b: FloatArray): Float }`

**Sentences** (builder writes them under these rules):
- English: 10–18 words. Each contains "my voice" and "this app" and states agreement to cloning, followed by a varied everyday clause for phonetic coverage.
- Hindi: 10–18 words, Devanagari only (no Latin, no digits). Each contains "मेरी आवाज़" and "इस ऐप". Use the gender-neutral "मेरी सहमति है …"; never देता/देती.
- Don't use the brand name. Whisper spells it unpredictably, and that would inflate the CER.

**Normalisation** (in this order):
1. Unicode NFC, then lowercase.
2. Replace U+0958–U+095F with their NFD (decomposed) forms, then drop the nukta U+093C. Fold chandrabindu U+0901 to anusvara U+0902; this fold is a plan decision to absorb common ASR variation.
3. Replace every character in Unicode categories P* and S* with a space. This covers `।` and `॥`.
4. Collapse whitespace and trim.

**Match:**
- `s = normalize(sentence)` and `t = normalize(transcript)`. Count code points.
- Use semi-global edit distance: `s` must align completely, to a substring of `t` that starts at an index ≤ `s.length / 2`. In DP terms, `D[0][j] = 0` for `j ≤ s.length/2` and `D[0][j] = j - s.length/2` beyond that.
- The result is `min_j D[|s|][j]`. `cer = dist / |s|`, and `passed = cer < 0.25`. An empty `t` gives `cer = 1`.

- [ ] **Step 1: Write the failing tests.**
  - `ConsentPoolTest`:
    - `pools_have50Each_unique`;
    - `english_containsRequiredPhrases_wordCount`;
    - `hindi_devanagariOnly_containsRequiredPhrases_noGenderedVerb`;
    - `pick_respectsExclude`;
    - `pick_isDeterministicForSeed`.
  - `ConsentMatcherTest`:
    - `identical_cer0`;
    - `sentenceThenMore_cer0`;
    - `fillerPrefix_cer0`: `"uh " + sentence`;
    - `oneSubstitution_in20chars_is005`;
    - `punctuationAndCase_ignored`;
    - `hindiNukta_folded`: `"ज़रूर"` vs `"जरूर"` → 0;
    - `hindiDanda_ignored`;
    - `unrelated_fails`;
    - `sentenceLateInTranscript_fails`: the sentence appears after 2×|s| chars of other speech;
    - `emptyTranscript_cer1`.
  - `SpeakerCheckTest`:
    - `cosine_identical1_orthogonal0`;
    - `cosine_zeroVector_is0`.
- [ ] **Step 2:** Run `./gradlew :safety:testDebugUnitTest` → FAIL. **Step 3:** Implement and write the 100 sentences. **Step 4:** Run → PASS.
- [ ] **Step 5:** Commit: `feat(safety): consent sentence pool, consent matcher, speaker cosine`.

### Task 2.6: `:core:voices` — Room profiles and file layout

**Files:**
- Create:
  - `core/voices/build.gradle.kts`, using plugins `voicetwin.android.library`, `voicetwin.hilt` and `androidx.room`, namespace `com.voicetwin.voices`.
    - Dependencies: Room runtime + ktx, `ksp(room-compiler)`, `:engine:api`, `:core:audio`.
    - Room schema dir `core/voices/schemas` (committed). Add `include(":core:voices")`.
  - `core/voices/src/main/kotlin/com/voicetwin/voices/VoiceDb.kt`, holding the entities, DAO and database.
  - `core/voices/src/main/kotlin/com/voicetwin/voices/VoiceRepository.kt`
  - `core/voices/src/main/kotlin/com/voicetwin/voices/di/VoicesModule.kt`
- Modify: `gradle/libs.versions.toml`. Add Room and the `androidx.room` plugin at the latest stable version, and record the version in the ledger.
- Test: `core/voices/src/androidTest/kotlin/com/voicetwin/voices/VoiceRepositoryTest.kt` (in-memory DB, temp dir).

**Interfaces:**
- Consumes: `Wav.write` (Task 2.1).
- Produces:
  - `data class NewTake(val lang: Lang, val ref24k: FloatArray, val raw48k: FloatArray, val refText: String, val asrText: String, val consentSentence: String, val consentCer: Float, val speakerSim: Float?, val snrDb: Float, val speechSec: Float)`
  - `class VoiceRepository(db: VoiceDb, voicesRoot: File, io: CoroutineDispatcher = Dispatchers.IO)` with:
    - `val voices: Flow<List<VoiceProfile>>`
    - `suspend fun save(name: String, takes: List<NewTake>): VoiceProfile`
    - `suspend fun delete(id: String)`
    - `suspend fun cleanup()`
  - Entities:
    - `VoiceEntity(id PK, name, createdAt, consentVerified)`
    - `TakeEntity(voiceId FK→VoiceEntity ON DELETE CASCADE, lang, refPath, refText, asrText, consentSentence, consentCer, speakerSim?, snrDb, speechSec, rawPath)`, with primary key (voiceId, lang).

**Rules for `save`:**
1. Validate:
   - `name.trim()` is 1–40 chars;
   - the takes cover exactly {HI, EN};
   - every `consentCer < 0.25`;
   - the EN take's `speakerSim ≥ 0.5`;
   - every `refText` is non-blank.

   Otherwise throw `IllegalArgumentException`.
2. Use id = random UUID. Write `ref_<lang>_24k.wav`, `raw_<lang>_48k.wav` and `asr_<lang>.txt` into `voicesRoot/<id>.tmp/`, then rename the directory to `voicesRoot/<id>`.
3. Insert the voice and its takes in one `@Transaction`, with `consentVerified = true`. If any step fails, delete both directories and rethrow.

**Other rules:**
- **`delete`:** remove the DB row, then the directory.
- **`cleanup`** (called once from the Hilt provider's scope, off the main thread): delete `*.tmp` directories and any `voicesRoot/<dir>` without a DB row.

- [ ] **Step 1: Write the failing tests.**
  - `save_writesFilesAndRow_flowEmitsProfile`: files exist; `refs[HI].wavPath` ends with `ref_hi_24k.wav`; reading the WAV gives 24 kHz.
  - `save_rejectsMissingLanguage`.
  - `save_rejectsFailedConsent`.
  - `save_rejectsLowSpeakerSim`.
  - `save_failureLeavesNothing`: inject a failure by making `voicesRoot` read-only after the tmp write, or with a DAO that throws. Afterwards there is no row and no directory.
  - `delete_removesRowAndDir`.
  - `cleanup_removesOrphansAndTmp`.
- [ ] **Step 2:** Run `./gradlew :core:voices:connectedDebugAndroidTest` → FAIL. **Step 3:** Implement. **Step 4:** Run → PASS.
- [ ] **Step 5:** Commit: `feat(voices): room voice profiles with atomic file layout`.

### Task 2.7: `TakeProcessor` — the per-take pipeline

**Files:**
- Create: `app/src/main/kotlin/com/voicetwin/createvoice/TakeProcessor.kt`, `app/src/main/kotlin/com/voicetwin/createvoice/CreateVoiceModule.kt`
- Modify: `app/build.gradle.kts`. Add `:core:audio`, `:asr`, `:safety` and `:core:voices`; test dependencies junit and coroutines-test.
- Test: `app/src/test/kotlin/com/voicetwin/createvoice/TakeProcessorTest.kt` (JVM, with fakes).

**Interfaces:**
- Consumes:
  - `SpeechDetector`, `Transcriber`, `SpeakerEmbedder` (Task 2.4);
  - `QualityGate`, `Preprocess`, `Resampler` (Tasks 2.1–2.2);
  - `ConsentMatcher`, `SpeakerCheck` (Task 2.5);
  - `NewTake` (Task 2.6).
- Produces:
  - `enum class RejectReason { NO_SPEECH, CLIPPING, TOO_QUIET, TOO_NOISY, TOO_SHORT, CONSENT_MISMATCH, SPEAKER_MISMATCH }`
  - `sealed interface TakeOutcome { data class Accepted(val take: NewTake, val embedding: FloatArray); data class Rejected(val reasons: List<RejectReason>, val transcript: String?, val consentCer: Float?, val speakerSim: Float?) }`
  - `class TakeProcessor(detector: Provider<SpeechDetector>, transcriber: Provider<Transcriber>, embedder: Provider<SpeakerEmbedder>, compute: CoroutineDispatcher)`, with `suspend fun process(raw48k: FloatArray, lang: Lang, consentSentence: String, firstEmbedding: FloatArray?): TakeOutcome`
    - It has no `@Inject` constructor. An app Hilt module (`app/src/main/kotlin/com/voicetwin/createvoice/CreateVoiceModule.kt`) `@Provides` it with `Dispatchers.Default`; tests pass a test dispatcher.

**Order** (stop at the first stage that rejects):
1. `x16 = resample(raw, 48000→16000)`, then `segs = detector.segments(x16)`, then `QualityGate.check`. Quality issues → `Rejected` (no transcript).
2. Trim:
   - `span16 = Preprocess.speechSpan(segs, x16.size)`;
   - `trimmed16 = x16[span16]`;
   - `trimmed48 = raw[span16.first*3 .. span16.last*3+2]` (clamped);
   - `ref24k = normalizeRms(resample(trimmed48, 48000→24000))`.
3. `transcript = transcriber.transcribe(trimmed16, 16000, lang)`, then `ConsentMatcher.match(consentSentence, transcript.text)`. Failure → `Rejected([CONSENT_MISMATCH], transcript, cer, null)`.
4. `emb = embedder.embed(trimmed16)`. If `firstEmbedding != null`: `sim = SpeakerCheck.cosine`, and `sim < 0.5` → `Rejected([SPEAKER_MISMATCH], …)`.
5. `Accepted(NewTake(lang, ref24k, raw, refText = transcript.text, asrText = transcript.text, consentSentence, cer, sim, report.snrDb, report.speechSec), emb)`.

- [ ] **Step 1: Write the failing tests** (fake detector, transcriber and embedder; a synthetic 48 kHz signal).
  - `goodTake_accepted_refIs24kNormalised`: RMS 0.1 ± 1 %; length ≈ span × 0.5.
  - `quietTake_rejectedBeforeAsr`: the fake transcriber records no calls.
  - `wrongSentence_rejectedConsent_withCer`.
  - `secondTake_differentSpeaker_rejected`.
  - `secondTake_sameSpeaker_accepted_simRecorded`.
  - `trimKeepsMargins`: speech at 1.0–5.0 s → `ref24k` covers 0.9–5.1 s.
  - `missingModel_propagates`: a provider throwing `MissingModelException` → `process` throws it.
- [ ] **Step 2:** Run `./gradlew :app:testDebugUnitTest` → FAIL. **Step 3:** Implement. **Step 4:** Run → PASS.
- [ ] **Step 5:** Commit: `feat(p2): take processor — gates, trim, asr, consent, speaker check`.

### Task 2.8: Create Voice and Voices screens

**Files:**
- Create:
  - `app/src/main/kotlin/com/voicetwin/createvoice/CreateVoiceViewModel.kt`
  - `app/src/main/kotlin/com/voicetwin/createvoice/CreateVoiceScreen.kt`: a stateless `CreateVoiceContent` plus a `CreateVoiceRoute`, which handles the permission request and the lifecycle.
  - `app/src/main/kotlin/com/voicetwin/voices/VoicesScreen.kt`: a stateless `VoicesContent` plus a `VoicesRoute` and `VoicesViewModel`.
- Modify:
  - `app/src/main/AndroidManifest.xml`: add `<uses-permission android:name="android.permission.RECORD_AUDIO" />`.
  - `app/src/main/kotlin/com/voicetwin/ui/VoiceTwinNavHost.kt`: add routes `voices` and `create_voice`; Onboarding gets a "My voices" button.
- Test:
  - `app/src/test/kotlin/com/voicetwin/createvoice/CreateVoiceViewModelTest.kt` (JVM; fake `TakeRecorder` and `TakeProcessor` inputs);
  - `app/src/androidTest/kotlin/com/voicetwin/ui/CreateVoiceScreenTest.kt`;
  - `app/src/androidTest/kotlin/com/voicetwin/ui/VoicesScreenTest.kt`.

**Interfaces:**
- Consumes:
  - `TakeRecorder`, `ClipPlayer` (Task 2.3);
  - `AsrFactory.missing()` / `release()` (Task 2.4);
  - `ConsentPool` (Task 2.5);
  - `VoiceRepository` (Task 2.6);
  - `TakeProcessor` (Task 2.7).
- Produces:
  - `sealed interface CreateVoiceState`:
    - `MissingModels(packIds)`
    - `Ready(lang, sentence)`
    - `Recording(lang, sentence, dbfs, elapsedMs)`
    - `Processing(lang)`
    - `Rejected(lang, sentence, reasons, transcript)`
    - `Review(lang, take, refText)`
    - `Naming(name)`
    - `Saving`
    - `Saved(profileId)`
    - `Failed(message)`
  - View model methods: `start()`, `stop()`, `cancelRecording()`, `retry()`, `editRefText(String)`, `playTake()`, `accept()`, `setName(String)`, `save()`.

**Flow:**
- **On open:**
  - If `missing()` is non-empty → `MissingModels`.
  - Otherwise → `Ready(HI, pool.pick(HI, exclude = used))`.
- **Recording:**
  - `start()` → `Recording`, with `maxMs = 15_000`.
  - Stop is enabled only after 6 s; the UI hint reads "6–12 seconds".
  - `Finished` → `Processing` → `TakeProcessor.process(…)`.
- **After processing:**
  - `Rejected` → `Rejected`. Retry → `Ready` with a new sentence.
  - `Accepted` → `Review`. Its ref text is editable, there is a Play button, and Accept is disabled while the ref text is blank.
- **Accept:**
  - Accepting HI keeps its embedding and goes to `Ready(EN, …)`.
  - Accepting EN → `Naming`.
- **Save:**
  - `Saving` → `VoiceRepository.save` → `Saved`, then the route navigates to `voices`.
  - An exception → `Failed(message)`.
- **Lifecycle:**
  - `cancelRecording()` is called from the route's `ON_STOP`. It returns to `Ready` with the same sentence.
  - `onCleared()` calls `asrFactory.release()`.
- **Rejection copy:**

| Reason | Message |
|---|---|
| NO_SPEECH | "We couldn't hear any speech." |
| CLIPPING | "Too loud — move the phone a little further away." |
| TOO_QUIET | "Too quiet — speak up or move closer." |
| TOO_NOISY | "Too much background noise — find a quieter place." |
| TOO_SHORT | "Keep talking for at least 6 seconds." |
| CONSENT_MISMATCH | "The consent sentence didn't match — read it exactly, first." |
| SPEAKER_MISMATCH | "This doesn't sound like the same person as the Hindi take." |

- **Voices screen:**
  - Each row shows the name, HI/EN chips, the creation date and a "Consent verified" chip.
  - Delete asks for confirmation.
  - A "Create voice" button.

- [ ] **Step 1: Write the failing tests.**
  - View model (JVM):
    - `fullFlow_hiThenEn_saves`: the fake recorder yields a good take twice → `Saved`; the second process call receives the first embedding.
    - `rejected_retry_newSentence`.
    - `backgroundDuringRecording_discardsTake`: `cancelRecording` mid-recording → `Ready`, same sentence, no process call.
    - `missingModels_state`.
    - `saveFailure_showsFailed`.
  - `CreateVoiceScreenTest`:
    - `ready_showsConsentSentence`;
    - `recording_stopDisabledBefore6s`;
    - `rejected_showsReasonCopy_andRetry`;
    - `review_acceptDisabledWhenRefTextBlank`;
    - `missingModels_showsInstallPrompt`;
    - `micDenied_showsExplanationAndSettings`.
  - `VoicesScreenTest`:
    - `voicesList_showsProfilesAndConsentChip`;
    - `deleteVoice_requiresConfirmation`.
- [ ] **Step 2:** Run `./gradlew :app:testDebugUnitTest :app:connectedDebugAndroidTest` → FAIL. **Step 3:** Implement. **Step 4:** Run → PASS.
- [ ] **Step 5:** Commit: `feat(p2): create voice flow and voices list`.

### Task 2.9: P2 wrap-up and acceptance

- [ ] **Step 1:** Run `./gradlew test connectedDebugAndroidTest assembleRelease` on the emulator. Everything passes; the only allowed skip is the hi ASR test when no recording exists.
- [ ] **Step 2: Emulator acceptance (spec §11 P2).**
  - Restart the AVD with `-allow-host-audio`, and install the four required packs from the Models screen.
  - Create a voice using the PC microphone. Record → trim → transcribe → save must complete, and the profile must appear on the Voices screen.
  - Pull `files/voices/<id>/` with `run-as` and check that both `ref_*_24k.wav` files are 24 kHz with RMS ≈ 0.1.
- [ ] **Step 3: Phone acceptance.** Repeat Step 2 on the Moto Edge 70, using the user's own voice. **The user records; never automate the microphone.** Also run `connectedDebugAndroidTest` on the phone.
- [ ] **Step 4: Tune the speaker threshold (§8.3).**
  - Log (ledger only, never on device) the cosine for:
    - the user's HI take vs their EN take;
    - the user's HI take vs `test/en.wav` (a different speaker).
  - Keep 0.5 if same-speaker ≥ 0.55 and different-speaker ≤ 0.45. Otherwise stop and report the numbers to the user before changing it.
- [ ] **Step 5:** Report to the user (what was built, how to run it, test results, known issues), then write the P3 plan, using the P0 DhVaani go/no-go.
