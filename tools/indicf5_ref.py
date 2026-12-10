"""Desktop reference for the IndicF5 pack: the exact algorithm the Kotlin engine implements.

Usage: tools/.venv/Scripts/python.exe -I tools/indicf5_ref.py [--steps 8 16] [--fp32] [--seed 0]
Clones FLEURS hi_1 (CC-BY-4.0, tools/fetch_fleurs_hi.py) and prints CER (Omnilingual judge), speaker
similarity and RTF per sentence; WAVs go to tools/spike/out/indicf5_*.wav (git-ignored).
"""
from __future__ import annotations

import argparse
import math
import re
import sys
import time
from pathlib import Path

import numpy as np
import onnxruntime as ort
import torch

TOOLS = Path(__file__).resolve().parent
sys.path.insert(0, str(TOOLS))
sys.path.insert(0, str(TOOLS / "spike"))
from indicf5_model import load_vocab  # noqa: E402

PACK = TOOLS / ".cache" / "models" / "indicf5-hi"
VOCOS = TOOLS / ".cache" / "models" / "vocos-24k" / "vocos_24khz.onnx"
HOP, MAX_FRAMES, TARGET_RMS, SWAY = 256, 4096, 0.1, -1.0
ASCII_RUN = re.compile(r"[A-Za-z0-9]+(?:\.[0-9]+)?%?")  # jieba finalseg re_skip
TRANS = str.maketrans({";": ",", "“": '"', "”": '"', "‘": "'", "’": "'"})

SENTENCES = [
    "आज मौसम बहुत अच्छा है।",
    "मेरी ट्रेन सात बजकर तीस मिनट पर निकलेगी।",
    "भारत एक विशाल देश है जहाँ अनेक भाषाएँ बोली जाती हैं और हर राज्य की अपनी अलग संस्कृति तथा परंपराएँ हैं।",
]


def normalize_ref(ref_text: str) -> str:
    """preprocess_ref_audio_text + infer_batch_process ref_text rules."""
    t = ref_text.strip()
    if not t.endswith(". ") and not t.endswith("。"):
        t = t + " " if t.endswith(".") else t + ". "
    if len(t[-1].encode("utf-8")) == 1:
        t += " "
    return t


def chars(text: str) -> list[str]:
    """convert_char_to_pinyin for non-Han text: jieba yields runs of [A-Za-z0-9]+(.digits)?%? whole and every
    other character alone; a run longer than 1 gets a " " before it unless the previous char is in ' :\\'"'."""
    out: list[str] = []
    i = 0
    text = text.translate(TRANS)
    while i < len(text):
        m = ASCII_RUN.match(text, i)
        if m:
            seg = m.group(0)
            if out and len(seg) > 1 and out[-1] not in " :'\"":
                out.append(" ")
            out.extend(seg)
            i = m.end()
        else:
            out.append(text[i])
            i += 1
    return out


def token_ids(ref_norm: str, gen_text: str, vocab: dict[str, int]) -> list[int]:
    return [vocab.get(c, 0) for c in chars(ref_norm + gen_text)]


def duration(ref_samples: int, ref_norm: str, gen_text: str, speed: float, n_tokens: int) -> tuple[int, int, int]:
    """(ref_frames, cond_len, total_frames)."""
    ref_frames = ref_samples // HOP
    total = ref_frames + int(ref_frames / len(ref_norm.encode("utf-8")) * len(gen_text.encode("utf-8")) / speed)
    cond_len = max(ref_samples // HOP + 1, n_tokens)
    return ref_frames, cond_len, min(max(total, cond_len + 1), MAX_FRAMES)


def schedule(steps: int) -> np.ndarray:
    t = np.linspace(0, 1, steps + 1, dtype=np.float32)
    return (t + SWAY * (np.cos(np.pi / 2 * t) - 1 + t)).astype(np.float32)


def istft(mag: np.ndarray, cos: np.ndarray, sin: np.ndarray) -> np.ndarray:
    """Vocos ISTFTHead(padding="center"): torch.istft of mag·(cos + i·sin). Inputs (513, frames)."""
    s = torch.from_numpy(mag * cos) + 1j * torch.from_numpy(mag * sin)
    return torch.istft(s, 1024, 256, 1024, window=torch.hann_window(1024), center=True).numpy()


class IndicF5:
    def __init__(self, fp32: bool = False, threads: int = 4):
        o = ort.SessionOptions()
        o.intra_op_num_threads = threads
        p = ["CPUExecutionProvider"]
        self.mel = ort.InferenceSession(str(PACK / "indicf5_mel.onnx"), o, providers=p)
        self.step = ort.InferenceSession(str(PACK / ("indicf5_step.onnx" if fp32 else "indicf5_step_int8.onnx")), o, providers=p)
        self.vocos = ort.InferenceSession(str(VOCOS), o, providers=p)
        self.vocab = load_vocab(PACK / "vocab.txt")

    def synth(self, ref24: np.ndarray, ref_text: str, gen_text: str, steps: int, speed: float = 1.0, seed: int = 0) -> np.ndarray:
        rms = float(np.sqrt(np.mean(ref24 ** 2)))
        ref = ref24 * (TARGET_RMS / rms) if rms < TARGET_RMS else ref24
        ref_norm = normalize_ref(ref_text)
        ids = token_ids(ref_norm, gen_text, self.vocab)
        ref_frames, cond_len, total = duration(len(ref), ref_norm, gen_text, speed, len(ids))
        mel = self.mel.run(None, {"audio": ref[None].astype(np.float32)})[0][0]  # (N/256+1, 100)
        cond = np.zeros((total, 100), np.float32)
        cond[: min(len(mel), total)] = mel[:total]
        cond[cond_len:] = 0  # frames past the cond mask are zero (cond is zero-padded anyway)
        text = np.full((total,), -1, np.int64)
        text[: min(len(ids), total)] = ids[:total]
        x = np.random.default_rng(seed).standard_normal((total, 100)).astype(np.float32)
        ts = schedule(steps)
        for k in range(steps):
            v = self.step.run(None, {"x": x[None], "cond": cond[None], "text": text[None], "t": ts[k:k + 1]})[0][0]
            x = x + (ts[k + 1] - ts[k]) * v
        x[:cond_len] = cond[:cond_len]
        gen = x[ref_frames:]  # (frames, 100)
        mag, c, s = self.vocos.run(None, {"mels": gen.T[None].astype(np.float32)})
        y = istft(mag[0], c[0], s[0])
        return y * (rms / TARGET_RMS) if rms < TARGET_RMS else y


def main() -> int:
    from common import cer, load_wav, resample, save_wav, speaker_sim, transcribe, OUT  # noqa: E402

    ap = argparse.ArgumentParser()
    ap.add_argument("--steps", type=int, nargs="+", default=[8, 16])
    ap.add_argument("--fp32", action="store_true")
    ap.add_argument("--seed", type=int, default=0)
    a = ap.parse_args()
    clip = TOOLS / ".cache" / "datasets" / "fleurs-hi" / "clips" / "hi_1.wav"
    x, sr = load_wav(clip)
    ref24 = resample(x, sr, 24000).astype(np.float32)
    ref_text = clip.with_suffix(".txt").read_text(encoding="utf-8").strip()
    eng = IndicF5(fp32=a.fp32)
    tag = "fp32" if a.fp32 else "int8"
    rows = []
    for steps in a.steps:
        for i, text in enumerate(SENTENCES, 1):
            t0 = time.perf_counter()
            y = eng.synth(ref24, ref_text, text, steps, seed=a.seed)
            dt = time.perf_counter() - t0
            save_wav(OUT / f"indicf5_{tag}_s{steps}_{i}.wav", y, 24000)
            hyp = transcribe(y, 24000, "hi")
            row = dict(steps=steps, n=i, rtf=dt / (len(y) / 24000), cer=cer(hyp, text), sim=speaker_sim(y, 24000, x, sr))
            rows.append(row)
            print(f"{tag} s={steps:<2} n={i} dur={len(y) / 24000:.2f}s rtf={row['rtf']:.2f} cer={row['cer']:.3f} "
                  f"sim={row['sim']:.3f}", flush=True)
    for steps in a.steps:
        r = [w for w in rows if w["steps"] == steps]
        print(f"{tag} s={steps}: mean CER {np.mean([w['cer'] for w in r]):.3f} sim {np.mean([w['sim'] for w in r]):.3f} "
              f"RTF {np.mean([w['rtf'] for w in r]):.2f}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
