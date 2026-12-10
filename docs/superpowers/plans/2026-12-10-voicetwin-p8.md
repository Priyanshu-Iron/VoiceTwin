# VoiceTwin P8 Implementation Plan: OmniVoice experiment

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Decide, with measured numbers, whether OmniVoice (k2-fsa, a 0.6B masked-diffusion TTS) belongs in VoiceTwin. The spec defines P8 as "OmniVoice (flagged) if a working export exists → comparison numbers, or a documented no-go".

**Architecture:**
- **Desktop spike first:** our own re-implementation of OmniVoice's iterative unmasking over the community *bidirectional* ONNX export (int4 Qwen3 backbone plus the Higgs Audio v2 codec graphs). It is evaluated with the same FLEURS reference, sentences and judges as DhVaani (P0) and IndicF5 (P6).
- **On-device `:engine:omnivoice` is conditional:** it is built only if the desktop numbers beat DhVaani on Hindi quality at no more than 2× its cost, *and* the licences allow it in the app.

**Tech Stack:** Python 3.11; onnxruntime 1.32 (CPU, 4 threads, the same as P0); `tokenizers` 0.23.3 for the Qwen2 BPE `tokenizer.json`.

**Spec:** `docs/superpowers/specs/2026-12-10-voicetwin-design.md` §4 (why OmniVoice is not the main engine), §6 (`:engine:omnivoice` flagged), §11 P8, and §14 (P8 is the first thing cut if time runs short).

## Global Constraints

- **Pinned sources:**
  - weights: `Emerald7664/OmniVoice-Onnx-bidirectional@8e7eecb11967356bf19676fd3ce9835fc0ca6f80` (int4 + components, about 760 MB) in `tools/.cache/models/omnivoice-onnx/` (git-ignored);
  - reference code (read only, never executed): `k2-fsa/OmniVoice@4d5ed0f0621507e8aebd4560bde316549e85c553`.
- **Algorithm defaults** (from upstream `OmniVoiceGenerationConfig`): guidance 2.0, t_shift 0.1, layer penalty 5.0, position temperature 5.0, class temperature 0, 8 codebooks, mask id 1024, 25 frames/s at 24 kHz.
- **Evaluation:** FLEURS `hi_1` (full 9.8 s) plus the 3 Hindi sentences of `tools/indicf5_ref.py`, and LibriSpeech `0.wav` plus 3 English sentences. Report Omnilingual CER, WeSpeaker similarity, and RTF at 16 and 32 steps.
- **Licences to report:**
  - OmniVoice weights: CC-BY-NC (upstream model card);
  - Higgs Audio v2 tokenizer: Boson Higgs Audio 2 Community License (Llama 3-based, attribution and naming terms);
  - export code: Apache-2.0.

## Review Focus

1. **A silent no-op export:** the causal community export produces a buzz. Guarded by a smoke check: intelligible Hindi (CER < 0.2) on sentence 1.
2. **A mismatch between reference and target duration:** a simplified duration rule could truncate speech. Covered by looking at the CER on the long third sentence.
3. **NaN from the fp16 vocoder on arm64:** this export ships the fp32 vocoder; record this for any on-device work.

---

### Task 8.1: Desktop OmniVoice reference and evaluation

**Files:** Create `tools/omnivoice_ref.py` and `tools/requirements-omnivoice.txt`. Modify `tools/fetch.py` (`omnivoice-onnx` HF pack, pinned, int4 + components + tokenizer).

- [ ] **Step 1:** Smoke check (Hindi sentence 1, 16 steps). Pass: CER < 0.2 and no NaN.
- [ ] **Step 2:** Run the full evaluation: `tools/.venv/Scripts/python.exe -I tools/omnivoice_ref.py --steps 16 32`.
- [ ] **Step 3:** Commit `feat(p8): omnivoice desktop reference`.

### Task 8.2: Decision document

**Files:** Create `docs/spikes/2026-12-p8-omnivoice.md`, covering:
- the comparison table against DhVaani and IndicF5;
- size and memory;
- licences;
- the known Android port data point;
- the decision (integrate, or a documented no-go with what would change it).

Modify `README.md` (measured table, licence note).

- [ ] **Step 1:** Write the document from the measured numbers.
- [ ] **Step 2:** Commit `docs(p8): omnivoice findings and decision`.

### Task 8.3 (conditional): `:engine:omnivoice` behind a flag

Only if Task 8.2 decides GO. Otherwise this is marked skipped, with the reason, in the ledger.
