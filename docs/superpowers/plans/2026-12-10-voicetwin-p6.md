# VoiceTwin P6 Implementation Plan: IndicF5 "High quality" Hindi engine

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** a second Hindi engine, IndicF5 (337M-param F5-TTS v0 DiT). It is exported on the PC from the user's gated download, imported as a pack, and selectable on the Speak screen as "High quality (slow)".

**Architecture:**
- **PC side (`/tools`):**
  - An own PyTorch re-implementation of the IndicF5 DiT, written after reading the repo's `f5_tts/model/{backbones/dit.py,modules.py,cfm.py}` (third-party code is read, never run).
  - It loads `model.safetensors` and exports two ONNX graphs:
    - **`indicf5_mel.onnx`:** 24 kHz audio → log-mel.
    - **`indicf5_step.onnx`:** one CFG-batched velocity evaluation, quantised to int8 weight-only MatMul.
  - A numpy reference pipeline produces test vectors and quality numbers.
- **Phone side (`:engine:indicf5`):**
  - Kotlin holds the Euler loop and the sway schedule (so the step count is a runtime parameter, not baked into the graphs).
  - It decodes through the **existing `vocos-24k` pack**: IndicF5 loads the stock `charactr/vocos-mel-24khz`, which sherpa's `vocos_24khz.onnx` was converted from. That graph returns `mag`, `cos` and `sin`, so a Kotlin ISTFT finishes the job.
  - Output goes through the P5 watermark pipeline unchanged.

**Tech Stack:** PyTorch 2.10 CPU (export only), onnx 1.23, onnxruntime 1.32 (quantisation and Android), Kotlin.

**Spec:** `docs/superpowers/specs/2026-12-10-voicetwin-design.md`: §4 (IndicF5 facts), §8.4 presets, §9 tokenizers, §10 IndicF5 engine, §11 P6.

## Global Constraints

- **Gated weights:** IndicF5 weights are never committed or redistributed. They are fetched only with the user's cached `hf auth login` (`tools/fetch.py indicf5-hf`, pinned `fb652a96…`). The exported pack is imported on the phone (`importOnly: true`, `gated: true`).
- **Licence:** "MIT on the card, possibly derived from CC-BY-NC F5-TTS base weights". The pack is marked `nonCommercial: true` (cautious reading).
- **Mel:**
  - 24 kHz, n_fft 1024, win 1024, hop 256, 100 mels;
  - HTK mel scale, no filter normalisation, f 0…12 kHz;
  - power 1 (magnitude), periodic Hann window, `center=True` with reflect padding;
  - `ln(max(x, 1e-5))`;
  - frames = `N/256 + 1`.
- **Text (from `utils_infer.py` + `convert_char_to_pinyin`, jieba behaviour for non-Han scripts):**
  - `ref_text` is trimmed, then gets `". "` appended unless it ends with `". "`; or `" "` if it ends with `"."`.
  - Then a space is appended if its last char is 1 UTF-8 byte.
  - The model text is `ref_text + gen_text`, with `;`→`,` and curly quotes → straight quotes.
  - Then one token per code point, except that a maximal run of `[A-Za-z0-9+#&._%-]` longer than 1 char gets a `" "` inserted before it unless the previous token is one of `" :'\""`.
  - id = index in `checkpoints/vocab.txt` (line order; unknown → 0). The graph pads with −1 and adds 1 internally.
- **Duration:**
  - `refFrames = N / 256` (N = reference samples at 24 kHz);
  - `total = refFrames + (refFrames / bytes(ref_text) * bytes(gen_text) / speed).toInt()` (UTF-8 byte lengths);
  - `condLen = max(N/256 + 1, tokenCount)`;
  - `total = min(max(total, condLen + 1), 4096)`.
- **Sampling:**
  - `x0 ~ N(0,1)` of shape (total, 100); `t_k = k/steps`, then `t ← t + (−1)·(cos(π/2·t) − 1 + t)`;
  - Euler: `x ← x + (t_{k+1} − t_k)·v(x, t_k)`;
  - `v = pred + (pred − null)·2.0`, where `null` has the audio cond and the text zeroed;
  - finally the first `condLen` frames are replaced by the cond mel, and frames `refFrames..total` are decoded.
- **RMS:**
  - The reference is scaled to RMS 0.1 if its RMS is below 0.1.
  - The output is scaled by `rms/0.1` in that case.
  - The reference is clipped to ≤ 15 s (VoiceTwin prompts are already 3–6 s).
- **Steps:**
  - Presets on the "High quality" engine: 8 / 16 / 32. The default is 16 (§8.4).
  - The slider allows 4–32 (`SynthParams` already enforces it).
- **Parity:**
  - Mel graph vs a `torch.stft` reference: max abs < 1e-3 (spec §10).
  - Kotlin ISTFT vs `torch.istft`: < 1e-4.
  - Kotlin tokenizer and duration vs Python vectors: exact.

## Review Focus

1. **Latin words inside Hindi text** (the P4 router keeps them in Latin): IndicF5's vocab may lack Latin letters, so they become id 0 (space). Covered by `IndicF5TokenizerTest.latinRun_getsLeadingSpace_andUnknownIsZero`.
2. **A very long sentence beyond 4096 frames:** the duration clamps and nothing crashes. Covered by `IndicF5TokenizerTest.duration_clampsTo4096`.
3. **A reference quieter than RMS 0.1** (a phone recording): it is boosted and the output rescaled. Covered by `IndicF5EngineTest.quietReference_isBoosted_andOutputRescaled`.
4. **Cancel mid-loop:** generation stops within one step and sessions stay usable. Covered by `IndicF5EngineTest.cancel_stopsBetweenSteps`.
5. **The pack is installed but `vocos-24k` is missing**, or the reverse: `missing()` lists both. Covered by `IndicF5EngineTest.missing_listsBothPacks`.

---

### Task 6.1: Export tooling and desktop reference

**Files:**
- Create: `tools/indicf5_model.py`: the own DiT re-implementation plus `load_indicf5(safetensors) -> DiT` with the key remap (strip `ema_model.`/`_orig_mod.`/`transformer.`; drop `vocoder.*`, `mel_spec.*`, the `initted`/`step` counters).
- Create: `tools/export_indicf5.py`: writes `tools/.cache/models/indicf5-hi/{indicf5_mel.onnx, indicf5_step_int8.onnx, vocab.txt}`, then prints SHA-256 and sizes.
- Create: `tools/indicf5_ref.py`: numpy + ORT reference (tokenizer, duration, Euler loop, vocos + `torch.istft`); `--eval` judges CER/similarity with `tools/spike/common.py`.
- Create: `tools/make_indicf5_vectors.py`: writes `text/src/test/resources/indicf5_vectors.json` (tokenizer + duration) and `core/audio/src/test/resources/istft_vectors.json`.
- Create: `tools/requirements-export.txt` (torch 2.10.0 CPU, safetensors).

**Interfaces (Produces):**
- **`indicf5_mel.onnx`:** `audio (1, N) float32` → `mel (1, N/256+1, 100) float32`.
- **`indicf5_step.onnx`:**
  - inputs `x (1,T,100) f32`, `cond (1,T,100) f32`, `text (1,T) int64` (vocab ids, −1 padded), `t (1) f32`;
  - output `v (1,T,100) f32` (CFG-combined).
- **The pack `indicf5-hi`** holds `indicf5_mel.onnx`, `indicf5_step_int8.onnx` and `vocab.txt`.

- [ ] **Step 1:** Inspect the safetensors key names and shapes, and write the remap. Check that every DiT parameter is loaded (strict) and nothing but the vocoder or mel buffers is left over.
- [ ] **Step 2:** Mel parity: the graph vs `torch.stft` + HTK filterbank reference on FLEURS `hi_1`. Expected: max abs < 1e-3.
- [ ] **Step 3:** Step-graph parity: fp32 ONNX vs the PyTorch module on random input (max abs < 1e-3); int8 vs fp32 relative error reported.
- [ ] **Step 4:** Check that the vocoder is the stock one: IndicF5 `vocoder.*` tensors equal `vocos_24khz.onnx` initialisers (allclose), or record the difference.
- [ ] **Step 5:** Run `indicf5_ref.py --eval` on FLEURS `hi_1` (crop 4–6 s) with 5 Hindi sentences at 16 steps. Report CER, similarity and RTF for fp32 and int8. Go/no-go: CER ≤ 0.15.
- [ ] **Step 6:** Commit `feat(p6): indicf5 export tooling` (tools only; no weights).

### Task 6.2: Tokenizer, duration and ISTFT (JVM)

**Files:**
- Create: `text/src/main/kotlin/com/voicetwin/text/IndicF5Tokenizer.kt`.
- Create: `core/audio/src/main/kotlin/com/voicetwin/audio/Istft.kt`.
- Test: `text/src/test/.../IndicF5TokenizerTest.kt`, `core/audio/src/test/.../IstftTest.kt`.

**Interfaces (Produces):**
- `class IndicF5Tokenizer(vocab: Map<String, Int>)` with:
  - `fun normalizeRef(refText: String): String`;
  - `fun ids(refText: String, genText: String): LongArray` (uses the normalised ref);
  - `companion fun load(file: File)`;
  - `companion fun duration(refSamples: Int, refText: String, genText: String, speed: Float, tokenCount: Int): Int` (refText already normalised).
- `object Istft { fun vocos(mag: FloatArray, cos: FloatArray, sin: FloatArray, frames: Int): FloatArray }`: n_fft 1024, hop 256, `[bin][frame]` layout as returned by the graph, output length `256·(frames−1)`.

- [ ] **Step 1:** Write the failing tests: vectors from Python (exact ids and durations), plus `latinRun_getsLeadingSpace_andUnknownIsZero`, `duration_clampsTo4096`, `normalizeRef_cases`, `istft_matchesTorch` (< 1e-4) and `istft_length`.
- [ ] **Step 2:** Run and watch them fail. **Step 3:** Implement. **Step 4:** Run; they pass.
- [ ] **Step 5:** Commit `feat(p6): indicf5 tokenizer and vocos istft`.

### Task 6.3: `:engine:indicf5`

**Files:**
- Create: the module `engine/indicf5` (android library; deps `:engine:api`, `:core:audio`, `:core:native`, `:text`), with `IndicF5Engine.kt` and `OrtIndicF5Backend.kt`.
- Modify: `settings.gradle.kts`, `tools/push_test_models.py` (adds `indicf5-hi` from `tools/.cache/models/indicf5-hi`).
- Test: `engine/indicf5/src/test/.../IndicF5EngineTest.kt` (fake backend), `src/androidTest/.../IndicF5RealTest.kt`.

**Interfaces (Produces):**
- `interface IndicF5Backend`:
  - `fun mel(audio24k: FloatArray): Array<FloatArray>` (frames × 100);
  - `fun velocity(x: FloatArray, cond: FloatArray, text: LongArray, frames: Int, t: Float): FloatArray` (flattened frames × 100);
  - `fun vocode(mel: FloatArray, frames: Int): FloatArray` (24 kHz);
  - `fun release()`.
- `class IndicF5Engine(paths: PackPaths, backendFactory: (PackPaths) -> IndicF5Backend = ::OrtIndicF5Backend, readRef, compute, random: java.util.Random = Random())`:
  - implements `VoiceCloneEngine`; `id = "indicf5-hi"`, languages {HI}, sampleRate 24000;
  - `fun missing(): List<String>` (`indicf5-hi`, `vocos-24k`).
- `companion fun schedule(steps: Int): FloatArray` (sway, coefficient −1).

- [ ] **Step 1: Write failing JVM tests** (fake backend that records calls):
  - `schedule_matchesSway` (vs Python values);
  - `velocityCalledStepsTimes_withScheduleTimes`;
  - `condFramesKept_andDecodeSkipsRefFrames`;
  - `quietReference_isBoosted_andOutputRescaled`;
  - `cancel_stopsBetweenSteps`;
  - `missing_listsBothPacks`;
  - `oneChunkPerSentence`.
- [ ] **Step 2:** Run and watch them fail. **Step 3:** Implement. Use the CPU EP for the step graph (int8 MatMul); a preallocated x buffer; check `currentCoroutineContext().ensureActive()` between steps.
- [ ] **Step 4: Instrumented `IndicF5RealTest`** (skipped unless the packs are pushed):
  - the FLEURS `hi` prompt cropped to 5 s;
  - "नमस्ते, आप कैसे हैं?" at 8 steps;
  - transcribe it with the existing Omnilingual `:asr` on device: CER ≤ 0.25;
  - log RTF.
- [ ] **Step 5:** Commit `feat(p6): indicf5 engine`.

### Task 6.4: App integration: "High quality (slow)"

**Files:**
- Modify: `core/models/src/main/resources/manifest.json` (`indicf5-hi`: importOnly, gated, nonCommercial, files with the hashes from 6.1), `app/.../speak/Synthesizer.kt` (`LiveEngines(en, hi, hiHq: VoiceCloneEngine?)`, `forLang(lang, highQuality)`), `EngineModule.kt` (host factory adds `indicf5-hi`), `SpeakViewModel.kt` (`highQuality: Boolean`, used only when the plan contains HI; default steps 16 for HQ), `SpeakScreen.kt` (switch tagged `hq`, with copy "High quality Hindi (slow)"), and `tools/make_pack.py` (works as is via the manifest).
- Test: `SpeakViewModelTest` (`hq_routesHindiToIndicF5_default16`, `hq_missingPack_showsMissing`), `SpeakScreenTest` (`hqSwitch_toggles`), `ModelManifestTest` (the new entry is valid).

- [ ] **Step 1:** Write the failing tests. **Step 2:** Run (FAIL). **Step 3:** Implement. **Step 4:** Run (PASS).
- [ ] **Step 5:** Commit `feat(p6): high quality hindi option`.

### Task 6.5: P6 wrap-up and comparison

- [ ] **Step 1:** Run `./gradlew test connectedDebugAndroidTest assembleRelease` on the emulator. Everything passes.
- [ ] **Step 2:** Write `docs/spikes/2026-12-p6-indicf5.md`: DhVaani vs IndicF5 (desktop CER, similarity and RTF at 8 and 16 steps; emulator RTF), plus the export recipe.
- [ ] **Step 3:** Report.
