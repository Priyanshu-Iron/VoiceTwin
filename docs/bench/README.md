# Benchmark results

Each CSV is the export of one benchmark run. The `# key=value` lines at the top describe the device; then one row follows per engine and step count.

**Columns:**
- **`cold_load_ms`:** unload, then load.
- **`first_audio_ms`:** from the start of synthesis to the first sentence.
- **`total_ms`.**
- **`audio_s`.**
- **`rtf`:** total generation time ÷ audio length; below 1 is faster than playback.
- **`peak_rss_mb`:** the process high-water mark, reset before each case when `rss_reset` is true.
- **`similarity`:** WeSpeaker cosine between the reference and the output.

Texts:
- **EN:** "The quick brown fox jumps over the lazy dog. It was a sunny day."
- **HI:** "आज मौसम बहुत अच्छा है। मेरी ट्रेन सात बजकर तीस मिनट पर निकलेगी।"

## `emulator-2026-12-10.csv`

**Emulator, not representative of a phone:**
- `vt_api36` (Android 16, x86_64), 4 cores of a desktop i7-14700, 2.5 GB RAM.
- Captured with `BenchRealTest#fullDefaults_toLogcat`.

**References:**
- **EN:** LibriSpeech clip `0.wav`, 6.6 s.
- **HI:** FLEURS `hi_1`, the **full 9.8 s take**.

In the app, voices clone from a 3–6 s prompt, which makes Hindi generation about 2–4× faster (P0). The Hindi rows here are therefore pessimistic about speed.

| Engine | Steps | First audio | RTF | Peak RSS | Similarity |
|---|---|---|---|---|---|
| ZipVoice EN | 4 | 2.2 s | 0.76 | 771 MB | 0.64 |
| ZipVoice EN | 8 | 4.0 s | 1.40 | 826 MB | 0.72 |
| DhVaani HI | 8 | 12.4 s | 7.0 | 1252 MB | 0.74 |
| DhVaani HI | 16 | 24.8 s | 13.4 | 1161 MB | 0.81 |
| IndicF5 HI | 8 | 32.3 s | 17.5 | 1034 MB | 0.80 |
| IndicF5 HI | 16 | 63.4 s | 34.3 | 1035 MB | 0.81 |

**Reading the results:**
- English at 4 steps already runs faster than real time on the emulator.
- More steps buy speaker similarity at a linear cost in time.
- IndicF5 costs 2.5× DhVaani per step, for about the same similarity at 16 steps.

## Phone

Run **Benchmarks** on the Moto Edge 70 with your own voice, tap **Export**, and save the CSV here as `moto-edge-70-<date>.csv`. The spec's performance targets (§12) apply to the phone only:
- English RTF below 1.0 at 4 steps, with first audio under 2 s;
- Hindi first sentence under 6 s.
