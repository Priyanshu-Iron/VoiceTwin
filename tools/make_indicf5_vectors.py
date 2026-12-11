"""Test vectors for the Kotlin IndicF5 tokenizer/duration and the Vocos ISTFT.

Usage: tools/.venv/Scripts/python.exe -I tools/make_indicf5_vectors.py
Writes text/src/test/resources/indicf5_vectors.json (only the vocab entries the cases use) and
core/audio/src/test/resources/istft_vectors.json. Cross-checks the character rule against jieba when
it is installed (pip install jieba==0.42.1).
"""
from __future__ import annotations

import json
import sys
from pathlib import Path

import numpy as np
import torch

TOOLS = Path(__file__).resolve().parent
ROOT = TOOLS.parent
sys.path.insert(0, str(TOOLS))
from indicf5_ref import PACK, TRANS, chars, duration, istft, normalize_ref, schedule, token_ids  # noqa: E402
from indicf5_model import load_vocab  # noqa: E402

REFS = ["अभी भी यह स्पष्ट नहीं है।", "नमस्ते. ", "Hello world.", "यह परीक्षण है", "OK"]
GENS = [
    "आज मौसम बहुत अच्छा है।",
    "मेरा phone नंबर 9876 है।",
    "ये Wi-Fi का password: abc123 है; ठीक?",
    "“डॉ. शर्मा” ने कहा 'OK' bro",
    "test.com पर 50% off! 3.14",
    "ज़्यादा क़ीमत 😀 ॐ",
]


def jieba_check() -> None:
    try:
        import jieba
        import logging
    except ImportError:
        print("jieba not installed: skipping the cross-check")
        return
    jieba.setLogLevel(logging.ERROR)
    for text in GENS + REFS:
        out: list[str] = []
        for seg in jieba.cut(text.translate(TRANS)):
            b = len(seg.encode("utf-8"))
            if b == len(seg):
                if out and b > 1 and out[-1] not in " :'\"":
                    out.append(" ")
            out.extend(seg)
        assert out == chars(text), (text, out, chars(text))
    print("jieba cross-check: OK")


def main() -> int:
    jieba_check()
    vocab = load_vocab(PACK / "vocab.txt")
    cases, used = [], set()
    for i, gen in enumerate(GENS):
        ref = REFS[i % len(REFS)]
        norm = normalize_ref(ref)
        ids = token_ids(norm, gen, vocab)
        used.update(chars(norm + gen))
        ref_samples = 24000 * (3 + i) + 77 * i
        for speed in (1.0, 0.8):
            rf, cl, total = duration(ref_samples, norm, gen, speed, len(ids))
            cases.append(dict(ref=ref, gen=gen, normRef=norm, ids=ids, refSamples=ref_samples, speed=speed,
                              refFrames=rf, condLen=cl, total=total))
    # clamp case: a long text on a long reference
    long_gen = "भारत एक विशाल देश है। " * 120
    norm = normalize_ref(REFS[0])
    ids = token_ids(norm, long_gen, vocab)
    used.update(chars(norm + long_gen))
    rf, cl, total = duration(24000 * 15, norm, long_gen, 1.0, len(ids))
    cases.append(dict(ref=REFS[0], gen=long_gen, normRef=norm, ids=ids, refSamples=24000 * 15, speed=1.0,
                      refFrames=rf, condLen=cl, total=total))
    sub = {c: vocab[c] for c in sorted(used) if c in vocab}
    out = dict(vocab=sub, cases=cases, schedules={str(s): schedule(s).tolist() for s in (4, 8, 16, 32)})
    p = ROOT / "text/src/test/resources/indicf5_vectors.json"
    p.write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")
    print(f"wrote {p} ({len(cases)} cases, {len(sub)} vocab entries)")

    rng = np.random.default_rng(7)
    frames = 9
    mag = np.exp(rng.normal(-2, 1.0, (513, frames))).astype(np.float32)
    ph = rng.uniform(-np.pi, np.pi, (513, frames))
    cos, sin = np.cos(ph).astype(np.float32), np.sin(ph).astype(np.float32)
    y = istft(mag, cos, sin)
    q = ROOT / "core/audio/src/test/resources/istft_vectors.json"
    q.parent.mkdir(parents=True, exist_ok=True)
    q.write_text(json.dumps(dict(frames=frames, mag=mag.ravel().tolist(), cos=cos.ravel().tolist(),
                                 sin=sin.ravel().tolist(), out=y.tolist())), encoding="utf-8")
    print(f"wrote {q} (frames={frames}, out={len(y)} samples)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
