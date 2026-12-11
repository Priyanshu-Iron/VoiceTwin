# P8: OmniVoice experiment, findings and decision (2026-12-10)

**Verdict: no-go for the app (for now).** The desktop comparison exists and goes into the report. `:engine:omnivoice` is not built.

## What was tested

- **Model:** [k2-fsa/OmniVoice](https://huggingface.co/k2-fsa/OmniVoice).
  - A Qwen3-0.6B masked-diffusion language model over 8 codebooks of the Higgs Audio v2 codec, at 25 frames/s and 24 kHz.
  - Upstream publishes PyTorch only.
- **Export:** the community [Emerald7664/OmniVoice-Onnx-bidirectional](https://huggingface.co/Emerald7664/OmniVoice-Onnx-bidirectional) @ `8e7eecb`, with the int4 backbone plus components.
  - The widely linked `onnx-community` export uses fused causal `GroupQueryAttention`, so it cannot run this bidirectional model. Its output is a buzz.
  - This export re-exports the backbone with a real 4-D attention mask. It also ships the vocoder in fp32, because the fp16 original returns NaN on arm64.
- **Sampler:** `tools/omnivoice_ref.py` is our own re-implementation of upstream's `_generate_iterative`. We read the upstream code at `k2-fsa/OmniVoice@4d5ed0f` and never executed it. It includes:
  - per-slot top-k commits on the shifted schedule (t_shift 0.1);
  - a subtractive layer penalty of 5.0;
  - Gumbel position noise (temperature 5);
  - CFG 2.0 against a text-free unconditional branch;
  - the upstream prompt framing (`<|denoise|><|lang_start|>hi<|lang_end|><|instruct_start|>None<|instruct_end|><|text_start|>ref + text<|text_end|>`).
  
  The reference goes through the export's Higgs encoder graphs.
  - **Simplification:** target length is the reference's frames-per-letter ratio, with upstream's power boost below 50 frames, instead of the full per-script weight table.
- **Setup:** desktop i7-14700, onnxruntime 1.32 CPU, 4 threads, seed 0. These are the same judges and references as P0 and P6:
  - Hindi: FLEURS `hi_1`, the full 9.8 s take;
  - English: LibriSpeech `0.wav`, 6.6 s;
  - Omnilingual CER and WeSpeaker similarity.

## Results (desktop, same references and sentences per language)

**Hindi:** three sentences, from 1.8 s to 6.8 s of speech.

| Engine | Steps | Mean CER | Mean similarity | RTF |
|---|---|---|---|---|
| DhVaani-0.5 int8 (P0) | 8 | **0.029** | 0.719 | ≈ 5–16 with this full reference; 1.9–3.1 with the app's 3–6 s prompt |
| IndicF5 int8 (P6) | 16 | 0.030 | **0.758** | 24.1 |
| OmniVoice int4 | 16 | 0.325 (0.039 excluding one judge output written in Urdu script\*) | 0.698 | 11.9 |
| OmniVoice int4 | 32 | 0.044 | 0.696 | 22.2 |

\* For sentence 2 at 16 steps, the judge returned the right words in Urdu script. This is the same judge quirk P0 saw once with DhVaani. The 32-step output has genuine slips: "साथ बचकर" for "सात बजकर", and "निखलेगी".

**English:** three sentences.

| Engine | Steps | Mean CER | Mean similarity | RTF |
|---|---|---|---|---|
| ZipVoice distill int8 (app default) | 4 | 0.083 | 0.695 | **0.67** |
| ZipVoice distill int8 | 8 | 0.168 | 0.705 | 1.38 |
| OmniVoice int4 | 16 | **0.000** | **0.731** | 5.5 |
| OmniVoice int4 | 32 | 0.000 | 0.712 | 11.3 |

**Reading the results:**
- **Hindi:** OmniVoice is no better than DhVaani. Intelligibility is equal or slightly worse, similarity is a little lower, and it needs 16–32 steps where DhVaani needs 8.
  - Upstream's language table (`docs/languages.md`) lists about 117 h of Hindi training data, against about 206,000 h of English. That gap explains the English/Hindi contrast. DhVaani is a Hindi specialist.
- **English:** OmniVoice is clearly more intelligible than ZipVoice, including the short "Good morning…" sentence that ZipVoice garbles. It is also a little closer to the speaker. But it is about 8× slower.
  - The live English target on the phone is RTF < 1 at first audio < 2 s, which ZipVoice meets on the emulator (RTF 0.76). OmniVoice cannot.
- **Why it is slow:** every step runs the full 0.6B transformer twice (conditional and unconditional) over style + text + reference + target. There is no KV cache, because attention is bidirectional and the target changes each step. A 3–6 s prompt instead of the full take would shorten that sequence, but it would not change the comparison with DhVaani, which also gets faster with a crop.

**The only known Android data point** is the community [VoxlVoxl](https://github.com/Gaebobman/VoxlVoxl) proof of concept:
- int4, 16 steps, on a Snapdragon 8 Elite Gen 5;
- RTF 1.8–2.1, with about 0.9–1.9 GB PSS.

The Moto Edge 70's Snapdragon 7 Gen 4 is a tier below that chip.

## Size and licences

| | DhVaani (in the app) | OmniVoice int4 |
|---|---|---|
| Download | 131 MB, plus the shared 54 MB vocoder | ≈ 790 MB: backbone 283, embeddings 87, vocoder 87, cloning encoders 328, heads 4 |
| Weights licence | CC-BY-NC-4.0, gated | CC-BY-NC (upstream model card, because of the Emilia training data). The export's "Apache-2.0" label covers its code only. |
| Extra terms | — | The Higgs Audio v2 codec is under the **Boson Higgs Audio 2 Community License** (Llama 3-based): ship the licence, display the "Built with Higgs Materials… Meta Llama 3" attribution, name derived models "Higgs Audio 2 …", and follow the Llama 3 acceptable-use policy. |

## Decision

**OmniVoice is not added to the app.**
- On Hindi, the language where the app needs help, it brings no quality gain over DhVaani. IndicF5 already covers "High quality Hindi".
- On English it would be a fourth, roughly 0.8 GB pack and a second set of licence obligations, for an opt-in "slow but clearer" English mode.
- On an 8 GB phone that already holds the ASR, speaker-check, watermark and two cloning packs, that is not worth it for the demo.

**What would change this:**
- an official or maintained ONNX/mobile release of OmniVoice, or a distilled few-step variant, bringing English below about RTF 2 on the Moto;
- a requirement for languages beyond hi/en, which is OmniVoice's real strength (600+ languages);
- user feedback that ZipVoice's English is not clear enough.

In those cases, the next step would be a flagged `:engine:omnivoice`:
- a Kotlin Qwen2 BPE tokenizer;
- the Higgs encoder graphs, whose fp16 inputs need care;
- the sampler above, ported like the IndicF5 Euler loop;
- an "High quality English" switch mirroring IndicF5.

## Reproduce

```bash
tools/.venv/Scripts/python.exe -m pip install -r tools/requirements-omnivoice.txt
tools/.venv/Scripts/python.exe -I tools/fetch.py omnivoice-onnx
tools/.venv/Scripts/python.exe -I tools/fetch_fleurs_hi.py          # if not already present
tools/.venv/Scripts/python.exe -I tools/omnivoice_ref.py --steps 16 32
```

Outputs are written to `tools/spike/out/omnivoice_*.wav` (git-ignored).
