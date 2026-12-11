<div align="center">

<img src="docs/screenshots/logo.png" width="140" alt="VoiceTwin orb">

# VoiceTwin

**Your voice in Hindi, English and Hinglish — cloned and spoken entirely on your phone.**

![Platform](https://img.shields.io/badge/platform-Android-3DDC84?logo=android&logoColor=white)
![Min SDK](https://img.shields.io/badge/minSdk-26-informational)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white)
![ONNX Runtime](https://img.shields.io/badge/inference-on--device-005CED?logo=onnx&logoColor=white)
![Offline](https://img.shields.io/badge/network-models%20only-success)
[![Code licence: MIT](https://img.shields.io/badge/code-MIT-blue)](LICENSE)
![Models](https://img.shields.io/badge/models-non--commercial-orange)

<a href="https://github.com/Priyanshu-Iron/VoiceTwin/releases/latest"><img src="https://img.shields.io/github/v/release/Priyanshu-Iron/VoiceTwin?label=Download%20APK&logo=android&logoColor=white&style=for-the-badge&color=3DDC84" alt="Download APK"></a>

[Who it can help](#who-it-can-help) · [Features](#features) · [How it works](#how-it-works) · [Getting started](#getting-started) · [Performance](#performance) · [Privacy & safety](#privacy--safety) · [Licences](#model-licences)

</div>

---

VoiceTwin is an offline Android voice-cloning app. You read a short consent sentence and a few natural sentences in each language (about 8 s per take). From then on, VoiceTwin speaks any text you type in your voice, sentence by sentence.

All inference runs **on the phone**. The network is used only for the one-time model download.

<div align="center">

| Home | My voices | Create voice | Speak | Models |
|:---:|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/home.png" width="160" alt="Home screen"> | <img src="docs/screenshots/voices.png" width="160" alt="My voices"> | <img src="docs/screenshots/create.png" width="160" alt="Create voice, Hindi take"> | <img src="docs/screenshots/speak.png" width="160" alt="Speak screen with a saved clip"> | <img src="docs/screenshots/models.png" width="160" alt="Models screen"> |

<sub>Screenshots from a Moto Edge 70 (Snapdragon 7 Gen 4, 8 GB), the target phone.</sub>

</div>

## Highlights

- 🗣️ **Three ways to speak:** Hindi, English and mixed Hinglish in one sentence, each routed to the right engine.
- 📱 **Fully on-device:** no cloud, no account, no upload of audio or text.
- ✅ **Consent built in:** a voice is created only after the consent sentence is read live, and both takes come from the same speaker.
- 🔏 **Watermarked output:** every generated sample carries an inaudible **AudioSeal** watermark, and the app ships its own detector.
- 🔊 **System-wide TTS:** other Android apps can speak with your cloned voice.

## Who it can help

VoiceTwin is built for people who need **their own voice** in more places, in the languages they actually speak, without handing their voice to a cloud service.

| Use case | How VoiceTwin helps |
|---|---|
| 🩺 **People at risk of losing their voice** | Someone facing throat cancer surgery, ALS/MND, Parkinson's or a stroke can record their voice while they still can. Later, typed text can still be spoken in a voice that sounds like them, in Hindi and English, instead of a generic robot voice. |
| 💬 **Speech impairments (AAC)** | People who can type but find speaking hard can use their cloned voice as a personal **system TTS**, so communication apps and screen readers speak in their voice. |
| 👁️ **Low vision and screen readers** | Set as Android's TTS engine, VoiceTwin lets any app read aloud in a familiar voice, such as a family member's (with their consent), which many older listeners find easier to follow. |
| 👵 **Families across languages** | Messages, reminders or stories in Hindi, English or natural Hinglish, spoken in a parent's or grandparent's voice, for relatives who are more comfortable in one language. |
| 🎓 **Teachers and educators** | Turn written notes into spoken lessons in the teacher's own voice, in both languages, without recording every lesson by hand. |
| 🎬 **Creators and narration** | Draft voice-overs, explainers or podcast intros in your own voice in Hindi and English, then re-record only what needs it. Every output is watermarked and labelled as AI-generated. |
| 📶 **Offline and privacy-sensitive settings** | Everything runs on the phone, so it works without internet after setup, for example in rural areas with poor connectivity, and voice data never leaves the device. |
| 🔬 **Research on responsible voice AI** | A working reference for on-device Indic TTS with consent checks, speaker verification and audio watermarking, measured on a real mid-range phone. |

> [!IMPORTANT]
> VoiceTwin is for cloning **your own voice**, or the voice of someone who has agreed to it. The live consent sentence, the same-speaker check and the watermark exist to make impersonation harder. Using a cloned voice to deceive anyone is not an intended use.

## Features

| Screen | What it does |
|---|---|
| **Set up models** | Downloads the open packs (SHA-256 verified, resumable). Imports the gated packs you build yourself ([see below](#2-models)). Shows sizes and licences. |
| **Create voice** | Records a Hindi take and an English take. Each take goes through quality gates (level, clipping, SNR, speech length), a consent check (ASR vs the shown sentence), and a speaker check between the two takes. A 3–6 s engine prompt is cut automatically. |
| **Speak** | Takes typed Hindi, English or Hinglish, split into sentences and routed to the right engine. Playback streams as each sentence is ready. Has Fast / Balanced / Quality presets, speed, and a **High quality Hindi (slow)** switch (IndicF5). Output can be saved to Music/VoiceTwin or shared; it is watermarked and labelled `AI-generated`. |
| **Check a recording** | Picks any audio file (WAV, M4A/AAC…) and reports whether it carries VoiceTwin's watermark. |
| **Benchmarks** | Runs every engine and preset with one of your voices. Measures cold load, time to first audio, RTF, peak RAM and speaker similarity. Exports CSV and JSON. |
| **System TTS** | On *My voices*, use **Use for system TTS**, then pick VoiceTwin in Android's text-to-speech settings. Other apps can then speak with that voice (Hindi 8 steps, English 4), still watermarked. |

## How it works

```mermaid
flowchart LR
    subgraph Enrol["Create voice"]
        R[Record take] --> Q[Quality gates] --> C[Consent check<br/>Omnilingual ASR] --> S[Speaker check<br/>WeSpeaker] --> P[3–6 s prompt]
    end
    subgraph Speak["Speak"]
        T[Typed text] --> SP[Script detection<br/>+ sentence split]
        SP -->|English| ZV[ZipVoice-EN]
        SP -->|Hindi| DV[DhVaani-HI]
        SP -->|Hindi, high quality| IF[IndicF5]
        ZV & DV & IF --> V[Vocos vocoder] --> W[AudioSeal<br/>watermark] --> O[Stream / save / share]
    end
    P --> ZV & DV & IF
```

### Architecture

| Module | Role |
|---|---|
| `app` | Compose UI, navigation, Hilt wiring, Speak/Detector/Benchmark screens, the `TextToSpeechService` |
| `engine:api` | `VoiceCloneEngine`, `EngineHost` (keeps at most one large engine loaded), shared types |
| `engine:zipvoice` | ZipVoice-EN and DhVaani-HI through sherpa-onnx |
| `engine:indicf5` | IndicF5: our own Kotlin sampler over the exported DiT step graph (ONNX Runtime) |
| `core:native` | ONNX Runtime session factory; sherpa-onnx and onnxruntime coexistence |
| `core:models` | Manifest, downloader (WorkManager), import of packs, verification |
| `core:audio` | WAV I/O, resampler, recorder, streaming player, decoder, ISTFT |
| `core:voices` | Voice profiles (Room plus files), prompt crop |
| `asr` | Omnilingual ASR, Silero VAD, WeSpeaker speaker embeddings (sherpa-onnx) |
| `safety` | Consent sentences and matcher, speaker check, AudioSeal watermarker and detector |
| `text` | Script detection and planning for Hinglish, sentence splitting, IndicF5 tokenizer |
| `bench` | Benchmark runner and CSV/JSON report (pure Kotlin) |
| `tools/` | Python scripts that run on the PC: fetch, export, pack, test vectors, desktop evaluation |

**Further reading:** [design spec](docs/superpowers/specs/2026-12-10-voicetwin-design.md) · [original brief](docs/original-brief.md) · [per-phase plans](docs/superpowers/plans/)

## Getting started

### Just want to try it?

Download the APK from the [latest release](https://github.com/Priyanshu-Iron/VoiceTwin/releases/latest) (Android 8.0+, arm64), install it, then download the models from **Set up models** inside the app. English works straight away; Hindi needs the gated packs described in [Models](#2-models).

> [!NOTE]
> To build from source, follow the steps below. The commands are for Windows from the command line. [docs/dev-setup.md](docs/dev-setup.md) has the exact steps: JDK 17 (Temurin), the Android SDK without Android Studio, the `vt_api36` emulator, the Python venv, and the vendored sherpa-onnx AAR.

### 1. Set up and build

```powershell
python -m venv tools\.venv
tools\.venv\Scripts\python.exe -m pip install -r tools\requirements.txt
tools\.venv\Scripts\python.exe -I tools\fetch_sherpa_aar.py       # once, before the first Gradle build
```

```bash
./gradlew :app:assembleDebug              # debug APK (arm64-v8a + x86_64)
./gradlew :app:installDebug               # onto the connected phone or emulator
./gradlew :app:assembleRelease            # arm64-only, shrunk with R8 (~66 MB), signed if a key exists
```

<details>
<summary><b>Release signing</b></summary>

<br>

The release key lives in `keystore/` (git-ignored): `voicetwin-release.jks` plus `keystore.properties` with its passwords. Back both up somewhere safe. An app signed with a different key can't update this one, and Android won't install a release build over the debug build either. To move from the debug build, uninstall it first, which deletes its voices and imported models. Without `keystore/`, the release APK comes out unsigned.

`-PreleaseAbi=x86_64` builds the same release for the emulator, to check that R8 didn't strip anything the app needs. The native engines find their Java classes by name, so `app/proguard-rules.pro` keeps sherpa-onnx and onnxruntime whole.

</details>

### 2. Models

The open packs (ZipVoice-EN, Vocos, Omnilingual ASR, Silero VAD, WeSpeaker, AudioSeal) are downloaded inside the app from **Set up models**.

The two Hindi cloning models are **gated** on Hugging Face and are never redistributed, so you build them into import packs on your PC:

1. Accept the terms on <https://huggingface.co/ARTPARK-IISc/DhVaani-0.5> and <https://huggingface.co/ai4bharat/IndicF5>. Then run `tools\.venv\Scripts\hf.exe auth login` in your own terminal. The token stays in the Hugging Face cache; never paste it into the repo or the app.
2. **DhVaani (live Hindi):**
   ```bash
   tools/.venv/Scripts/python.exe -I tools/fetch.py dhvaani-onnx
   tools/.venv/Scripts/python.exe -I tools/make_pack.py dhvaani-hi tools/.cache/models/dhvaani-onnx tools/.cache/packs/dhvaani-hi.zip
   ```
3. **IndicF5 (High quality Hindi, optional).** It needs `pip install -r tools/requirements-export.txt` (CPU torch) and about 3 GB of disk:
   ```bash
   tools/.venv/Scripts/python.exe -I tools/fetch.py indicf5-hf
   tools/.venv/Scripts/python.exe -I tools/export_indicf5.py
   tools/.venv/Scripts/python.exe -I tools/make_pack.py indicf5-hi tools/.cache/models/indicf5-hi tools/.cache/packs/indicf5-hi.zip
   ```
   The manifest pins the SHA-256 of this export, made with the versions in `requirements-export.txt`. Other torch/onnx versions may produce different bytes, and the import will refuse them (see [docs/spikes/2026-12-p6-indicf5.md](docs/spikes/2026-12-p6-indicf5.md)).
4. Copy the zip to the phone and import it: **Set up models → Import…** on that row. The app checks every file's hash again.

> [!WARNING]
> Never share these zips: the weights are licensed to you only.

### 3. Tests

```bash
./gradlew test                                    # JVM unit tests, all modules
tools/.venv/Scripts/python.exe -I tools/fetch.py zipvoice-en lexicon-en-us vocos-24k audioseal silero-vad asr-omni spk-wespeaker
tools/.venv/Scripts/python.exe -I tools/push_test_models.py --serial emulator-5554   # models + test clips to /data/local/tmp/voicetwin
ANDROID_SERIAL=emulator-5554 ./gradlew connectedDebugAndroidTest
```

- Instrumented tests whose models were not pushed are skipped, not failed.
- `connectedDebugAndroidTest` uninstalls the app afterwards.
- To run one class, add `-Pandroid.testInstrumentationRunnerArguments.class=com.voicetwin.speak.SpeakPipelineRealTest`.
- **Full benchmark on a device:** add `-Pandroid.testInstrumentationRunnerArguments.class=com.voicetwin.bench.BenchRealTest#fullDefaults_toLogcat -Pandroid.testInstrumentationRunnerArguments.bench=full`, then `adb logcat -d -s VoiceTwinBench:I`.

Hindi test audio comes from Google FLEURS `hi_IN` (CC-BY-4.0, `tools/fetch_fleurs_hi.py`). The English clips come from sherpa-onnx's test set. Your own recordings go in `tools/spike/ref/`, which is git-ignored.

## Privacy & safety

| | |
|---|---|
| 🌐 **Offline** | No analytics, no crash reporting, no audio or text upload. The only network calls are model downloads over HTTPS (cleartext is disabled). |
| 📝 **Logs** | Never contain transcripts, typed text or audio. |
| ✅ **Consent** | A voice is saved only after both takes pass the live consent sentence check (ASR CER below the threshold) and the second take matches the first speaker. |
| 🔏 **Watermark** | Every generated chunk is watermarked with AudioSeal, carrying the 16-bit message `0xA5C3`. This covers Speak, Save, Share and system TTS. The watermark survives PCM16 WAV, trimming and AAC re-encoding (measured p ≥ 0.98). A missing watermark does **not** prove a recording is real. |
| 🏷️ **Labelling** | Saved files are named `VoiceTwin_<time>_AI-generated.wav` and carry an `AI-generated voice (VoiceTwin)` WAV comment. |
| 🔒 **Storage** | Voice recordings stay in the app's private storage and are deleted with the voice. |

## Performance

> [!IMPORTANT]
> Emulator numbers are not representative of a phone. The `vt_api36` emulator runs x86_64 on a desktop i7 with 2.5 GB of RAM. The phone rows are from the Moto Edge 70.

**On the Moto Edge 70**

| What | Result |
|---|---|
| Benchmark: EN 4 steps / DhVaani 8 / IndicF5 16 (full 9.8 s Hindi ref, 4 threads) | RTF 1.35 / 7.9 / 41.8; first audio 3.6 s / 15.1 s / 75.8 s; peak RSS 0.77–1.34 GB ([docs/bench/](docs/bench/README.md)) |
| Voice match, the user's own voice (WeSpeaker cosine) | A clip from the re-recorded voice: 0.79–0.80 against the user's Hindi recording. For scale: the user's own two recordings score 0.77–0.93 against each other; two other Hindi speakers score 0.18–0.38 |

<details>
<summary><b>Desktop and emulator measurements</b></summary>

<br>

| What | Where | Result |
|---|---|---|
| English, ZipVoice int8, 4 steps | desktop (P0) | RTF 0.57–0.92, CER 0.04–0.10, similarity 0.49–0.73 |
| Hindi, DhVaani int8, 8 steps, 3–6 s prompt | desktop (P0) | RTF 1.9–3.1, CER ≤ 0.08, similarity 0.55–0.77 |
| Hindi, IndicF5 int8, 16 steps | desktop (P6) | RTF 24, CER 0.030, similarity 0.758 |
| AudioSeal round trip | emulator (P5) | p 0.9999 with message 0xA5C3; clean audio p 0.005; AAC re-encode p 0.98; residual SNR 25 dB |
| Benchmark: EN 4 steps / DhVaani 8 / IndicF5 16 (full 9.8 s Hindi ref) | emulator (P7) | RTF 0.76 / 7.0 / 34; first audio 2.2 s / 12.4 s / 63 s; peak RSS 0.8–1.25 GB ([docs/bench/](docs/bench/README.md)) |
| Engine warm-up while typing (EN, 4 steps) | emulator | first sentence 3.8 s cold, 1.9 s with the engine already loaded |
| OmniVoice int4 (community ONNX), 16 steps: Hindi / English | desktop (P8) | CER 0.04\* / 0.000, similarity 0.70 / 0.73, RTF 12 / 5.5 (ZipVoice 4 steps: CER 0.08, RTF 0.67) |

\*Excluding one judge output written in Urdu script.

</details>

The DhVaani vs IndicF5 comparison is in [docs/spikes/2026-12-p6-indicf5.md](docs/spikes/2026-12-p6-indicf5.md). The OmniVoice experiment, and why it is **not** in the app (no Hindi gain, about 8× slower English, an 0.8 GB pack, an extra codec licence), is in [docs/spikes/2026-12-p8-omnivoice.md](docs/spikes/2026-12-p8-omnivoice.md).

## Known limitations

- **IndicF5 is slow:** about 20× slower than real time, even on a desktop. It is an opt-in "High quality" switch and is not used for system TTS.
- **Very short English sentences** ("Good morning.") clone worse than longer ones.
- **System TTS** speaks with one chosen voice. It ignores pitch, and maps speech rate to 0.7–1.3×.
- **Detector:** checked on WAV and AAC. MP3 and Opus re-encodes are still to be measured.
- **Speed on the phone:** the Moto Edge 70 misses the early phone gate (English RTF 1.35 against a target below 1). The app deliberately runs speech on 2 threads with a thermal guard, after a 4-thread run reached SEVERE thermal status and drained the battery. It trades speed for a phone that stays cool.
- **Release APK:** signed with a local key (see [Release signing](#1-set-up-and-build)). It can't be installed over the debug build.

## Status on the Moto Edge 70

- [x] Create Voice with real recordings
- [x] Importing the DhVaani and IndicF5 packs
- [x] Speaking with the user's voice
- [x] Benchmark CSV ([docs/bench/](docs/bench/README.md))
- [ ] First-audio times with the 2-thread setting, the 3–6 s prompt and engine warm-up (the benchmark above used 4 threads and the full 9.8 s take)
- [ ] Detector checks on MP3/Opus files shared through messaging apps

## Model licences

Generated by `tools/licence_table.py` from the app manifest. The app shows the same information on its Licences screen.

| Pack | What it does | Licence | Gated | Non-commercial | How you get it |
|---|---|---|---|---|---|
| `zipvoice-en` | English voice cloning (ZipVoice distill int8) | [CC-BY-NC-4.0 (weights, Emilia data); Apache-2.0 (code)](https://huggingface.co/k2-fsa/ZipVoice) | no | yes | In-app download (138 MB on disk) |
| `vocos-24k` | Vocoder (Vocos 24 kHz) | [MIT](https://huggingface.co/charactr/vocos-mel-24khz) | no | no | In-app download (54 MB on disk) |
| `dhvaani-hi` | Hindi voice cloning (DhVaani-0.5 int8) | [CC-BY-NC-4.0 (gated; derived from ARTPARK-IISc/DhVaani-0.5)](https://huggingface.co/ARTPARK-IISc/DhVaani-0.5) | yes | yes | Import pack (you build it) |
| `indicf5-hi` | High quality Hindi voice cloning (IndicF5 int8, slow) | [MIT on the model card (gated; ai4bharat/IndicF5); may derive from CC-BY-NC F5-TTS base weights](https://huggingface.co/ai4bharat/IndicF5) | yes | yes | Import pack (you build it) |
| `asr-omni` | Speech recognition, Hindi + English (Omnilingual ASR 300M int8) | [Apache-2.0](https://github.com/facebookresearch/omnilingual-asr) | no | no | In-app download (366 MB on disk) |
| `silero-vad` | Voice activity detection (Silero VAD) | [MIT](https://github.com/snakers4/silero-vad) | no | no | In-app download (1 MB on disk) |
| `spk-wespeaker` | Speaker check (WeSpeaker ResNet34) | [Unverified: WeSpeaker code is Apache-2.0; VoxCeleb-trained weights, check model card](https://github.com/wenet-e2e/wespeaker) | no | no | In-app download (27 MB on disk) |
| `audioseal` | Watermark (AudioSeal 16-bit generator + detector) | [MIT (code and weights)](https://github.com/facebookresearch/audioseal) | no | no | In-app download (93 MB on disk) |

> [!CAUTION]
> The VoiceTwin source code is under the [MIT licence](LICENSE). The model weights keep their own licences (table above), and several are non-commercial, so **VoiceTwin with its models is for non-commercial, educational use only**.

The app bundles the **Mukta** typeface (Ek Type, [SIL OFL 1.1](https://github.com/google/fonts/blob/main/ofl/mukta/OFL.txt); licence text in `app/src/main/assets/licenses/mukta-OFL.txt`), chosen because one family covers Devanagari and Latin.

## Acknowledgements

VoiceTwin stands on open work from [k2-fsa / sherpa-onnx and ZipVoice](https://github.com/k2-fsa/sherpa-onnx), [ARTPARK-IISc DhVaani](https://huggingface.co/ARTPARK-IISc/DhVaani-0.5), [AI4Bharat IndicF5](https://huggingface.co/ai4bharat/IndicF5), [Vocos](https://huggingface.co/charactr/vocos-mel-24khz), [Meta Omnilingual ASR and AudioSeal](https://github.com/facebookresearch/audioseal), [Silero VAD](https://github.com/snakers4/silero-vad), [WeSpeaker](https://github.com/wenet-e2e/wespeaker) and [ONNX Runtime](https://onnxruntime.ai/).
