# Speech recognition for Hindi and English: model choice (P2)

Date: 2026-12-10. Measured on the PC (i7-14700, 4 threads, sherpa-onnx 2.0.4 Python), then confirmed
on the Android emulator.

## Why this was measured

Create Voice transcribes each reference take. The consent check passes only if the transcript
matches the consent sentence with a character error rate (CER) below 0.25, so ASR accuracy decides
whether genuine speakers get rejected. The design (§5) assumed Whisper (small for Hindi, tiny for English).

## Test data

- **Hindi:** 8 clips from Google FLEURS `hi_in` dev (CC-BY-4.0, volunteer speakers), 7.8–11.4 s, 3 male / 5 female,
  each with its exact transcript. Fetched by `tools/fetch_fleurs_hi.py`; not committed.
- **English:** sherpa-onnx's Whisper test clips (LibriSpeech), 6.6 s and 16.7 s.
- Text normalised before CER: NFC, lowercase, Devanagari nukta and chandrabindu folding, punctuation removed.

## Results

| Model (int8 unless noted) | Size | Hindi mean CER | Hindi worst clip | English CER | Speed (RTF, PC) |
|---|---|---|---|---|---|
| Whisper-small, sherpa defaults | 375 MB | 0.534 | 0.87 | — | — |
| Whisper-small, token limits raised | 375 MB | 0.347 | 1.44 (hallucination loop) | — | slow |
| Whisper-small fp32, limits raised | 1 GB | 0.198 | 0.33 | — | slower |
| Dolphin base CTC | 104 MB | 0.087 | 0.22 | n/a (Asian languages) | 0.013 |
| **Omnilingual ASR 300M v2 CTC** | **366 MB** | **0.072** | **0.22** | **0.004–0.038** | **0.094** |

Notes:
- With default settings, Whisper stops at sherpa's decode limit (`max_tokens_per_second=6`). Devanagari needs
  several byte-level tokens per character, so roughly half of each Hindi sentence was cut off. Raising the limit
  fixes the truncation but exposes repetition loops.
- Omnilingual and Dolphin are CTC models: no decoder token limit and no hallucination loops.

## Decision

**Omnilingual ASR 300M v2 int8** (Meta, Apache-2.0) replaces both Whisper packs, for both languages.

- It is the most accurate of the models tested, in both languages.
- One 366 MB pack replaces 479 MB (whisper-small + whisper-tiny).
- On the emulator, a 9.8 s Hindi clip transcribes in about 2.6 s.
