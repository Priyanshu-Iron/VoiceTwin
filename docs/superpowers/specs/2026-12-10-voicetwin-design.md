# VoiceTwin — Design

Date: 2026-12-10 · Status: draft for approval

## 1. Intent

VoiceTwin is an Android app for a **college final-year project**. It clones a person's voice from a short (6–12 s) recording and speaks typed **Hindi, English or Hinglish** in that voice. **All inference runs offline on the phone** after a one-time model download.

The deliverable is a **live demo of English and Hindi cloning on a Moto Edge 70–class phone**, plus a project report. Safety features are a core part of the project, not an add-on: the speaker must read a consent sentence aloud, every output is watermarked (AudioSeal), and the app includes a detector screen.

The original brief is saved verbatim at `docs/original-brief.md`. It remains the reference for anything this document does not override. Where the two conflict, this document wins.

## 2. Goals, non-goals, anti-goals

**Goals**
- Live voice cloning on the phone: English and Hindi, with streaming playback sentence by sentence.
- Consent check, plus a watermark and detector that work end to end.
- Honest, exportable benchmark numbers for the report: cold-load time, time to first audio, RTF (real-time factor: time spent generating ÷ length of audio produced, so below 1 is faster than playback), peak RSS (peak memory use), and speaker similarity.
- A comparison chapter: DhVaani vs IndicF5 for Hindi (speed and similarity).

**Non-goals**
- Commercial release, Play Store publishing, iOS, or any language beyond hi/en.
- Cloud or laptop-assisted inference.
- Training or fine-tuning models.

**Anti-goals** (a failure even if it technically works)
- Any path that clones a voice without the consent sentence being read live.
- Any network call other than model downloads. That means no analytics and no audio upload.
- A demo that freezes: model loading or inference on the main thread, or two large engines in memory at once.

## 3. Target hardware and constraints

- **Target phone:** Moto Edge 70. Snapdragon 7 Gen 4 (1×2.8 GHz Cortex-A720, 4×2.4 GHz A720, 3×1.8 GHz A520), Adreno 722, **8 GB** (India) or 12 GB RAM. We design for 8 GB.
- **Development and testing:** the **Android emulator on Windows** (x86_64), until the phone is connected.
  - **Debug builds** include `arm64-v8a` and `x86_64` native libraries.
  - **Release builds** include `arm64-v8a` only.
  - Performance numbers come only from the real phone. Numbers measured on the emulator are labelled "emulator — not representative".
- **Dev machine:** Windows 11, 40 GB RAM, RTX 3050 6 GB, Python 3.11, git, and 33 GB free on D:. It has no JDK or Android SDK yet; P0 installs them.
- **Gated models:** DhVaani and IndicF5 weights sit behind HuggingFace access gates. The app never redistributes them. They reach the phone through scripts in `/tools`, run on the PC with the user's own HF token, which produce model packs that the app **imports** from local storage. See §7.

## 4. Approaches considered

| | Hindi engine | English engine | Trade-off |
|---|---|---|---|
| **A (chosen)** | **DhVaani-0.5** (IISc ZipVoice fine-tune, 123M params, char tokens, int8 ONNX exists) via sherpa-onnx; **IndicF5** as a slower "High quality" second engine, built last | ZipVoice distill int8 (sherpa-onnx) | One runtime for the live demo; realistic Hindi speed; IndicF5 still provides the custom ODE-loop engineering and a comparison chapter |
| B | IndicF5 only (original spec) | ZipVoice | Most original work, but IndicF5 is 337M params with 2 passes per step × 16–32 steps. A community M1 benchmark implies **minutes per sentence** on the target phone, so the live Hindi demo is at risk |
| C | DhVaani only | ZipVoice | Fastest to build; weaker report (no custom engine, no comparison) |

Also rejected:
- **OmniVoice** as the main engine: the only ONNX versions are community exports (0.6B params plus an 806 MB tokenizer), there is a reported attention-correctness issue, and the licensing is complex. It stays as the flagged P8 experiment.
- **Laptop-assisted inference:** it breaks the offline premise.

The user chose **A**.

## 5. Verified facts this design relies on

These were researched on 2026-12-10; repo paths refer to sherpa-onnx HEAD at v2.0.4.

**sherpa-onnx v2.0.4**
- **Kotlin API** (`sherpa-onnx/kotlin-api/Tts.kt`): `OfflineTtsZipVoiceModelConfig(tokens, encoder, decoder, vocoder, lexicon, featScale=0.1, tShift=0.5, targetRms=0.1, guidanceScale=1.0)`.
- **Generation:** `GenerationConfig(silenceScale, speed, referenceAudio: FloatArray?, referenceSampleRate, referenceText, numSteps=5, extra: Map<String,String>?, tokens: Array<Array<String>>?)` with `OfflineTts.generateWithConfigAndCallback(text, config, callback: (FloatArray)->Int)`. The callback returns 1 to continue and 0 to stop.
  - `extra` accepts `step_progress=1`, `min_words_in_sentence` and `max_words_in_sentence`.
  - Output is 24 kHz.
- **Text front-end:** ZipVoice tokenizes through `lexicon.txt` + `tokens.txt` only (espeak was removed in v2.0.0). Unmatched non-CJK words are **dropped**, so Hindi text cannot go in as plain text. Hindi must be passed as pre-tokenized `GenerationConfig.tokens`.
- **Distribution:**
  - The prebuilt AAR comes from the GitHub release: `sherpa-onnx-2.0.4.aar`, plus `sherpa-onnx-static-link-onnxruntime-2.0.4.aar`.
  - ABIs: arm64-v8a, armeabi-v7a, x86 and x86_64.
  - It is not on Maven Central. The JitPack coordinates are ambiguous.
- **Other features:**
  - Silero VAD: the `Vad` class.
  - Whisper ASR: `OfflineWhisperModelConfig(encoder, decoder, language, task, tailPaddings)` with `modelType="whisper"`. Multilingual packs only (`language="hi"` works).
  - Speaker embeddings: `SpeakerEmbeddingExtractor`.
  - QNN config objects exist (possible NPU use).

**DhVaani-0.5**
- Original weights at `ARTPARK-IISc/DhVaani-0.5`: cc-by-nc-4.0, gated, full (not distilled) ZipVoice fine-tune. 8–16 steps suggested, 24 kHz output.
- ONNX port at `Bbkblo/DhVaani-0.5-ONNX`: `text_encoder_int8.onnx`, `fm_decoder_int8.onnx`, `vocoder_backbone.onnx`, `vocos_head.npz`, `tokens.txt`.
- **Graph inputs and outputs match** what sherpa's ZipVoice loader expects.
- Uses a **character vocabulary** (1,058 Indic characters).
- Reported speed: about 3–4× slower than real time on 2 laptop cores (int8).
- **Unverified** (checked in the P0 spike):
  - sherpa honours `tokens` for ZipVoice.
  - sherpa's mel and feature scaling match DhVaani's.
  - sherpa's `vocos_24khz.onnx` is equivalent to DhVaani's vocoder.

**IndicF5**
- Licence: MIT on the HF card, gated with automatic approval. Possibly derived from F5-TTS base weights, which are CC-BY-NC.
- 11 Indic languages, **no English**.
- One 1.4 GB `model.safetensors` containing the DiT (337M params) and Vocos.
- **Mel:** 24 kHz, n_fft 1024, hop 256, 100 mels, HTK scale, power 1, center reflect padding, natural-log clamp at 1e-5.
- **Text:** per-code-point tokens from `vocab.txt`.
- **Duration:** `ref_frames + ref_frames/len_utf8(ref_text)*len_utf8(gen_text)/speed`.
- **Sampling:** CFG 2.0 (unconditional pass with zeroed cond and filler text), Euler, sway s=-1 schedule, 32 steps by default.
- **Export path:** DakeQQ/F5-TTS-ONNX splits the model into `Preprocess` / `Transformer (one Euler step, CFG batched)` / `Decode`, with the step loop on the host. IndicF5 needs a key remap (strip `_orig_mod.`, drop `vocoder.*`, `--model_series v0`).

**AudioSeal**
- MIT licence for both code and weights.
- 16 kHz. The generator outputs a watermark **residual**. 16-bit message.
- Community ONNX export at `thapaee/audioseal-onnx` (opset 17):
  - Generator: `audio(1,1,T) + message(1,16) int64 → watermark`.
  - Detector: `audio → prob(1,T), bits(1,16,T)`.
  - T must be a multiple of 320.

**ZipVoice official weights:** CC-BY-NC (Emilia), zh/en only. Every TTS model in this app is non-commercial, which is acceptable for academic use and is flagged in the Licenses screen.

## 6. Architecture

**Stack:** Kotlin 2.x, Jetpack Compose and Material 3, MVVM with Hilt, Coroutines/Flow, Room (voice profiles), DataStore (settings), WorkManager (downloads). minSdk 26; targetSdk and compileSdk are the latest stable at setup. Gradle uses a version catalog.

**Modules**

| Module | Responsibility |
|---|---|
| `:app` | Compose UI, navigation, Hilt wiring, Licenses screen |
| `:core:audio` | AudioRecord capture (48 kHz, 16-bit mono), WAV I/O, resampler (48→24 kHz, 48→16 kHz, 24↔16 kHz), RMS normalisation, SNR estimate, clipping check, AudioTrack streaming player |
| `:core:models` | ModelManager: manifest, WorkManager download with resume, **file import for gated packs**, SHA-256 verify, delete, disk usage |
| `:core:native` | sherpa-onnx AAR wrapper, shared ORT session factory (NNAPI/XNNPACK → CPU fallback) |
| `:engine:api` | `VoiceCloneEngine`, `Transcriber`, `VoiceProfile`, `SynthParams`, `Lang` |
| `:engine:zipvoice` | One engine class with two model variants: **ZipVoice-EN** (official distill int8 + lexicon) and **DhVaani-HI** (char tokens passed through `GenerationConfig.tokens`) |
| `:engine:indicf5` | IndicF5 via ONNX Runtime: Kotlin Euler loop over the exported per-step Transformer graph, then Vocos decode |
| `:engine:omnivoice` | P8, feature-flagged; dropped if the export proves unusable |
| `:asr` | sherpa Whisper transcriber plus Silero VAD trimming |
| `:text` | Normalisation, sentence splitting, script segmentation, Hinglish transliteration, tokenizers |
| `:safety` | Consent sentence pool and matcher (CER), AudioSeal embed and detect |
| `:bench` | Benchmark runner and CSV/JSON export (for the report) |

**Interfaces** (from the brief, with the reference made per-language; see §8.3)

```kotlin
enum class Lang { HI, EN }
interface VoiceCloneEngine {
  val id: String; val languages: Set<Lang>; val sampleRate: Int
  suspend fun load(); fun unload()
  fun synthesize(text: String, ref: ReferenceClip, params: SynthParams): Flow<FloatArray> // one chunk per sentence
}
interface Transcriber { suspend fun transcribe(samples: FloatArray, sr: Int, lang: Lang?): Transcript }
data class ReferenceClip(val lang: Lang, val wavPath: String, val text: String)   // 24 kHz mono
data class VoiceProfile(val id: String, val name: String, val refs: Map<Lang, ReferenceClip>,
                        val createdAt: Long, val consentVerified: Boolean)
data class SynthParams(val numSteps: Int /*4..32*/, val speed: Float = 1f, val guidanceScale: Float? = null)
```

- Cancellation of the Flow propagates into the native callback, which returns 0 to stop.
- All loading and inference run on `Dispatchers.Default`. Each engine is single-threaded internally behind a `Mutex`.

**Engine routing**
- Text is split into sentences, then into script segments.
- Devanagari segments go to **DhVaani** by default, or to **IndicF5** when "High quality (slow)" is selected and installed.
- Latin segments go to **ZipVoice-EN**.
- All segments reuse the same voice profile.
- An `EngineHost` keeps **at most one large engine loaded**, swapping on demand and on `onTrimMemory`.
- For mixed sentences, the default is to keep English words inside a Hindi sentence on DhVaani if its vocab covers Latin. Otherwise they are split out to ZipVoice-EN. A/B listening decides; this is left to the builder.

**sherpa + ORT coexistence.** We need both sherpa-onnx (JNI) and `com.microsoft.onnxruntime:onnxruntime-android`. Two copies of `libonnxruntime.so` would clash, so we use **`sherpa-onnx-static-link-onnxruntime-2.0.4.aar`**. This is verified in P1. Fallback: use the regular sherpa AAR and call its bundled ORT for our custom graphs through sherpa's generic API, or pick the first `.so` with `pickFirst`. The AAR is vendored in `third_party/` by a script that downloads it and checks its SHA-256. It is not committed to git.

## 7. Models and delivery

There is one manifest (`models/manifest.json`). Each entry has: `id, engine, url | importOnly, files[{name, size, sha256}], license, nonCommercial, gated`.

| Pack | Source | Approx size | Delivery |
|---|---|---|---|
| ZipVoice distill int8 zh-en | sherpa `tts-models` release | 109 MB | direct download |
| vocos_24khz.onnx | sherpa `vocoder-models` | 54 MB | direct download |
| DhVaani-0.5 int8 | `/tools/make_dhvaani_pack.py` (HF token) | ~130 MB | **import** (gated) |
| IndicF5 DiT int8 + Vocos fp16 | `/tools/export_indicf5.py` (HF token) | ~400–500 MB | **import** (gated) |
| Whisper small (multilingual, int8) for hi | sherpa `asr-models` | ~360 MB int8 files | direct download |
| Whisper tiny for en | sherpa `asr-models` | ~40 MB int8 files | direct download |
| Silero VAD | sherpa `asr-models/silero_vad.onnx` | 2 MB | direct download |
| Speaker embedding (wespeaker resnet34) | sherpa `speaker-recongition-models` | 27 MB | direct download (bench/tests) |
| AudioSeal generator + detector | `thapaee/audioseal-onnx` (MIT) | ~90 MB | direct download |

**Downloads**
- The SHA-256 values in the manifest are computed once by `/tools/hash_models.py` and committed.
- Files are verified, then moved atomically into `filesDir/models/<id>/`.
- **Imports** use the Storage Access Framework to pick a `.zip` pack, which is verified against the manifest and then unpacked.
- Every pack shows its licence in the app. Non-commercial packs carry a badge.
- **DhVaani source** (builder's call): the community ONNX port `Bbkblo/DhVaani-0.5-ONNX` is used first. If P0 shows it is unusable, export from the gated original using ZipVoice's own ONNX export script (`zipvoice.bin.infer_zipvoice_onnx` toolchain) plus our int8 quantisation.
- The speaker-embedding model moves from "bench/tests" to **required**, because it is used for the multi-take speaker check (§8.3).

## 8. Feature flow

These follow the original spec. Only the decisions below are added.

1. **Onboarding:** covers what the app does, fully offline operation, and the consent rules.
2. **Model setup:** shows a pack list, progress, resume, verify, delete and "Import pack…".
3. **Create Voice**
   - The speaker reads a random consent sentence (pool of 50 hi + 50 en), then 2–3 natural sentences, for 6–12 s in total.
   - Recording is captured at 48 kHz and resampled to 24 kHz (engine) and 16 kHz (ASR/VAD).
   - The clip is rejected for any of: clipping (>0.1% of samples at full scale), too quiet (speech RMS < −35 dBFS), SNR < 15 dB (noise floor taken from VAD-silent frames), or speech < 3 s.
   - Silence is trimmed with VAD (keeping 100 ms margins). RMS is normalised to 0.1 (both engines' target).
   - **The consent sentence is the start of the same take, and it is part of the cloning reference** (builder's call). It is one recording, not two, so a different voice can't be swapped in after consent.
   - The clip is transcribed. Consent passes when the CER (character error rate) between the normalised consent sentence and the best-matching window of the normalised ASR transcript is < 0.25. The window is found by a substring alignment over the start of the transcript. Normalisation: NFC, lowercase, strip punctuation, collapse whitespace, and Devanagari nukta folding.
   - The reference text is the full transcript (consent sentence plus natural sentences). The user may edit it, and it must match the audio exactly.
   - **If a profile has more than one take** (for example one per language; see the open question in §14), each take after the first must match the first: its speaker-embedding cosine similarity to the first take must be ≥ 0.5, with the threshold tuned in P2. This makes the speaker-embedding model a required download.
   - The profile is saved in Room. Each take goes to `filesDir/voices/<id>/ref_<lang>_24k.wav`. The raw 48 kHz take and its ASR transcript are kept as an audit trail.
4. **Speak**
   - Pick a profile and enter text. Language is auto-detected per segment.
   - Steps presets: Fast 4 / Balanced 8 / Quality 16. Defaults: English 4; DhVaani 8; IndicF5 16 (the slider allows 4–32).
   - A speed control is included.
   - Playback streams through AudioTrack per sentence, with per-sentence progress and a Cancel button.
5. **Output**
   - **Watermarking happens in the synthesis pipeline, per sentence, before playback** (builder's call). Every sample that leaves the app is watermarked, including live playback and the system TTS service. AudioSeal is small (~15M params, ~90 MB fp32), so it is loaded alongside the active engine and does not count as a "large engine". Its latency is counted in first-audio time.
   - The watermark residual is computed at 16 kHz on a 24→16 kHz copy, upsampled to 24 kHz, and added to the original 24 kHz audio. Adding only the residual preserves the band above 8 kHz.
   - The message is a fixed 16-bit app ID.
   - Output is saved to MediaStore as `VoiceTwin_<timestamp>_AI-generated.wav`, with a `LIST/INFO` chunk: `ICMT=AI-generated voice (VoiceTwin)`.
   - Share is through an Intent.
6. **Detector:** pick any audio file, decode it with MediaExtractor/MediaCodec, resample to 16 kHz, pad to a multiple of 320, and run the detector. It reports the mean frame probability and the decoded bits. The verdict is "AI-generated (VoiceTwin) likely" when p > 0.5 and the bits match the app ID.
7. **Benchmark:** for each engine and preset, it measures cold-load time, first-audio latency, RTF, peak RSS and speaker cosine similarity. Results export as CSV/JSON through share.
8. **System TTS** (`TextToSpeechService`) using the active profile is optional, in P7.

## 9. Text (`:text`)

Unchanged from the original spec:
- Sentence split on `। ? ! .` (and `॥`).
- Numbers, dates, ₹, times and abbreviations are converted to words in the target language.
- Hinglish: Roman-script Hindi words are detected (dictionary plus heuristics) and transliterated ITRANS-style to Devanagari, behind a pluggable `Transliterator` interface.
- ≥100 unit tests.

Added:
- **Tokenizers:** a `DhVaaniTokenizer` (per code point from its `tokens.txt`; unknown characters are logged and dropped) and an `IndicF5Tokenizer` (per code point from `vocab.txt`; unknown → 0, `;`→`,`, `ref_text` forced to end with `". "`). Both are unit-tested against Python reference outputs from `/tools`.

## 10. IndicF5 engine

- **Export:** `/tools/export_indicf5.py` wraps DakeQQ's exporter (pinned commit, key remap for IndicF5, `model_series v0`). It produces `Preprocess`, `Transformer` (one Euler step, CFG batched) and `Decode` graphs.
- **Quantisation:** the Transformer gets int8 weight-only MatMul. The vocoder stays fp16.
- **Kotlin side:** builds token ids and computes the duration with the UTF-8-byte formula. It runs Preprocess once, then loops the Transformer `numSteps` times on host-held tensors (sessions reused, buffers preallocated), then runs Decode, drops the reference frames, and applies the RMS rescale.
- **Steps are baked into the export.** The sway schedule and time table are fixed when the graph is exported, so the presets (8/16/32) are **separate exported graphs** or a time-table input. Choosing between those is left to the builder in P6.
- **Mel parity:** the reference mel is computed inside the Preprocess graph, so no Kotlin STFT is needed for IndicF5. The spec's `/tools/compare_mel.py` parity test (<1e-3) applies to **any Kotlin-side mel/resampler code we do write**, and to Preprocess-graph output vs the PyTorch reference.

## 11. Delivery phases (re-ordered so the demo-critical parts come first)

| Phase | Content | Acceptance |
|---|---|---|
| **P0** | Toolchain install (Temurin JDK 17, Android cmdline-tools, SDK, emulator, x86_64 image); `git init`. **Desktop feasibility spike** in `/tools/spike/` (Python `sherpa-onnx` + onnxruntime): ZipVoice-EN cloning; DhVaani through sherpa with `tokens` vs DhVaani's own runner; vocoder equivalence; AudioSeal round trip | Spike writes WAVs and a short findings note; go/no-go on DhVaani-via-sherpa (fallback: run the DhVaani graphs directly with ORT from Kotlin, sharing the flow-matching loop with IndicF5) |
| P1 | Skeleton, modules, Hilt, ModelManager (download/resume/verify/import/delete), sherpa AAR + ORT coexistence check | App builds and launches on the emulator; checksum and resume unit tests pass |
| P2 | Recording, quality gates, VAD, preprocessing, Whisper ASR, Room profiles | Record → trim → transcribe → save works on the emulator (host mic) |
| P3 | ZipVoice engine: EN + DhVaani-HI variants, EngineHost, streaming AudioTrack playback, cancel | Both languages speak in the cloned voice on the emulator |
| P4 | Text normalisation, sentence/script pipeline, Hinglish, routing | ≥100 text tests pass; mixed text routes correctly |
| P5 | Consent verification, AudioSeal embed, detector screen, MediaStore save/share | Watermark round trip p > 0.9 (instrumented) |
| P6 | IndicF5 export tooling + on-device engine ("High quality") | Hindi output from IndicF5 on the emulator; Preprocess mel parity < 1e-3 |
| P7 | Benchmark screen and export, system TTS service, polish, README with setup + licence table | Benchmarks run on the Moto Edge 70 once connected |
| P8 | OmniVoice (flagged) if a working export exists | Comparison numbers, or a documented no-go |

At the end of each phase: commit, then report what was built, how to run it, test results and known issues.

**Early phone gate** (builder's call): as soon as the phone is connected, even mid-phase, the current build runs a quick on-device timing of ZipVoice-EN and DhVaani-HI. If DhVaani is far off its target, we decide then (fewer steps, a smaller pack or the QNN NPU), not in P7.

**P0 also tests cross-lingual references:**
- ZipVoice-EN with a Hindi reference whose transcript has been romanised.
- DhVaani with an English reference.

The results decide how many takes Create Voice needs (§14).

## 12. Testing

- **Unit (JVM):** text normalisation (≥100 cases), WAV I/O, resampler (against scipy reference vectors), consent matcher, tokenizers (against Python outputs), manifest/checksum, quality gates.
- **Instrumented (emulator now, phone later):**
  - End-to-end synthesis for en and hi.
  - Watermark round trip (detect p > 0.9).
  - Golden audio: fixed seed, with speaker-embedding cosine similarity (reference vs output) > 0.6.
- **Performance targets** (Moto Edge 70 only):
  - ZipVoice-EN: RTF < 1.0 at 4 steps, and first audio < 2 s.
  - DhVaani-HI: first sentence < 6 s (target), with RTF reported.
  - IndicF5: reported honestly.

## 13. Left to the builder

- Visual design of the screens.
- The 100 consent sentences, written to be phonetically varied.
- Exact AGP/Gradle/library versions (latest stable).
- Package name (`com.voicetwin`).
- Handling of English words inside Hindi sentences (A/B test).
- How IndicF5 step presets are exported.
- NPU (QNN) experiments on the phone.
- Optional denoise.

## 13a. Changes after P2 measurement

- **ASR is Omnilingual ASR 300M v2 int8 (CTC, Apache-2.0) for Hindi and English, not Whisper.**
  On FLEURS Hindi its mean CER was 0.07, against 0.35 for Whisper-small int8, which truncates and hallucinates on Devanagari.
  The pack is `asr-omni`. See `docs/spikes/2026-12-asr-hindi-eval.md`.
- **Hindi test audio:** the user's own recordings when present; otherwise Google FLEURS Hindi clips (CC-BY-4.0), local only.

## 14. User decisions (2026-12-10)

- **One recording per language.** Create Voice records two takes in one session:
  - **Hindi take:** the consent sentence plus natural sentences, about 8 s.
  - **English take:** the consent sentence plus natural sentences, about 8 s.

  Both takes are consent-checked. The second must pass the speaker check against the first (§8.3). Engines always use the reference in their own language. The P0 cross-lingual test still runs, but only for the report and possible future simplification.
- **Hardware:** the user owns a Moto Edge 70, so the early phone gate (§11) applies from P0/P3 onward. The emulator remains the day-to-day test target.
- **HuggingFace:** the user has accepted the terms for `ARTPARK-IISc/DhVaani-0.5` and `ai4bharat/IndicF5`. A read token is supplied by the user at run time to the `/tools` scripts only. It is never stored in the repo or the app.
- **Deadline:** not given. Phase order stands. If time runs short, cut in this order: P8 → system TTS → IndicF5 (P6).
