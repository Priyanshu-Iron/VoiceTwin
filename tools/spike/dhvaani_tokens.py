"""P0 spike 0.4 — DhVaani through sherpa-onnx with pre-tokenized input, vs the direct-ORT path.

Usage: python -I tools/spike/dhvaani_tokens.py [hi_ref.wav hi_ref.txt] [--only sherpa|ort|vocoder]
Writes out/hi_{sherpa,ort}_s{8,16}_{n}.wav and prints CER / speaker similarity / RTF per output.
"""
from __future__ import annotations

import sys
import time
from pathlib import Path

import numpy as np
import onnxruntime as ort
import sherpa_onnx

sys.path.insert(0, str(Path(__file__).resolve().parent))
from common import MODELS, OUT, REF, cer, load_wav, save_wav, speaker_sim, transcribe  # noqa: E402
from dhvaani_ort import DIR, N_FFT, HOP, DhVaaniOrt, DhVaaniVocoder, dhvaani_tokenize, istft_same, load_tokens  # noqa: E402

SENTENCES = [
    "आज मौसम बहुत अच्छा है।",
    "मेरी ट्रेन सात बजकर तीस मिनट पर निकलेगी।",
    "भारत एक विशाल देश है जहाँ अनेक भाषाएँ बोली जाती हैं और हर राज्य की अपनी अलग संस्कृति तथा परंपराएँ हैं।",
]
STEPS = (8, 16)


def sherpa_tts() -> sherpa_onnx.OfflineTts:
    cfg = sherpa_onnx.OfflineTtsConfig(
        model=sherpa_onnx.OfflineTtsModelConfig(
            zipvoice=sherpa_onnx.OfflineTtsZipvoiceModelConfig(
                tokens=str(DIR / "tokens.txt"),
                encoder=str(DIR / "text_encoder_int8.onnx"),
                decoder=str(DIR / "fm_decoder_int8.onnx"),
                vocoder=str(MODELS / "vocos-24k" / "vocos_24khz.onnx"),
                lexicon="",
            ),
            num_threads=4,
        ),
    )
    print("sherpa config validate:", cfg.validate())
    return sherpa_onnx.OfflineTts(cfg)


def report(tag: str, steps: int, i: int, y: np.ndarray, dt: float, text: str, ref, sr) -> dict:
    hyp = transcribe(y, 24000, "hi")
    row = dict(path=tag, steps=steps, n=i, rtf=dt / (len(y) / 24000), cer=cer(hyp, text),
               sim=speaker_sim(y, 24000, ref, sr), dur=len(y) / 24000)
    print(f"{tag:6} s={steps:<2} n={i} dur={row['dur']:.2f}s rtf={row['rtf']:.3f} "
          f"cer={row['cer']:.3f} sim={row['sim']:.3f} hyp={hyp!r}", flush=True)
    return row


def run_sherpa(ref, sr, ref_text) -> list[dict]:
    tts, t2i, rows = sherpa_tts(), load_tokens(), []
    prompt_toks = dhvaani_tokenize(ref_text, t2i)
    for steps in STEPS:
        for i, text in enumerate(SENTENCES, 1):
            g = sherpa_onnx.GenerationConfig()
            g.reference_audio = ref.tolist()
            g.reference_sample_rate = sr
            g.reference_text = ref_text
            g.num_steps = steps
            g.tokens = [prompt_toks, dhvaani_tokenize(text, t2i)]
            t0 = time.perf_counter()
            a = tts.generate(text, g)
            dt = time.perf_counter() - t0
            y = np.asarray(a.samples, dtype=np.float32)
            if len(y) == 0:
                print(f"sherpa s={steps} n={i}: EMPTY OUTPUT")
                continue
            save_wav(OUT / f"hi_sherpa_s{steps}_{i}.wav", y, a.sample_rate)
            rows.append(report("sherpa", steps, i, y, dt, text, ref, sr))
    return rows


def run_ort(ref, sr, ref_text) -> list[dict]:
    m, rows = DhVaaniOrt(), []
    for steps in STEPS:
        for i, text in enumerate(SENTENCES, 1):
            t0 = time.perf_counter()
            y = m.synth(text, ref, sr, ref_text, steps=steps)
            dt = time.perf_counter() - t0
            save_wav(OUT / f"hi_ort_s{steps}_{i}.wav", y, 24000)
            rows.append(report("ort", steps, i, y, dt, text, ref, sr))
    return rows


def vocoder_equivalence(ref, sr, ref_text) -> None:
    mel, _ = DhVaaniOrt().mel(SENTENCES[0], ref, sr, ref_text, steps=8)
    a = DhVaaniVocoder().decode(mel)
    s = ort.InferenceSession(str(MODELS / "vocos-24k" / "vocos_24khz.onnx"), providers=["CPUExecutionProvider"])
    mag, x, yv = s.run(None, {"mels": mel[None]})
    win = np.hanning(N_FFT + 1)[:-1].astype(np.float32)  # periodic Hann
    b = np.clip(istft_same(mag[0] * (x[0] + 1j * yv[0]), win, N_FFT, HOP), -1, 1)
    n = min(len(a), len(b))
    corr = float(np.corrcoef(a[:n], b[:n])[0, 1])
    print(f"vocoder equivalence: len {len(a)} vs {len(b)}  pearson={corr:.5f}  "
          f"max_abs_diff={float(np.max(np.abs(a[:n] - b[:n]))):.5f}")


def main() -> None:
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    only = sys.argv[sys.argv.index("--only") + 1] if "--only" in sys.argv else None
    args = [a for a in args if a != only]
    ref_wav = Path(args[0]) if len(args) >= 2 else REF / "hi.wav"
    ref_txt = Path(args[1]) if len(args) >= 2 else REF / "hi.txt"
    ref, sr = load_wav(ref_wav)
    ref_text = ref_txt.read_text(encoding="utf-8").strip()
    print(f"ref={ref_wav.name} {len(ref) / sr:.1f}s text={ref_text!r}")
    rows: list[dict] = []
    if only in (None, "vocoder"):
        vocoder_equivalence(ref, sr, ref_text)
    if only in (None, "sherpa"):
        rows += run_sherpa(ref, sr, ref_text)
    if only in (None, "ort"):
        rows += run_ort(ref, sr, ref_text)
    for path in ("sherpa", "ort"):
        r8 = [r for r in rows if r["path"] == path and r["steps"] == 8]
        if r8:
            mc, ms = np.mean([r["cer"] for r in r8]), np.mean([r["sim"] for r in r8])
            print(f"SUMMARY {path} s=8: mean_cer={mc:.3f} mean_sim={ms:.3f} "
                  f"-> {'PASS' if mc < 0.35 and ms >= 0.5 else 'FAIL'}")


if __name__ == "__main__":
    main()
