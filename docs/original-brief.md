# VoiceTwin — original brief (as provided by the user, 2026-12-10)

> Kept verbatim for reference. Where it conflicts with
> `docs/superpowers/specs/2026-12-10-voicetwin-design.md`, the design doc wins.

# ROLE
You are a senior Android + on-device ML engineer. Build a production-quality Android app called
"VoiceTwin" that clones a person's voice from a short recording and speaks any typed Hindi or
English text in that voice. ALL inference must run offline on the phone after a one-time model
download. Work in phases, commit after each phase, and do not move on until that phase's
acceptance criteria pass.

# CRITICAL RULES
- Do NOT guess library APIs. Before writing any sherpa-onnx / ONNX Runtime code, clone
  https://github.com/k2-fsa/sherpa-onnx and read the Kotlin API files and Android example apps
  (android/SherpaOnnxTts*, kotlin-api-examples/) for the exact class and field names
  (OfflineTts, OfflineTtsConfig, OfflineTtsZipvoiceModelConfig, GenerationConfig,
  OfflineRecognizer, OfflineWhisperModelConfig, Vad). Use the latest release AAR or build
  the JNI libs from source.
- Never block the main thread. All model loading and inference run in coroutines on
  Dispatchers.Default with cancellation support.
- No network calls except the model downloader. No analytics, no audio upload.
- Every model file is downloaded once, verified by SHA-256, and stored in context.filesDir.
  Never bundle models in the APK.

# TECH STACK
- Kotlin 2.x, Jetpack Compose, Material 3, MVVM + Hilt, Coroutines/Flow, Room (voice profiles),
  DataStore (settings), WorkManager (model downloads).
- minSdk 26, targetSdk latest, ABI filter arm64-v8a only.
- Inference: sherpa-onnx (JNI) for ASR, VAD and ZipVoice; ONNX Runtime Android
  (com.microsoft.onnxruntime:onnxruntime-android) for custom models (IndicF5, AudioSeal).
  Try NNAPI/XNNPACK execution providers with automatic fallback to CPU.

# ARCHITECTURE
Modules:
:app            – UI, navigation, DI
:core:audio     – recording, WAV I/O, resampling, VAD trim, RMS normalization, playback
:core:models    – ModelManager (manifest, download, checksum, delete, disk usage)
:engine:api     – interfaces below
:engine:zipvoice   – English cloning via sherpa-onnx ZipVoice (+ vocos_24khz vocoder)
:engine:indicf5    – Hindi cloning via ONNX Runtime (DiT + Vocos), flow-matching ODE loop in Kotlin
:engine:omnivoice  – EXPERIMENTAL, behind a feature flag (community ONNX export); skip if export unusable
:asr            – offline transcription of the reference clip
:text           – text normalization for Hindi/English/Hinglish
:safety         – consent verification + AudioSeal watermarking

Interfaces:
interface VoiceCloneEngine {
  val id: String; val languages: Set<Lang>; val sampleRate: Int
  suspend fun load(): Unit; fun unload()
  fun synthesize(text: String, ref: VoiceProfile, params: SynthParams): Flow<FloatArray> // per-sentence chunks
}
interface Transcriber { suspend fun transcribe(samples: FloatArray, sr: Int, lang: Lang?): Transcript }
data class VoiceProfile(id, name, lang, refWavPath, refText, createdAt, consentVerified: Boolean)
data class SynthParams(numSteps: Int = 4..32, speed: Float, guidanceScale: Float?)

Engine routing: Hindi/Devanagari text -> IndicF5 (or OmniVoice if enabled and benchmarked better);
English text -> ZipVoice. Mixed sentences are split by script and routed per segment,
re-using the same reference profile.

# MODELS (download manifest JSON with url, size, sha256, license, engine)
1. ZipVoice distill int8 zh-en (sherpa-onnx release "tts-models") + vocos_24khz.onnx
2. IndicF5 DiT + Vocos ONNX (export yourself with a Python script in /tools from ai4bharat/IndicF5,
   then quantize: int8 weight-only MatMul, keep vocoder fp16). The user must supply a
   HuggingFace token because the weights are gated – the app must NOT redistribute them;
   the /tools script produces the files for sideloading/self-hosting.
3. ASR Hindi: whisper-small-hi int8 sherpa-onnx pack (or IndicConformer hi int8);
   ASR English: whisper-tiny or Moonshine int8.
4. Silero VAD (sherpa-onnx).
5. AudioSeal 16-bit generator + detector ONNX (MIT).
Show each model's license in-app. Flag non-commercial licenses (F5/IndicF5-derived fine-tunes,
OmniVoice audio tokenizer) in a Licenses screen.

# FEATURES & FLOW
1. Onboarding: explain what the app does, privacy (fully offline), consent rules.
2. Model setup screen: per-language packs, sizes, progress, resume, verify, delete.
3. Create Voice:
   a. Show a RANDOM consent sentence (from a pool of 50 Hindi + 50 English) that the speaker
      must read live, plus 2-3 natural sentences (target 6–12 s total).
   b. Record with AudioRecord, 16-bit mono, 48 kHz -> resample to 24 kHz (model) and 16 kHz (ASR).
   c. Live level meter; reject clipping, too quiet, too noisy (SNR estimate), or <3 s speech.
   d. VAD-trim silence, normalize RMS, optional denoise.
   e. Transcribe offline; consent passes only if ASR text matches the consent sentence
      (normalized CER < 0.25). Let the user edit the transcript of the reference clip —
      reference text must EXACTLY match the audio.
   f. Save VoiceProfile in Room; reference WAV in filesDir/voices/<id>/.
4. Speak screen: pick profile, text box (Hindi/English/Hinglish), language auto-detect,
   steps slider (Fast 4 / Balanced 8 / Quality 16+), speed. Generate -> streaming playback
   via AudioTrack as each sentence finishes; progress per sentence; cancel button.
5. Output: every generated clip is AudioSeal-watermarked (resample to 16 kHz for the
   generator, add watermark, upsample back) and the share sheet appends an "AI-generated voice"
   label to the file name/metadata. Save to MediaStore as WAV; share via Intent.
6. Detector screen: load any audio file, run AudioSeal detector, show "AI-generated (VoiceTwin)
   likely / not detected".
7. Benchmark screen: per engine, cold-load time, first-audio latency, RTF, peak RSS.
8. Optional: register as Android system TTS engine (TextToSpeechService) using the active profile.

# TEXT NORMALIZATION (:text)
- Sentence splitting for Hindi (।, ?, !) and English.
- Numbers, dates, currency (₹), times, abbreviations -> words in the target language.
- Hinglish: detect Roman-script Hindi words and transliterate to Devanagari
  (rule-based ITRANS-style table + small on-device dictionary; pluggable for an
  IndicXlit ONNX model later). English words inside Hindi sentences stay Latin and are
  routed to the English engine, or kept if the Hindi engine handles them acceptably (A/B test).
- Unit tests with ≥100 cases.

# INDICF5 ENGINE DETAILS
- Port the F5-TTS inference loop: build cond mel from the reference (first R frames),
  init Gaussian noise for R+G frames, text_ids = ref_text + gen_text char tokens,
  Euler/ODE steps calling the DiT ONNX graph per step with sway sampling, then Vocos decode.
  Estimate G from text length ratio vs reference duration * speed.
- Mel/STFT/ISTFT in Kotlin (or a tiny C++ JNI helper using kissfft) — verify numerically
  against the Python reference (/tools/compare_mel.py), tolerance < 1e-3.
- Reuse ONNX sessions; pre-allocate tensors; default numSteps=16 for Hindi, expose slider.

# PERFORMANCE TARGETS (mid-range phone, e.g. Snapdragon 7-series, 8 GB RAM)
- English ZipVoice: RTF < 1.0 at 4 steps, first audio < 2 s.
- Hindi IndicF5: first sentence audio < 6 s; overall RTF reported honestly in Benchmark screen.
- Never more than one large engine loaded at a time; unload on low-memory callbacks.

# TESTING
- Unit: text normalization, WAV I/O, resampler, mel parity, consent matcher.
- Instrumented: end-to-end synth for both languages on a device; watermark round trip
  (generate -> detect probability > 0.9).
- Golden-audio tests: fixed seed outputs compared by speaker-embedding cosine similarity
  (sherpa-onnx speaker embedding model) between reference and output > 0.6.

# DELIVERY PHASES
P1 Project skeleton, DI, ModelManager with checksum downloads.
P2 Recording + VAD + preprocessing + offline ASR + VoiceProfile storage.
P3 ZipVoice English synthesis with streaming playback.
P4 Text normalization + sentence pipeline.
P5 IndicF5 export tooling (/tools, Python) + Hindi engine on device.
P6 Consent verification + AudioSeal watermark + detector screen.
P7 Benchmark screen, system TTS service, polish, README with setup + license table.
P8 (flagged) OmniVoice experimental engine if a working ONNX export exists; compare quality/RTF.

At the end of each phase, print: what was built, how to run it, test results, and known issues.
