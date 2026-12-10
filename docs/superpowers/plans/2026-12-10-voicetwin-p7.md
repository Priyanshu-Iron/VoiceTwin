# VoiceTwin P7 Implementation Plan: Benchmarks, system TTS, README

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:**
- Honest on-device benchmark numbers (cold load, first audio, RTF, peak RSS, speaker similarity) for every engine and preset, exportable as CSV/JSON for the report.
- VoiceTwin as an Android system TTS engine speaking in the user's chosen voice, with the watermark.
- A README covering setup, the pipeline, licences and known limits.

**Architecture:**
- **`:bench`:** a pure-Kotlin runner over `VoiceCloneEngine` with injected clock, RSS reader and speaker embedder, plus a CSV/JSON report writer.
- **App Benchmark screen:** runs it for a chosen voice and shares the files.
- **Shared rendering:** `RealSynthesizer` gets a `render` flow (watermarked chunks without playback). The new `VoiceTwinTtsService` (`TextToSpeechService`) shares that path, so system TTS output is watermarked exactly like Speak.
- **Active voice:** a small `ActiveVoiceStore` (SharedPreferences) records the voice the system engine uses.

**Tech Stack:** Kotlin, Compose, Android `TextToSpeechService`, `/proc/self/status` (VmHWM) and `/proc/self/clear_refs`.

**Spec:** `docs/superpowers/specs/2026-12-10-voicetwin-design.md`: §1 (benchmark goals), §6 (`:bench`), §8.7 benchmark, §8.8 system TTS, §11 P7, §12 performance targets.

## Global Constraints

- **Metrics, per (engine, steps):**
  - **cold load ms:** `engine.unload()` then `load()`.
  - **first audio ms:** from the start of synthesize to the first chunk.
  - **total ms.**
  - **audio s.**
  - **RTF** = total generation s / audio s.
  - **peak RSS MB:** VmHWM after the case. Reset it before the case by writing `5` to `/proc/self/clear_refs`; if the write is refused, report the process peak and set the `rssReset=false` flag.
  - **speaker similarity:** WeSpeaker cosine between the 16 kHz reference and the 16 kHz output.
- **Default cases:**
  - EN ZipVoice at 4 and 8 steps;
  - HI DhVaani at 8 and 16 steps;
  - HI IndicF5 at 8 and 16 steps.
  - An engine whose packs are missing is reported as `skipped` with the missing pack ids.
  - Texts are fixed: EN "The quick brown fox jumps over the lazy dog. It was a sunny day."; HI "आज मौसम बहुत अच्छा है। मेरी ट्रेन सात बजकर तीस मिनट पर निकलेगी।".
- **Export:**
  - `VoiceTwin_bench_<yyyyMMdd_HHmmss>.csv` / `.json`;
  - device fields: `Build.MANUFACTURER`, `MODEL`, `SOC_MODEL` (API 31+), `SUPPORTED_ABIS[0]`, cores, `ActivityManager.MemoryInfo.totalMem`, app version, and whether it is an emulator;
  - shared through the share sheet (FileProvider cache path `bench/`).
- **System TTS:**
  - the service is declared with `android.intent.action.TTS_SERVICE` and `android.speech.tts` meta-data;
  - languages `hin` and `eng` (IN and US); the engine name is "VoiceTwin";
  - it uses the active voice; if there is none, `onSynthesizeText` calls `callback.error(TextToSpeech.ERROR_SERVICE)` (nothing is spoken without a consented voice);
  - output is PCM16 mono 24 kHz, watermarked per sentence;
  - `onStop` cancels within one flow step;
  - the steps are the language defaults (EN 4, HI 8), DhVaani only (no IndicF5 for system TTS: too slow for a system engine).
- **Privacy:** benchmarks and system TTS run offline. Logs carry no text or audio.
- **README:** a licence table generated from `manifest.json` (pack, licence, gated, non-commercial).

## Review Focus

1. **A benchmark started with no voice saved:** the screen offers "Create a voice first" instead of crashing. Covered by `BenchViewModelTest.noVoices_showsCreateFirst`.
2. **Missing packs** for one engine: that case is `skipped` and the others still run. Covered by `BenchRunnerTest.missingPacks_skipped_othersRun`.
3. **Cancelling a long benchmark** (IndicF5): it stops and keeps the finished rows. Covered by `BenchViewModelTest.cancel_keepsCompletedRows`.
4. **A system TTS request when the active voice was deleted:** an error, not a crash or unwatermarked audio. Covered by `TtsRendererTest.deletedActiveVoice_errors`.
5. **A system TTS request in an unsupported language** (e.g. `fra`): `LANG_NOT_SUPPORTED`. Covered by `TtsRendererTest.languageSupport`.

---

### Task 7.1: `:bench` runner and report

**Files:**
- Create: the module `bench` (JVM library; deps `:engine:api`, kotlinx-coroutines, kotlinx-serialization-json).
- Create: `bench/src/main/kotlin/com/voicetwin/bench/Bench.kt`.
- Test: `bench/src/test/kotlin/com/voicetwin/bench/BenchRunnerTest.kt`, `BenchReportTest.kt`.

**Interfaces (Produces):**
- `data class BenchCase(val engineId: String, val lang: Lang, val steps: Int, val text: String)`.
- `data class BenchResult(val case: BenchCase, val status: String /* ok|skipped|failed */, val note: String = "", val coldLoadMs: Long = 0, val firstAudioMs: Long = 0, val totalMs: Long = 0, val audioSec: Double = 0.0, val rtf: Double = 0.0, val peakRssMb: Double = 0.0, val rssReset: Boolean = false, val similarity: Double = Double.NaN)`.
- `interface BenchEnv`:
  - `fun missing(engineId: String): List<String>`;
  - `suspend fun acquireCold(engineId: String): VoiceCloneEngine` (unload all, then load; this is the timed span);
  - `fun release()`;
  - `fun nowNanos(): Long`;
  - `fun resetPeakRss(): Boolean`;
  - `fun peakRssKb(): Long`;
  - `suspend fun similarity(ref: ReferenceClip, out: FloatArray, outRate: Int): Double`.
- `class BenchRunner(env: BenchEnv) { fun run(cases: List<BenchCase>, refs: Map<Lang, ReferenceClip>): Flow<BenchResult> }`. A case is skipped when the voice has no recording in its language.
- `object BenchReport { HEADER; fun csv(device, rows): String; fun json(device, rows): String; fun parse(json): BenchFile }`.
- `object BenchCases { fun defaults(): List<BenchCase> }`.

- [ ] **Step 1: Write failing tests** (fake engine with a fake clock):
  - `measuresColdLoad_firstAudio_rtf`;
  - `missingPacks_skipped_othersRun`;
  - `engineFailure_isFailedRow_andContinues`;
  - `rssResetFlagReported`;
  - `csv_hasHeaderAndOneRowPerResult_andDeviceComment`;
  - `json_roundTrips`;
  - `defaults_coverThreeEnginesTwoPresets`.
- [ ] **Step 2:** Run (FAIL). **Step 3:** Implement. **Step 4:** Run (PASS).
- [ ] **Step 5:** Commit `feat(p7): benchmark runner and report`.

### Task 7.2: Benchmark screen

**Files:**
- Create: `app/.../bench/BenchViewModel.kt`, `BenchScreen.kt`, `AndroidBenchEnv.kt` (proc readers, engines via `LiveEngines` + `EngineHost`, the embedder from `AsrFactory`), `DeviceInfo.kt`.
- Modify: `VoiceTwinNavHost.kt` (route `bench`; Onboarding button "Benchmarks"), `res/xml/shared_files.xml` (`cache-path bench/`).
- Test: `app/src/test/.../BenchViewModelTest.kt`, `app/src/androidTest/.../BenchScreenTest.kt`, `app/src/androidTest/.../BenchRealTest.kt` (EN at 4 steps on the emulator: ok row, RTF > 0, similarity > 0.4).

**Interfaces:** `BenchViewModel(voices: VoiceSource, runner: BenchRunnerFactory, exporter: BenchExporter)`. The UI states are `NoVoices`, `Ready(voices, selected)`, `Running(done, total, rows)`, `Done(rows)`, and `Exported(uri)`, shown as a one-shot share.

- [ ] **Step 1: Write failing tests:**
  - `noVoices_showsCreateFirst`;
  - `run_streamsRows_thenDone`;
  - `cancel_keepsCompletedRows`;
  - `export_emitsShareUris`;
  - screen: `results_tableShowsRtfAndSimilarity`.
- [ ] **Step 2:** Run (FAIL). **Step 3:** Implement. **Step 4:** Run (PASS, including the real emulator benchmark).
- [ ] **Step 5:** Commit `feat(p7): benchmark screen and export`.

### Task 7.3: System TTS service

**Files:**
- Modify: `Synthesizer.kt` (`RealSynthesizer.render(voice, plan, paramsFor, highQuality): Flow<FloatArray>`: watermarked chunks; `speak` uses it).
- Create:
  - `app/.../tts/ActiveVoiceStore.kt`;
  - `app/.../tts/TtsRenderer.kt` (testable core: language support, plan, render, PCM16 chunking at ≤ `maxBufferSize`);
  - `app/.../tts/VoiceTwinTtsService.kt`;
  - `app/.../tts/CheckVoiceDataActivity.kt`;
  - `res/xml/tts_engine.xml`.
- Modify: `AndroidManifest.xml`; `VoicesScreen.kt` ("Use for system TTS" action tagged `tts:<id>`; the active voice is marked).
- Test: `app/src/test/.../TtsRendererTest.kt`, `app/src/androidTest/.../SystemTtsRealTest.kt` (saves a voice from the pushed clips, sets it active, runs `TextToSpeech.synthesizeToFile` with engine `com.voicetwin`, then expects a non-empty WAV that the detector reads as VoiceTwin).

- [ ] **Step 1: Write failing tests:**
  - `languageSupport` (hin/eng available; fra not supported);
  - `noActiveVoice_errors`;
  - `deletedActiveVoice_errors`;
  - `pcm16Chunks_respectMaxBuffer`;
  - `hindiRequest_usesHiDefaults8`.
- [ ] **Step 2:** Run (FAIL). **Step 3:** Implement. **Step 4:** Run (PASS, including the emulator system TTS test).
- [ ] **Step 5:** Commit `feat(p7): system tts engine`.

### Task 7.4: README, licences, polish

**Files:** Create `README.md`, `tools/licence_table.py` (prints the Markdown table from the manifest). Modify the Licenses screen only if it is missing the IndicF5 pack.

- [ ] **Step 1:** Write the README:
  - what VoiceTwin is;
  - module map;
  - setup (JDK 17, SDK, `tools/.venv` + requirements, `hf auth login`, `fetch.py`, `make_pack.py` for DhVaani and IndicF5 with `export_indicf5.py`, `push_test_models.py`);
  - build, run and test commands;
  - privacy and safety (consent, watermark, detector, offline);
  - the licence table;
  - measured numbers so far;
  - phone-pending items.
- [ ] **Step 2:** Run `python -I tools/licence_table.py` to check that it matches the README table.
- [ ] **Step 3:** Commit `docs(p7): readme and licence table`.

### Task 7.5: P7 wrap-up

- [ ] **Step 1:** Run `./gradlew test connectedDebugAndroidTest assembleRelease` on the emulator. Everything passes.
- [ ] **Step 2:** Run the benchmarks on the emulator (all engines) and save the CSV under `docs/bench/emulator-<date>.csv`. Phone numbers stay pending (acceptance: "on the Moto Edge 70 once connected").
- [ ] **Step 3:** Report.
