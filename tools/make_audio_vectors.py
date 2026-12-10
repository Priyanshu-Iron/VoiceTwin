"""Reference vectors for core/audio's Resampler: scipy.signal.resample_poly (default kaiser 5.0).

Run: tools/.venv/Scripts/python -I tools/make_audio_vectors.py
Writes core/audio/src/test/resources/resample_vectors.json (committed).
"""
import json
import math
from pathlib import Path

import numpy as np
from scipy.signal import resample_poly

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "core/audio/src/test/resources/resample_vectors.json"
CASES = [(48000, 24000), (48000, 16000), (24000, 16000), (16000, 24000), (44100, 16000)]


def main() -> None:
    rng = np.random.default_rng(0)
    t = np.arange(4800) / 48000.0
    x = 0.5 * np.sin(2 * np.pi * 440 * t) + 0.3 * np.sin(2 * np.pi * 7000 * t) + 0.05 * rng.standard_normal(4800)
    cases = []
    for fr, to in CASES:
        g = math.gcd(fr, to)
        y = resample_poly(x, to // g, fr // g)
        cases.append({"from": fr, "to": to, "output": [round(float(v), 7) for v in y]})
    OUT.write_text(json.dumps({"input": [round(float(v), 7) for v in x], "cases": cases}), encoding="utf-8")
    print(f"wrote {OUT} ({OUT.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
