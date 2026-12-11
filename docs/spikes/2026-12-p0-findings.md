# P0 feasibility spike: findings (2026-12-10)

Desktop: i7-14700, onnxruntime CPU, 4 threads, sherpa-onnx 2.0.4 Python.
Judge ASR: Omnilingual 300M int8. Whisper-small was dropped as the judge because its Hindi CER is 0.53 (see `2026-12-asr-hindi-eval.md`).
Speaker similarity: WeSpeaker ResNet34 cosine between the output and the full reference.

The user's own reference recordings (`tools/spike/ref/`) don't exist yet, so these stand-ins were used:
- **Hindi:** Google FLEURS `hi_IN` dev clips (CC-BY-4.0 volunteer speakers), local only.
- **English:** LibriSpeech clip `0.wav` from sherpa's whisper-tiny test set.

## Verdicts

| Question | Result | Decision |
|---|---|---|
| Does sherpa honour `GenerationConfig.tokens` for the DhVaani graphs? | Yes. The config validates and outputs are intelligible. | **GO**: DhVaani through sherpa. The direct-ORT fallback is not needed. |
| Is sherpa `vocos_24khz.onnx` the same as DhVaani's backbone + head? | Pearson 1.00000, max abs diff 0 | One shared `vocos-24k` pack for both engines |
| Hindi quality with a real Hindi reference (FLEURS `hi_1`, 9.8 s), 8 steps | mean CER 0.029, mean similarity 0.719 (PASS: CER < 0.35 and similarity ≥ 0.5) | — |
| Hindi speed with the full 9.8 s reference | About 1.5 s per flow step for a 1.5 s sentence; 32 steps takes 48 s | Too slow to use as-is |
| Speed vs reference length (8 steps, same sentence) | 3 s ref: 2.6 s · 5 s: 5.0 s · 7 s: 7.7 s · 9.8 s: 12.2 s (superlinear) | **Engines use a short prompt, not the whole take** (below) |
| Hindi with a 4.4–5.4 s prompt cut at VAD pauses (text from ASR), 8 steps, 4 FLEURS speakers | RTF 1.9–3.1 (vs 5–16 with the full take). CER ≤ 0.08 except one output the judge transcribed in Urdu script. Similarity to the *full* take 0.55–0.77 | Prompt crop of 3–6 s |
| English (ZipVoice distill int8, LibriSpeech 6.6 s ref), 4 steps | RTF 0.57–0.92, CER 0.04–0.10, similarity 0.49–0.73 | **GO**. Very short sentences ("Good morning…") clone worst. |
| AudioSeal round trip (Task 0.5) | p = 1.000, message 0xA5C3 decoded (float and PCM16), clean audio p ≤ 0.011, residual SNR 30–32 dB | **GO**: the generator outputs a residual |

## Short prompt ("prompt crop"), adopted for P3

ZipVoice-family cost grows with (reference frames + output frames) on every flow step, and faster than linearly. A 6–12 s Create Voice take as the prompt makes every sentence pay for 6–12 s of extra frames.

In P3 the voice profile therefore also stores a **prompt clip** per language:
- **Audio:** the longest contiguous run of VAD speech segments lasting 3–6 s (100 ms margins), cut from the trimmed 24 kHz take.
- **Text:** the matching window of the user-confirmed reference text, found by aligning the ASR transcript of the crop against it.
- **Fallback:** if no run fits, the whole take is used.

## Not run / deferred

- Cross-lingual references (ZipVoice-EN with a romanised Hindi ref; DhVaani with an English ref). Moot, because the user chose one take per language (§14).
- Everything with the user's own voice (`tools/spike/ref/{hi,en}.wav`), and on-phone timing (the early phone gate). Both are pending until the phone and the user are available.

Logs: `tools/spike/out/*.log` (git-ignored, local).
