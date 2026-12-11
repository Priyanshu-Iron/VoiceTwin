# VoiceTwin: demo script and report section

## Demo script (about 6 minutes)

### Before you start

- Charge the phone and let it cool: run nothing heavy for 10 minutes before.
- Home shows no "Finish setting up" card: every model you need is installed.
- Have one voice ready, recorded in a quiet room. Speak one Hindi and one English sentence beforehand, so **Your clips** already holds an example from each engine. Make one with High quality on (IndicF5), because it is too slow to generate live.
- Save one of those clips, and keep an ordinary recording (from the phone's recorder app) for the detector.
- **Turn on airplane mode.** Everything below works offline. The network is only used to download models.

### 1. Home (20 s)

Open the app. The point-cloud orb assembles once. Say: "Your voice in Hindi and English, made on this phone and never uploaded."

### 2. Creating a voice (90 s)

Tap **My voices**, then **Create voice**. Don't save a new voice here; show the flow:
- The **consent sentence** is different every time. The app transcribes it on the phone and refuses the take if it was not read. So a voice cannot be cloned from a clip found online.
- Below it, **everyday sentences to read**, so the take has enough natural speech.
- Quality gates: too quiet, too noisy, clipping, too short.
- The English take must match the Hindi take as **the same speaker** (WeSpeaker check).
- On review, **the part your voice copies**: a 3–6 s part of the take. Play each and pick the cleanest. (Why 3–6 s: the cloning cost grows faster than the length of the reference, and the whole take made Hindi slow and less similar.)
- Mention **Record Hindi again**: one language can be replaced later. It is checked against the other take as the same speaker.

### 3. Speaking (2 min)

Open your voice and tap **Speak**. Type a mixed sentence, for example `आज मौसम बहुत अच्छा है. Let's go for a walk.`
- While you type, the engine for that language loads. This halved the first-sentence time on the emulator.
- The orb turns marigold for Hindi (DhVaani) and lagoon for English (ZipVoice). Each sentence lights up as it is spoken. The header shows **First audio in X s**.
- Under **Your clips**, the new clip shows a **Voice match** score. Your own two recordings score about 80–90% against each other; other people scored 18–38%.
- Play the IndicF5 clip you made earlier: "richer Hindi, but many times slower, so it is an opt-in switch".
- Press Home while it speaks: speech continues, and the notification has **Stop**.

### 4. Safety (90 s)

- **Save** a clip. The file is named `VoiceTwin_<time>_AI-generated.wav` and carries an AI-generated label inside the WAV.
- Every clip carries an inaudible **AudioSeal watermark**. Open **Check a recording**, pick the saved clip: the watermark is found. Pick the ordinary recording: it is not.
- Say it plainly: a missing watermark does **not** prove a recording is real.

### 5. Close (20 s)

Name the stack: everything runs on the phone. The engines are ZipVoice and DhVaani (flow matching, int8 ONNX through sherpa-onnx), with IndicF5 optional. Speech recognition is Omnilingual ASR 300M, the speaker check is WeSpeaker, and the watermark is AudioSeal. Speech runs on 2 threads with a thermal guard, so the phone stays cool.

**If something goes wrong:** play the prepared clips from **Your clips**. If the phone gets hot, the app stops with a message. Say that this is the thermal guard working, then play a prepared clip.

---

## Report section: results and design decisions

### What was built

VoiceTwin is an Android app that clones a user's voice from a short recording and speaks typed Hindi, English or mixed text in it. Everything runs on the phone: recording, checks, synthesis, watermarking and detection.

| Part | Choice |
|---|---|
| English cloning | ZipVoice distill, int8 ONNX, via sherpa-onnx |
| Hindi cloning (live) | DhVaani-0.5 (a ZipVoice-family model), int8 ONNX |
| Hindi cloning (high quality) | IndicF5, int8 ONNX export, opt-in |
| Vocoder | Vocos 24 kHz |
| Speech recognition (consent check) | Omnilingual ASR 300M, int8 |
| Speech detection | Silero VAD |
| Speaker check and voice match | WeSpeaker ResNet34 |
| Watermark and detector | AudioSeal, 16-bit message |

### Measured results

| What | Where | Result |
|---|---|---|
| English, 4 steps | Moto Edge 70 (4 threads) | RTF 1.35, first audio 3.6 s, similarity 0.70 |
| Hindi DhVaani, 8 steps, full 9.8 s reference | Moto Edge 70 (4 threads) | RTF 7.9, first audio 15.1 s, similarity 0.77 |
| Hindi IndicF5, 16 steps | Moto Edge 70 (4 threads) | RTF 41.8, first audio 75.8 s, similarity 0.82 |
| Peak memory | Moto Edge 70 | 0.77–1.34 GB |
| Engine warm-up while typing (English) | emulator | first sentence 3.8 s cold, 1.9 s warm |
| Voice match, the user's re-recorded voice | Moto Edge 70 | 0.79–0.80 (own recordings 0.77–0.93, other speakers 0.18–0.38) |
| Watermark round trip | emulator | detected p ≥ 0.98 after PCM16 WAV and AAC re-encode; clean audio p 0.005 |

RTF is the real-time factor: generation time divided by audio length, so below 1 is faster than real time. Full tables are in [bench/README.md](bench/README.md).

### Decisions that came from measurements

1. **Clone from a 3–6 s part of the take, not the whole take.** With continuous reading, the app first cloned from the whole 14 s take. On the phone, Hindi first audio took 56.8 s, the user said it did not sound like them, and the battery drained. After switching to a 3–6 s prompt, a clip from the re-recorded voice scored 0.79–0.80 voice match against the user's recording, inside the range of the user's own recordings. Users now pick the part themselves.
2. **Controlled over fast.** With 4 engine threads the phone reached SEVERE thermal status and drained the battery. Speech now uses 2 threads. A thermal guard rests 3 s between sentences when the phone is warm and stops at SEVERE with a clear message. The engine is loaded while the user types and freed after 2 idle minutes.
3. **Use the shown sentences as the reference text.** Hindi speech recognition made errors (consent CER 0.205 on one take). When the user read the shown sentences, the app uses that script instead of the transcript, so the engine gets the right words.
4. **Gated weights are never redistributed.** The app downloads open models itself. DhVaani and IndicF5 are built into import packs on the user's own PC, and every file is hash-checked on import.

### Limitations

- The phone misses the early speed gate (English RTF 1.35 against a target below 1). The 2-thread setting makes it slower again, on purpose.
- IndicF5 is far too slow for live use. It stays an opt-in for single clips.
- The detector was checked on WAV and AAC; MP3 and Opus re-encodes are not yet measured.
- Voice match measures timbre, not accent or rhythm. A clip can score well and still sound off to the speaker.

### Ethics

- **Consent:** every take must contain a freshly chosen consent sentence, checked by speech recognition. The second language must match the first take's speaker.
- **Labelling:** every output is watermarked and named as AI-generated.
- **Privacy:** recordings stay in app storage and are deleted with the voice. Nothing is uploaded, and there are no analytics.
