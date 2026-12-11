# VoiceTwin P5 Implementation Plan: Watermark, detector, save and share

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** every sample VoiceTwin plays or saves carries an inaudible AudioSeal watermark. Users can save or share a clip as `VoiceTwin_<timestamp>_AI-generated.wav`, and a Detector screen tells whether any audio file came from VoiceTwin.

**Architecture:**
- **`:safety`** gains `Watermarker` and `WatermarkDetector`:
  - pure-Kotlin signal logic (resample, pad to 320, residual add, bit decode) behind a `WatermarkModel` seam;
  - `OrtWatermarkModel` runs the two AudioSeal ONNX graphs through ONNX Runtime.
- **Synthesis:** `RealSynthesizer` watermarks each sentence chunk before it reaches the player, and keeps the last watermarked output for Save/Share.
- **`:core:audio`:** `Wav.write` gains a `LIST/INFO ICMT` comment. A new `AudioDecoder` (MediaExtractor + MediaCodec) feeds the detector.
- **`:app`:** Save/Share on the Speak screen, plus a Detector screen.
- **Consent verification** (also in the spec's P5 row) was built in P2 and is not repeated here.

**Tech Stack:** ONNX Runtime Android 1.32 (`OrtSessionFactory`, CPU), MediaStore, MediaExtractor/MediaCodec, Storage Access Framework, Compose.

**Spec:**
- `docs/superpowers/specs/2026-12-10-voicetwin-design.md`: §5 (AudioSeal), §8.5 output, §8.6 detector, §11 P5.
- P0 Task 0.5 (`tools/spike/audioseal_rt.py`, PASS).

## Global Constraints

- Everything in the earlier plans' Global Constraints still applies.
- **AudioSeal pack `audioseal`:**
  - `audioseal-16bit-generator.onnx`: inputs `audio (1,1,T) float`, `message (1,16) int64`; output: watermark residual `(1,1,T)`.
  - `audioseal-16bit-detector.onnx`: input `audio (1,1,T)`; outputs `prob (1,T)`, `bits (1,16,T)`.
  - T is a multiple of **320** at **16 kHz**.
- **Message:** a fixed 16-bit app ID **0xA5C3**, MSB first: bit `i` = `(0xA5C3 >> (15 - i)) & 1`.
- **Embedding:**
  1. Take a 24 kHz chunk to 16 kHz and pad it to ×320.
  2. Run the generator, crop to the original 16 kHz length, and resample the residual to 24 kHz.
  3. Pad or crop it to the chunk length, add it to the **original 24 kHz** audio, and clip to ±1.
- **Detection:**
  1. Resample to 16 kHz and pad to ×320.
  2. `p` = mean(prob); bit `i` = mean over T of `bits[0,i,:]` > 0.
  3. Verdict "AI-generated (VoiceTwin) likely" when **p > 0.5 and the bits == 0xA5C3**.
- **Round-trip acceptance:** p > 0.9 on watermarked speech, after a PCM16 re-encode as well. Clean speech has p < 0.5.
- **Packs:** `audioseal` becomes required for Speak, so `missingPacks` includes it. Every sample that leaves the app is watermarked (§8.5).
- **Output file:**
  - `VoiceTwin_<yyyyMMdd_HHmmss>_AI-generated.wav`, PCM16 mono 24 kHz;
  - a `LIST/INFO` chunk with `ICMT=AI-generated voice (VoiceTwin)`;
  - saved to MediaStore Audio under `Music/VoiceTwin/`. API 26–28 need `WRITE_EXTERNAL_STORAGE` (maxSdkVersion 28).
- **Share:** `ACTION_SEND` with the MediaStore URI and `FLAG_GRANT_READ_URI_PERMISSION`.

## Review Focus

1. **Chunks shorter than 320 samples at 16 kHz**, such as a tiny sentence: padding must work and the output length must equal the input length. Covered by `WatermarkerTest.shortChunk_sameLength`.
2. **Clipping:** loud speech plus residual must stay within ±1. Covered by `WatermarkerTest.clipsToUnitRange`.
3. **Detector input that is stereo, 44.1/48 kHz or compressed (m4a/mp3):** downmix and resample. Covered by `AudioDecoderTest.stereo48k_wav_isMono16k` (instrumented; generated WAV). Compressed formats rely on the platform decoders and are tested manually.
4. **Save before anything was spoken, or after Cancel:** Save stays disabled until a complete or partial output exists. Covered by `SpeakViewModelTest.save_disabledUntilAudio`.
5. **A missing AudioSeal pack:** Speak shows the missing pack instead of speaking unwatermarked audio. Covered by `SpeakViewModelTest.missingAudioSeal_blocksSpeak` (through `missingPacks`).

---

### Task 5.1: Watermarker and detector (`:safety`)

**Files:**
- Create: `safety/src/main/kotlin/com/voicetwin/safety/Watermark.kt`, holding:
  - `interface WatermarkModel`;
  - `class Watermarker`;
  - `class WatermarkDetector`;
  - `data class WatermarkResult`;
  - `object AppId`.
- Create: `safety/src/main/kotlin/com/voicetwin/safety/OrtWatermarkModel.kt`.
- Modify: `safety/build.gradle.kts`: add `:core:audio`, `:core:native`, `:engine:api`, and androidTest deps.
- Modify: `tools/push_test_models.py`: add the `audioseal` pack.
- Test: `safety/src/test/.../WatermarkerTest.kt` (JVM, fake model) and `safety/src/androidTest/.../WatermarkRoundTripTest.kt` (real model).

**Interfaces (Produces):**
- `object AppId { const val VALUE = 0xA5C3; fun bits(): LongArray; fun valueOf(bits: IntArray): Int }`.
- `interface WatermarkModel : AutoCloseable { fun residual(audio16k: FloatArray, message: LongArray): FloatArray; fun detect(audio16k: FloatArray): Pair<FloatArray /*prob T*/, Array<FloatArray> /*16 × T*/> }`. Input length is a multiple of 320.
- `class Watermarker(private val model: () -> WatermarkModel) { fun apply(chunk24k: FloatArray): FloatArray }`.
- `data class WatermarkResult(val probability: Float, val message: Int) { val isVoiceTwin: Boolean get() = probability > 0.5f && message == AppId.VALUE }`.
- `class WatermarkDetector(private val model: () -> WatermarkModel) { fun detect(samples: FloatArray, sampleRate: Int): WatermarkResult }`.
- `class OrtWatermarkModel(generatorPath: String, detectorPath: String, factory: OrtSessionFactory) : WatermarkModel`. CPU provider; the sessions are created lazily.

- [ ] **Step 1: Write failing JVM tests** (`WatermarkerTest`, with a fake model whose residual is a constant 0.01 and whose detect returns prob 0.9 and the AppId bits as ±1):
  - `appIdBits_msbFirst`: bits of 0xA5C3 = `1010010111000011`; `valueOf` round-trips.
  - `apply_addsResidual_sameLength`.
  - `shortChunk_sameLength`: 100 samples at 24 kHz.
  - `clipsToUnitRange`: an input of 0.999 stays ≤ 1.
  - `model_receivesMultipleOf320`.
  - `detect_decodesAppId_andProbability`.
  - `detect_wrongBits_isNotVoiceTwin`.
  - `detect_resamplesFrom48k`: the fake records the input length, which is ≈ T·16/48, padded.
- [ ] **Step 2:** Run `./gradlew :safety:testDebugUnitTest`. Expected: FAIL.
- [ ] **Step 3:** Implement. `OrtWatermarkModel` uses the input names `audio` and `message`, and the outputs in index order (residual) and (prob, bits).
- [ ] **Step 4:** Run the JVM tests. Expected: PASS.
- [ ] **Step 5: Instrumented `WatermarkRoundTripTest`** (assume the `audioseal` pack exists under `/data/local/tmp/voicetwin`):
  - `test/en.wav` is resampled to 24 kHz, then watermarked.
  - `watermarked_detected`: p > 0.9 and message == AppId.
  - `afterPcm16_detected`: the WAV is written and read back first.
  - `clean_notDetected`: p < 0.5.
  - `residualIsQuiet`: SNR > 20 dB.
  Push with `push_test_models.py`, then run `./gradlew :safety:connectedDebugAndroidTest`. Expected: PASS.
- [ ] **Step 6:** Commit `feat(p5): audioseal watermarker and detector`.

### Task 5.2: Watermark in the synthesis pipeline, WAV comment, save and share

**Files:**
- Modify: `core/audio/.../Wav.kt`: `write(file, samples, sr, comment: String? = null)` writes `LIST` `INFO` `ICMT` (NUL-terminated, even-padded); `read` skips it (already skips unknown chunks).
- Create: `app/.../speak/OutputStore.kt`: `interface OutputStore { suspend fun save(samples: FloatArray, sampleRate: Int): Uri }` with a MediaStore implementation.
- Modify: `Synthesizer.kt`:
  - `RealSynthesizer` gets `Watermarker`; `missingPacks` adds `audioseal`;
  - the chunk flow is `map { watermarker.apply(it) }` and records chunks;
  - adds `fun lastOutput(): FloatArray?`.
- Modify: `SpeakViewModel.kt` / `SpeakScreen.kt`:
  - `save()` gives `Idle(message = "Saved to Music/VoiceTwin")`;
  - `share()` emits a one-shot share URI event;
  - buttons tagged `save` and `share`, enabled when `canSave`.
- Modify: `EngineModule.kt`: provides `Watermarker` and `WatermarkDetector` with a lazily created `OrtWatermarkModel` from `PackPaths`.
- Modify: `AndroidManifest.xml`: `WRITE_EXTERNAL_STORAGE` with maxSdkVersion 28.
- Test: `core/audio/src/test/.../WavTest.kt` (comment chunk), `SpeakViewModelTest` (save/share/missing audioseal), `SpeakPipelineRealTest` (output is watermarked: detector p > 0.9 on `lastOutput()`), `app/src/androidTest/.../OutputStoreTest.kt` (MediaStore insert, read back, comment present, then delete).

- [ ] **Step 1: Write failing tests.**
  - `WavTest.comment_writesListInfoIcmt_andReadSkipsIt`.
  - `SpeakViewModelTest`:
    - `save_disabledUntilAudio`;
    - `save_writesAndShowsMessage`;
    - `share_emitsUri`;
    - `missingAudioSeal_blocksSpeak`.
  - `SpeakPipelineRealTest.output_isWatermarked`.
  - `OutputStoreTest.save_insertsNamedWavWithComment`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run `./gradlew :core:audio:testDebugUnitTest :app:testDebugUnitTest`, then `:app:connectedDebugAndroidTest`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(p5): watermarked output, save and share`.

### Task 5.3: Detector screen

**Files:**
- Create: `core/audio/.../AudioDecoder.kt`: `class AudioDecoder @Inject constructor(@ApplicationContext ctx) { suspend fun decode(uri: Uri, maxSeconds: Int = 120): Pcm }`. It produces mono float (channel average) at the source rate, via MediaExtractor and MediaCodec, handling PCM16 and PCM float output.
- Create: `app/.../detector/DetectorViewModel.kt` and `DetectorScreen.kt`.
  - **States:** `Idle`, `Checking`, `Result(p, message, isVoiceTwin)`, `Failed(msg)`, `MissingModels`.
  - **Flow:** the OpenDocument picker (`audio/*`) feeds decode, then `WatermarkDetector`.
  - **Copy:**
    - "AI-generated (VoiceTwin) likely";
    - "No VoiceTwin watermark found";
    - "Watermark probability X %".
- Modify: `VoiceTwinNavHost.kt`: route `DETECTOR`, with an Onboarding button "Check a recording".
- Test: `core/audio/src/androidTest/.../AudioDecoderTest.kt`, `app/src/test/.../DetectorViewModelTest.kt`, `app/src/androidTest/.../DetectorScreenTest.kt`.

- [ ] **Step 1: Write failing tests.**
  - `AudioDecoderTest`:
    - `stereo48k_wav_isMono16k`: decode a generated stereo 48 kHz WAV via `Uri.fromFile`, giving mono at 48 kHz with the right length;
    - `mono24k_roundTrip`.
  - `DetectorViewModelTest` (fake decoder and detector):
    - `voiceTwinFile_showsLikely`;
    - `cleanFile_showsNotFound`;
    - `decodeError_showsFailed`;
    - `missingPack_showsMissing`.
  - `DetectorScreenTest`: the result copy and tags `pick`, `result`, `probability`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `feat(p5): detector screen`.

### Task 5.4: P5 wrap-up

- [ ] **Step 1:** Run `./gradlew test connectedDebugAndroidTest assembleRelease` on the emulator. Everything passes. Acceptance: `WatermarkRoundTripTest` p > 0.9.
- [ ] **Step 2:** Report, then write the P6 plan.
