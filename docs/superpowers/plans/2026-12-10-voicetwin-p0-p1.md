# VoiceTwin P0–P1 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:**
- **P0:** set up the Android toolchain and emulator, and prove on the PC that ZipVoice-EN, DhVaani-HI (through sherpa-onnx) and the AudioSeal round trip work. The result is a written go/no-go.
- **P1:** an Android app skeleton that launches on the emulator, with a ModelManager that downloads (with resume), verifies (SHA-256), imports, deletes and reports disk usage for model packs, and shows their licences.

**Architecture:**
- **P0** is throwaway Python in `tools/spike/`, running against the same sherpa-onnx version (2.0.4) the app will use.
- **P1** is a multi-module Gradle project:
  - A `build-logic` included build holds the shared Android config.
  - `:core:models` is pure logic plus WorkManager.
  - `:core:native` wraps the vendored sherpa-onnx AAR (with ONNX Runtime statically linked) alongside `onnxruntime-android`.
  - `:app` is Compose.

**Tech Stack:**
- P0: Python 3.11, `sherpa-onnx` 2.0.4 (pip), `onnxruntime`, numpy, soundfile, scipy, `huggingface_hub`, `jiwer`.
- P1: Kotlin 2.x, AGP (latest stable), Compose + Material 3, Hilt, kotlinx.serialization, OkHttp + MockWebServer, Apache commons-compress, WorkManager, JUnit4, Robolectric only where needed.

**Spec:**
- `docs/superpowers/specs/2026-12-10-voicetwin-design.md`
- `docs/original-brief.md` (the original brief)

## Global Constraints

- Package / applicationId: `com.voicetwin`. minSdk 26; compileSdk and targetSdk are the latest stable.
- ABIs:
  - Debug: `arm64-v8a`, `x86_64`.
  - Release: `arm64-v8a` only.
- No network calls except the model downloader. No analytics. Never bundle models in the APK; androidTest assets may hold tiny test-only models.
- Model files are verified by SHA-256 and stored under `context.filesDir/models/<packId>/`.
- Never block the main thread. All I/O and inference run in coroutines (`Dispatchers.IO` for I/O, `Dispatchers.Default` for compute) and must be cancellable.
- sherpa-onnx is pinned to **v2.0.4**, using the `sherpa-onnx-static-link-onnxruntime-2.0.4.aar` variant.
- **Third-party files:**
  - Downloaded third-party files (AARs, models, HF repos) go into their own directories (`third_party/`, `tools/.cache/`), which are git-ignored.
  - Only read third-party scripts; never execute them.
  - Run Python on downloaded data with `python -I`.
- **HF token:** never written to the repo, the app, logs or commands. The user runs `hf auth login` in their own terminal, and `huggingface_hub` picks up the cached token.
- **Personal recordings:** the user's voice recordings (`tools/spike/ref/`) are git-ignored.
- **SDK location:** `D:\Android\Sdk`. **JDK:** Temurin 17.
- Every commit message ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

These are the failure modes most likely to bite a user; P1's tests must cover them.

1. **Download interrupted** (app killed, network drop) → the next attempt resumes from the `.part` file. A server that ignores `Range` → restart cleanly from zero. Never install a partial file. *(Task 1.4)*
2. **Low disk or extraction failure halfway** → the staging directory is deleted, the pack state is `Failed(reason)`, and the previous install is untouched. *(Tasks 1.3, 1.4)*
3. **Imported zip is the wrong pack, tampered with, or contains `../` paths (zip-slip)** → rejected with a specific reason, and nothing is written outside staging. *(Task 1.5)*
4. **An installed file is later missing or changed** → "Verify" reports `Corrupt`, and the engines refuse to load it. *(Task 1.6)*
5. **Two downloads of the same pack started** (double tap) → only one runs. *(Task 1.6, unique work)*

---

## Phase P0 — Toolchain and desktop feasibility

### Task 0.1: Android toolchain and emulator

**Files:**
- Create: `.gitignore`
- Create: `docs/dev-setup.md`

- [ ] **Step 1:** Install the JDK: `winget install --id EclipseAdoptium.Temurin.17.JDK -e`. Set `JAVA_HOME` (user scope).
- [ ] **Step 2:** Install the Android command-line tools.
  - Download the latest "Command line tools only" for Windows from developer.android.com/studio and record its SHA-256.
  - Extract to `D:\Android\Sdk\cmdline-tools\latest\`.
  - Set `ANDROID_HOME=D:\Android\Sdk` (user scope), and add `platform-tools` and `emulator` to the user PATH.
- [ ] **Step 3:** Install the SDK packages and accept the licences.
  - Packages: `platform-tools`, `emulator`, `platforms;android-<latest>`, `build-tools;<latest>`, `system-images;android-35;google_apis;x86_64`.
  - Run `sdkmanager --licenses`.
- [ ] **Step 4:** Create the AVD and check acceleration.
  - `avdmanager create avd -n vt_api35 -k "system-images;android-35;google_apis;x86_64" -d pixel_7`
  - `emulator -accel-check` must report usable acceleration (WHPX or AEHD). If it doesn't, stop and ask the user to enable "Windows Hypervisor Platform".
- [ ] **Step 5:** Verify the toolchain.
  - Boot it: `emulator -avd vt_api35 -no-snapshot-save` (in the background).
  - `adb wait-for-device; adb shell getprop sys.boot_completed` → `1`
  - `java -version` → 17.x
- [ ] **Step 6:** Write `docs/dev-setup.md` (the exact commands above) and `.gitignore`.
  - `.gitignore` covers: Android/Gradle defaults, `third_party/`, `tools/.cache/`, `tools/.venv/`, `tools/spike/ref/`, `tools/spike/out/`, `local.properties`.
  - Commit: `chore: dev toolchain setup notes`.

### Task 0.2: Python spike environment and model fetcher

**Files:**
- Create: `tools/requirements.txt`
- Create: `tools/fetch.py`
- Create: `tools/spike/common.py`

**Interfaces:**
- Produces:
  - `tools/fetch.py <packId>...` downloads into `tools/.cache/models/<packId>/` and prints the SHA-256 and size of every file.
  - Pack ids: `zipvoice-en`, `vocos-24k`, `lexicon-en-us`, `whisper-tiny`, `whisper-small`, `silero-vad`, `spk-wespeaker`, `audioseal`, `dhvaani-onnx`, `dhvaani-hf`, `indicf5-hf`.
  - Gated HF repos are pinned to a commit `revision` recorded in `fetch.py`.
- Produces: `tools/spike/common.py`:
  - `load_wav(path) -> (np.ndarray[float32], int)`
  - `save_wav(path, x, sr)`
  - `speaker_sim(a, sr_a, b, sr_b) -> float` (cosine similarity, sherpa `SpeakerEmbeddingExtractor`, wespeaker resnet34)
  - `transcribe(x, sr, lang: "hi"|"en") -> str` (sherpa Whisper: small for hi, tiny for en)
  - `cer(hyp, ref) -> float` (jiwer, after NFC + lowercase + punctuation strip)

Sources: the URLs are in the design doc §7. `lexicon-en-us` is `.../releases/download/tts-models/lexicon-en-us.txt`, and English ZipVoice needs it.

- [ ] **Step 1:** Create a venv at `tools/.venv` with Python 3.11. Pin `sherpa-onnx==2.0.4` in `requirements.txt`; if that exact pip version is missing, pin the closest 2.0.x and note it.
- [ ] **Step 2:** Implement `fetch.py`.
  - It uses `.part` files for resume and extracts `.tar.bz2` with `tarfile` using the `filter="data"` extraction filter.
  - It reads HF repos via `huggingface_hub.snapshot_download(repo_id, revision, local_dir)`, with no token argument (the cached login is used).
- [ ] **Step 3:** Run `python -I tools/fetch.py zipvoice-en vocos-24k lexicon-en-us whisper-tiny whisper-small silero-vad spk-wespeaker audioseal`. Expected: SHA-256 lines for every file, with no errors.
- [ ] **Step 4:** Ask the user to run `hf auth login` in their own terminal. Then run `python -I tools/fetch.py dhvaani-onnx dhvaani-hf`. Expected: files listed. If the request returns 401/403, stop and report it.
- [ ] **Step 5:** Ask the user for two reference takes in their own voice:
  - `tools/spike/ref/hi.wav` and `hi.txt`
  - `en.wav` and `en.txt`

  Each is 6–10 s, mono, ≥16 kHz, with a transcript that exactly matches the audio. Recording them on the phone and copying them over is fine.
- [ ] **Step 6:** Sanity check: `transcribe(hi.wav)` vs `hi.txt` gives CER < 0.3, and the same for English. Commit: `chore(tools): spike env and model fetcher`.

### Task 0.3: Spike — ZipVoice-EN cloning

**Files:**
- Create: `tools/spike/zipvoice_en.py`

Follow the API exactly as `python-api-examples/test-offline-tts-zipvoice-lexicon.py` (sherpa v2.0.4) uses it:
- `OfflineTtsZipvoiceModelConfig(tokens, encoder, decoder, vocoder, lexicon="<model>/lexicon.txt,<lexicon-en-us.txt>")`
- `GenerationConfig(reference_audio, reference_sample_rate, reference_text, num_steps)`

- [ ] **Step 1:** Synthesise 3 fixed English sentences (one ~5 words, one ~15 words, one with a number written out) from `en.wav`, at `num_steps` 4 and 8. Write to `tools/spike/out/en_s{4,8}_{1,2,3}.wav`, and print the RTF using PC timing.
- [ ] **Step 2:** Pass check: for every output, `transcribe(...,"en")` CER < 0.15 and `speaker_sim(out, en.wav)` ≥ 0.5. Record the numbers in the findings draft.

### Task 0.4: Spike — DhVaani through sherpa with pre-tokenized input

**Files:**
- Create: `tools/spike/dhvaani_tokens.py`
- Create: `tools/spike/dhvaani_ort.py`

**Interfaces:**
- Produces: `dhvaani_tokenize(text, tokens_txt) -> list[str]`. It does NFC, then maps each code point to its token symbol (an unknown symbol is dropped and logged), and maps a space to DhVaani's word-separator token as `tokens.txt` defines it.
  - This is the exact behaviour the Kotlin `DhVaaniTokenizer` will copy (design doc §9).
  - Before implementing, read the ONNX repo's `dhvaani_torchfree.py` (read only, do not execute) to copy its text-to-token rules exactly, including spaces and punctuation.

- [ ] **Step 1: The sherpa path.**
  - Use `OfflineTtsZipvoiceModelConfig` with DhVaani's `text_encoder_int8.onnx` / `fm_decoder_int8.onnx` / `tokens.txt` and sherpa's `vocos_24khz.onnx`, with `lexicon=""`.
  - `GenerationConfig.tokens = [dhvaani_tokenize(hi_ref_text), dhvaani_tokenize(sentence)]`.
  - Generate 3 fixed Hindi sentences (one with `।`, one with a number in words, one ~20 words) at steps 8 and 16, into `out/hi_sherpa_s{8,16}_{n}.wav`.
  - If sherpa rejects the model (metadata or graph errors), record the error verbatim, then go on to Step 2.
- [ ] **Step 2: The direct-ORT reference path** (`dhvaani_ort.py`).
  - Re-implement DhVaani inference with `onnxruntime` + numpy by following the logic of `dhvaani_torchfree.py`:
    - text_encoder → Euler flow-matching loop over fm_decoder with its t-schedule and guidance → DhVaani `vocoder_backbone.onnx` + `vocos_head.npz` ISTFT.
  - Write the same sentences to `out/hi_ort_s{8,16}_{n}.wav`.
  - This script is also the prototype for the Kotlin fallback engine.
- [ ] **Step 3: Vocoder equivalence.**
  - Feed one fixed mel (taken from the Step 2 path, before the vocoder) to (a) DhVaani's vocoder and (b) sherpa's `vocos_24khz.onnx`, run with onnxruntime directly.
  - Report the waveform Pearson correlation and the max absolute difference.
- [ ] **Step 4: Measure** CER (`transcribe(...,"hi")` against the sentence), `speaker_sim(out, hi.wav)` and RTF for every output of both paths.
- [ ] **Step 5: Go/no-go.** **GO for DhVaani-via-sherpa** if, for the sherpa path at 8 steps, mean CER < 0.35 and mean similarity ≥ 0.5. Otherwise:
  - If only the ORT path passes → **fallback**: a Kotlin direct-ORT DhVaani engine in P3.
  - If neither passes → stop and report to the user.

### Task 0.5: Spike — AudioSeal round trip and cross-lingual check

**Files:**
- Create: `tools/spike/audioseal_rt.py`
- Create: `tools/spike/crossling.py`

- [ ] **Step 1: Print the real graph inputs and outputs** (names, shapes, dtypes) of the `thapaee/audioseal-onnx` generator and detector, using `onnxruntime`'s `get_inputs()` / `get_outputs()`. Confirm whether the generator outputs a residual or watermarked audio.
- [ ] **Step 2: Embed the watermark.**
  - Take `out/en_s4_1.wav` (24 kHz) and resample it to 16 kHz (`scipy.signal.resample_poly`).
  - Pad the end with zeros to a multiple of 320 samples.
  - Generate the residual with the message = fixed 16 bits `0xA5C3`.
  - Crop the padding, upsample the residual to 24 kHz and add it to the original 24 kHz audio, then clip to [-1, 1].
  - Write `out/wm.wav`.
- [ ] **Step 3: Detect.**
  - Resample `out/wm.wav` to 16 kHz, pad it, and run the detector.
  - Expect mean frame probability ≥ 0.9 and decoded bits == `0xA5C3`.
  - On the non-watermarked `en_s4_1.wav`, expect probability < 0.5.
  - Also report the residual SNR in dB, and the result after re-encoding `wm.wav` as 16-bit PCM.
- [ ] **Step 4: Cross-lingual check** (for the report only):
  - ZipVoice-EN with the `hi.wav` reference and a hand-romanised `hi.txt`.
  - DhVaani (whichever path passed in 0.4) with the `en.wav` reference.
  - Record speaker similarity and CER.

### Task 0.6: P0 findings and commit

**Files:**
- Create: `docs/spikes/2026-12-p0-findings.md`

- [ ] **Step 1:** Write the findings note. It covers:
  - the tool versions;
  - a table per spike (CER, similarity, RTF on PC, step count);
  - the go/no-go decision and which DhVaani path it selects;
  - the AudioSeal graph signatures and residual vs watermarked output;
  - the vocoder-equivalence numbers;
  - surprises.
- [ ] **Step 2:** Commit the spike scripts and the note (not `out/` or `ref/`): `spike(p0): desktop feasibility of ZipVoice, DhVaani, AudioSeal`.
- [ ] **Step 3:** Report to the user: what was built, how to run it, the results and known issues. **Stop** for the go/no-go before P1 if the DhVaani result is not GO.

---

## Phase P1 — Skeleton and ModelManager

### Task 1.1: Gradle multi-module skeleton that launches

**Files:**
- Create: `settings.gradle.kts`
- Create: `build.gradle.kts`
- Create: `gradle/libs.versions.toml`
- Create: Gradle wrapper (generated by `gradle wrapper` from a downloaded Gradle distribution under `tools/.cache/`)
- Create: `build-logic/convention/` plugins:
  - `voicetwin.android.application`
  - `voicetwin.android.library`
  - `voicetwin.jvm.library`
  - `voicetwin.hilt`
- Create the modules:
  - `:app`: `MainActivity`, `VoiceTwinApp` (`@HiltAndroidApp`), a `NavHost` with the destinations `onboarding`, `models`, `licenses`, each a placeholder screen.
  - `:engine:api` (JVM): the types below.
- Test: `engine/api/src/test/kotlin/com/voicetwin/engine/api/ApiTypesTest.kt`

**Interfaces:**
- Produces (in `com.voicetwin.engine.api`, exactly as design doc §6):
  - `enum class Lang { HI, EN }`
  - `data class ReferenceClip(lang: Lang, wavPath: String, text: String)`
  - `data class VoiceProfile(id: String, name: String, refs: Map<Lang, ReferenceClip>, createdAt: Long, consentVerified: Boolean)`
  - `data class SynthParams(numSteps: Int, speed: Float = 1f, guidanceScale: Float? = null)` — `init { require(numSteps in 4..32) }`
  - `interface VoiceCloneEngine { val id: String; val languages: Set<Lang>; val sampleRate: Int; suspend fun load(); fun unload(); fun synthesize(text: String, ref: ReferenceClip, params: SynthParams): Flow<FloatArray> }`
  - `data class Transcript(val text: String, val lang: Lang?)`
  - `interface Transcriber { suspend fun transcribe(samples: FloatArray, sr: Int, lang: Lang?): Transcript }`

- [ ] **Step 1: Write the failing test.** `synthParams_rejectsStepsOutsideRange`: `assertThrows<IllegalArgumentException> { SynthParams(numSteps = 3) }`, the same for 33, and `SynthParams(4)` / `SynthParams(32)` succeed.
- [ ] **Step 2:** Run `./gradlew :engine:api:test` → FAIL (the class doesn't exist yet).
- [ ] **Step 3:** Implement the types, the convention plugins and the app skeleton.
  - In `voicetwin.android.application`:
    - `debug { ndk { abiFilters += listOf("arm64-v8a","x86_64") } }`
    - `release { ndk { abiFilters += "arm64-v8a" } }`
  - Pin every version in `libs.versions.toml` to the latest stable you can verify on Google Maven / Maven Central today.
- [ ] **Step 4: Verify.**
  - `./gradlew :engine:api:test assembleDebug` → PASS / BUILD SUCCESSFUL.
  - `adb install -r app/build/outputs/apk/debug/app-debug.apk; adb shell am start -W -n com.voicetwin/.MainActivity` → `Status: ok`.
  - `unzip -l app-debug.apk | grep lib/` lists nothing yet (no native libs in this task).
- [ ] **Step 5:** Commit: `feat(p1): multi-module skeleton, engine api types`.

### Task 1.2: Vendored sherpa-onnx AAR and ONNX Runtime coexistence

**Files:**
- Create: `tools/fetch_sherpa_aar.py`. It downloads `https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-static-link-onnxruntime-2.0.4.aar` and checks the SHA-256 pinned in the script; on the first run, it computes and pins the value, and the user confirms.
  - It writes a local Maven layout at `third_party/m2/com/k2fsa/sherpa-onnx-static/2.0.4/`, containing `sherpa-onnx-static-2.0.4.aar` plus a minimal `.pom`.
- Modify: `settings.gradle.kts`: add `maven { url = uri("third_party/m2") }` to the dependency repositories.
- Create: `:core:native` module:
  - Depends on `com.k2fsa:sherpa-onnx-static:2.0.4` and `com.microsoft.onnxruntime:onnxruntime-android:<latest>`.
  - `OrtSessionFactory` (provider order NNAPI → XNNPACK → CPU, falling back on session-creation failure).
- Test: `core/native/src/androidTest/kotlin/com/voicetwin/nativelib/CoexistenceTest.kt`
- Test assets:
  - `core/native/src/androidTest/assets/identity.onnx`, generated by `tools/make_identity_onnx.py`.
  - `silero_vad.onnx`, copied from `tools/.cache` (2 MB, test-only).

**Interfaces:**
- Produces: `class OrtSessionFactory @Inject constructor() { fun create(modelPath: String, preferAccel: Boolean = true): OrtSessionHandle }`
- Produces: `data class OrtSessionHandle(val session: OrtSession, val provider: String)`, where `provider` is one of `"nnapi"`, `"xnnpack"`, `"cpu"`.
- Produces: the sherpa Kotlin API classes from the AAR, package `com.k2fsa.sherpa.onnx`. Before use, confirm that `classes.jar` contains `OfflineTts`, `Vad` and `OfflineRecognizer`. If the AAR ships no Kotlin classes, copy `sherpa-onnx/kotlin-api/*.kt` from the v2.0.4 tag into `:core:native` under the same package, as the official TTS example does, and note it.

- [ ] **Step 1: Write the failing instrumented test** `sherpaAndOrt_loadInSameProcess`:
  - Copy the assets into `cacheDir`.
  - Build `Vad(config = VadModelConfig(sileroVadModelConfig = SileroVadModelConfig(model = path), sampleRate = 16000))`, feed 1 s of zeros, and assert `!vad.isSpeechDetected()`.
  - Then call `OrtSessionFactory().create(identityPath)`, run it on `[1f,2f,3f]`, and assert the output equals the input.
  - Both must run in one test, in one process.
- [ ] **Step 2:** Run `./gradlew :core:native:connectedDebugAndroidTest` on `vt_api35` → FAIL (classes are missing).
- [ ] **Step 3:** Implement the fetch script, the local Maven setup and `OrtSessionFactory`.
  - If packaging fails on a duplicate `libonnxruntime.so`, try `packaging { jniLibs { pickFirsts += "**/libonnxruntime.so" } }` and confirm the test still passes.
  - Record whichever approach worked in `docs/dev-setup.md`.
- [ ] **Step 4:** Run the test → PASS on the x86_64 emulator. Check that `unzip -l app-debug.apk` shows sherpa and ORT `.so` files for both `arm64-v8a` and `x86_64`.
- [ ] **Step 5:** Commit: `feat(p1): vendored sherpa-onnx 2.0.4 AAR + ORT coexistence`.

### Task 1.3: Manifest model, checksum and atomic install

**Files:**
- Create: `core/models/src/main/kotlin/com/voicetwin/models/Manifest.kt`
- Create: `.../Sha256.kt`
- Create: `.../PackInstaller.kt`
- Create: `core/models/src/main/resources/manifest.json`
- Test: `core/models/src/test/kotlin/com/voicetwin/models/ManifestTest.kt`
- Test: `.../PackInstallerTest.kt`

**Interfaces:**
- Produces (kotlinx.serialization):
  - `data class Manifest(val version: Int, val packs: List<PackEntry>)`
  - `data class PackEntry(val id: String, val engine: String, val title: String, val license: String, val licenseUrl: String, val nonCommercial: Boolean, val gated: Boolean, val importOnly: Boolean, val downloads: List<Download>, val files: List<PackFile>)`
  - `data class Download(val url: String, val sha256: String, val size: Long, val archive: Archive /* NONE, TAR_BZ2, ZIP */)`
  - `data class PackFile(val path: String, val sha256: String, val size: Long)`. `files` lists exactly what is kept after extraction; anything else in an archive is discarded.
- Produces:
  - `object Sha256 { fun of(file: File): String }`, lowercase hex, streamed in 1 MiB chunks.
  - `class PackInstaller(modelsRoot: File) { fun install(entry: PackEntry, staging: File): InstallResult }`
  - `sealed interface InstallResult { data class Ok(val dir: File, val bytes: Long); data class Failed(val reason: FailReason, val detail: String) }`
  - `enum class FailReason { CHECKSUM, MISSING_FILE, UNSAFE_PATH, IO, NO_SPACE, WRONG_PACK }`
  - `fun Manifest.Companion.load(): Manifest`, which reads the bundled resource.

- [ ] **Step 1: Write the failing tests.**
  - `manifest_parsesBundledResource_andIdsUnique`
  - `install_movesVerifiedFilesAtomically`: staging holds the correct files → `Ok`, `modelsRoot/<id>/` contains exactly `files`, and the staging directory is gone.
  - `install_wrongHash_failsAndKeepsPreviousInstall`: a previous good install exists, the new staging has one bad byte → `Failed(CHECKSUM)`, and the old directory is unchanged byte for byte.
  - `install_missingFile_fails`
- [ ] **Step 2:** Run `./gradlew :core:models:test` → FAIL.
- [ ] **Step 3: Implement.**
  - Verify every file in staging.
  - Rename staging to `<id>.new`, rename the existing `<id>` to `<id>.old`, rename `<id>.new` to `<id>`, then delete `<id>.old`.
  - On startup, a leftover `.new` or `.old` directory is cleaned up.
  - `manifest.json` starts with the public packs from design doc §7, using the SHA-256 values printed by `tools/fetch.py` in Task 0.2. Gated packs get `importOnly=true`, with file hashes from the pinned HF revision.
- [ ] **Step 4:** Run the tests → PASS.
- [ ] **Step 5:** Commit: `feat(models): manifest, sha256 verification, atomic install`.

### Task 1.4: Resumable downloader and archive extraction

**Files:**
- Create: `core/models/src/main/kotlin/com/voicetwin/models/HttpDownloader.kt`
- Create: `.../ArchiveExtractor.kt`
- Test: `HttpDownloaderTest.kt` (MockWebServer)
- Test: `ArchiveExtractorTest.kt`

**Interfaces:**
- Produces: `class HttpDownloader(client: OkHttpClient) { suspend fun download(d: Download, dest: File, onProgress: (Long, Long) -> Unit): DownloadResult }`
  - It writes to `dest.part` and resumes with `Range: bytes=<partLen>-`.
  - A 206 response is appended. A 200 response truncates and restarts.
  - It checks the SHA-256 at the end, then renames `.part` to `dest`. A checksum mismatch deletes `.part`.
  - Before starting, it checks `usableSpace` against `size - partLen + 64 MiB` and returns `Failed(NO_SPACE)` if there isn't enough.
- Produces: `object ArchiveExtractor { fun extract(archive: File, type: Archive, into: File, keep: Set<String>) }`
  - It uses commons-compress.
  - It rejects any entry whose normalised path escapes `into` by throwing `UnsafePathException`.
  - Entries not in `keep` are skipped.

- [ ] **Step 1: Write the failing tests.**
  - `resumes_fromPartialFile_with206`: the server honours Range. The `.part` file holds the first 40%. The request has the `Range` header, and the final hash matches.
  - `restarts_whenServerIgnoresRange`: the server returns 200 with the full body. The result is correct, and the file is not doubled.
  - `checksumMismatch_deletesPart_andFails`
  - `cancellation_keepsPart_forLaterResume`: cancel the coroutine mid-body. The `.part` file exists and is smaller than the full size.
  - `noSpace_failsBeforeRequest`: inject a `spaceProvider` returning 1 byte → `Failed(NO_SPACE)`, and the server records 0 requests.
  - `extract_tarBz2_keepsOnlyListed`
  - `extract_rejectsZipSlip`: the entry is `../evil.txt` → `UnsafePathException`, and nothing is written outside `into`.
- [ ] **Step 2:** Run `./gradlew :core:models:test` → FAIL.
- [ ] **Step 3: Implement.** Inject a `spaceProvider: (File) -> Long` (default `File::getUsableSpace`) so the space check can be tested.
- [ ] **Step 4:** Run the tests → PASS.
- [ ] **Step 5:** Commit: `feat(models): resumable downloader, safe archive extraction`.

### Task 1.5: Pack import (for gated packs)

**Files:**
- Create: `core/models/src/main/kotlin/com/voicetwin/models/PackImporter.kt`
- Create: `tools/make_pack.py`
- Test: `PackImporterTest.kt`

**Interfaces:**
- Produces: `class PackImporter(manifest: Manifest, installer: PackInstaller, stagingRoot: File) { suspend fun import(input: () -> InputStream): InstallResult }`
  - The zip must contain `pack.json` `{ "id": "...", "version": N }` at its root, plus the files at the paths given in `PackEntry.files`.
  - An unknown `id` or a non-`importOnly` pack → `Failed(WRONG_PACK)`.
  - It uses the same zip-slip guard as `ArchiveExtractor`, then calls `PackInstaller.install`.
- Produces: `tools/make_pack.py <packId> <srcDir> <out.zip>`, which builds that zip from the files listed in `manifest.json`.

- [ ] **Step 1: Write the failing tests.**
  - `import_validPack_installs`
  - `import_unknownId_rejected`
  - `import_tamperedFile_rejectedChecksum`
  - `import_zipSlipEntry_rejectedUnsafePath`
  - `import_missingPackJson_rejectedWrongPack`

  All tests build their zips in memory, against a test manifest that has one `importOnly` entry.
- [ ] **Step 2:** Run → FAIL. **Step 3:** Implement. **Step 4:** Run → PASS.
- [ ] **Step 5:** Commit: `feat(models): import of gated model packs`.

### Task 1.6: ModelRepository, WorkManager worker and state

**Files:**
- Create: `core/models/src/main/kotlin/com/voicetwin/models/ModelRepository.kt`
- Create: `.../ModelDownloadWorker.kt`
- Create: `.../di/ModelsModule.kt`
- Test: `ModelRepositoryTest.kt` (JVM, fake worker launcher)
- Test: `core/models/src/androidTest/.../DownloadWorkerTest.kt` (`work-testing`, `TestListenableWorkerBuilder`, MockWebServer on the device)

**Interfaces:**
- Produces: `sealed interface PackState`, with these states:
  - `NotInstalled`
  - `Queued`
  - `Downloading(done: Long, total: Long)`
  - `Installing`
  - `Installed(bytes: Long)`
  - `Corrupt(files: List<String>)`
  - `Failed(reason: FailReason, detail: String)`
- Produces: `class ModelRepository` with these members:
  - `val packs: StateFlow<List<Pair<PackEntry, PackState>>>`
  - `fun download(id: String)`: unique work named `download-<id>`, `ExistingWorkPolicy.KEEP`, network-connected constraint.
  - `fun cancel(id: String)`
  - `suspend fun import(uri: Uri): InstallResult`
  - `suspend fun verify(id: String): PackState`
  - `suspend fun delete(id: String)`
  - `fun totalBytes(): Long`
  - `fun pathOf(id: String, file: String): File?`: returns null unless the pack is `Installed`.
- The worker:
  - Downloads every `Download` into `cacheDir/dl/<id>/`.
  - Extracts with `keep = files.map { it.path }.toSet()` and installs.
  - Reports progress with `setProgress`.
  - A cancelled worker keeps its `.part` files.

- [ ] **Step 1: Write the failing tests.**
  - `verify_detectsModifiedFile_asCorrupt`
  - `verify_detectsMissingFile_asCorrupt`
  - `pathOf_returnsNull_unlessInstalled`
  - `download_twice_enqueuesOnce`: the fake launcher records unique work names and policy KEEP.
  - `delete_removesDir_andStateNotInstalled`
  - (instrumented) `worker_downloadsExtractsInstalls_tinyTarBz2`
- [ ] **Step 2:** Run → FAIL. **Step 3:** Implement. **Step 4:** Run the JVM tests and `connectedDebugAndroidTest` → PASS.
- [ ] **Step 5:** Commit: `feat(models): repository, download worker, pack states`.

### Task 1.7: Model setup and Licenses screens

**Files:**
- Create: `app/src/main/kotlin/com/voicetwin/ui/models/ModelsScreen.kt`
- Create: `.../ModelsViewModel.kt`
- Create: `app/src/main/kotlin/com/voicetwin/ui/licenses/LicensesScreen.kt`
- Test: `app/src/androidTest/kotlin/com/voicetwin/ui/ModelsScreenTest.kt` (Compose UI test with a fake repository)

**Interfaces:**
- Consumes: `ModelRepository`.

The screen behaviour:
- **Models screen:** packs grouped by engine (English, Hindi, Speech recognition, Safety). Each row shows the title, size, a state chip and the actions:
  - Download (or Import… for `importOnly`, which launches SAF `OpenDocument` for `application/zip`)
  - Cancel
  - Verify
  - Delete (with a confirm dialog)
- The screen shows a total disk-usage footer.
- **Non-commercial badge:** packs with `nonCommercial` show a "Non-commercial" badge.
- **Licenses screen:** a list of packs with the licence name, URL (opened through an `ACTION_VIEW` intent; no in-app network) and the NC flag.

- [ ] **Step 1: Write the failing UI tests.**
  - `showsNonCommercialBadge_forNcPack`
  - `importOnlyPack_showsImportNotDownload`
  - `downloadingState_showsProgressAndCancel`
  - `delete_requiresConfirmation`
- [ ] **Step 2:** Run → FAIL. **Step 3:** Implement. **Step 4:** Run → PASS.
- [ ] **Step 5: Manual check on the emulator.**
  - Download `silero-vad` (the smallest pack). The state goes Queued → Downloading → Installed.
  - Turn on airplane mode mid-download of `vocos-24k`, then off. It resumes, and the final state is Installed.
  - Verify → Installed. Delete → NotInstalled.
- [ ] **Step 6:** Commit: `feat(p1): model setup and licenses screens`.

### Task 1.8: P1 wrap-up

- [ ] **Step 1:** Run `./gradlew test connectedDebugAndroidTest assembleRelease`. Everything passes, and the release APK has only `lib/arm64-v8a/`.
- [ ] **Step 2:** If the phone is connected, `adb -s <phone> install` the debug APK and repeat the Task 1.7 Step 5 manual check on it. Otherwise note that it's pending.
- [ ] **Step 3:** Report to the user: what was built, how to run it, the test results and known issues. Then write the P2 plan (for P3, this includes the DhVaani path chosen in P0).
