"""P0 spike 0.5 — AudioSeal round trip with the residual-upsample scheme from the design (§8.5).

24 kHz clip -> 16 kHz copy -> pad to x320 -> generator residual -> crop -> upsample residual
to 24 kHz -> add to the ORIGINAL 24 kHz audio -> clip. Detect on a 16 kHz resample.

Usage: python -I tools/spike/audioseal_rt.py [clip24k.wav]   (default: out/en_s4_1.wav)
"""
from __future__ import annotations

import sys
from pathlib import Path

import numpy as np
import onnxruntime as ort

sys.path.insert(0, str(Path(__file__).resolve().parent))
from common import MODELS, OUT, load_wav, resample, save_wav  # noqa: E402

MSG = 0xA5C3
HOP = 320


def bits_of(v: int) -> np.ndarray:
    return np.array([[(v >> (15 - i)) & 1 for i in range(16)]], dtype=np.int64)


def value_of(bits: np.ndarray) -> int:
    return int("".join(str(int(b)) for b in bits), 2)


def pad320(x: np.ndarray) -> np.ndarray:
    return np.pad(x, (0, (-len(x)) % HOP))


def sess(name: str) -> ort.InferenceSession:
    return ort.InferenceSession(str(MODELS / "audioseal" / name), providers=["CPUExecutionProvider"])


def embed(x24: np.ndarray, gen: ort.InferenceSession) -> tuple[np.ndarray, float]:
    x16 = resample(x24, 24000, 16000)
    n16 = len(x16)
    wm16 = gen.run(None, {"audio": pad320(x16)[None, None, :], "message": bits_of(MSG)})[0][0, 0, :n16]
    wm24 = resample(wm16, 16000, 24000)[: len(x24)]
    wm24 = np.pad(wm24, (0, len(x24) - len(wm24)))
    y = np.clip(x24 + wm24, -1.0, 1.0).astype(np.float32)
    snr = 10 * np.log10(np.sum(x24**2) / (np.sum(wm24**2) + 1e-12))
    return y, float(snr)


def detect(x24: np.ndarray, det: ort.InferenceSession) -> tuple[float, int]:
    x16 = pad320(resample(x24, 24000, 16000))
    prob, bits = det.run(None, {"audio": x16[None, None, :]})
    p = float(prob[0].mean())
    decoded = (bits[0].mean(axis=-1) > 0).astype(int)
    return p, value_of(decoded)


def main() -> None:
    src = Path(sys.argv[1]) if len(sys.argv) > 1 else OUT / "en_s4_1.wav"
    x, sr = load_wav(src)
    assert sr == 24000, sr
    gen, det = sess("audioseal-16bit-generator.onnx"), sess("audioseal-16bit-detector.onnx")
    y, snr = embed(x, gen)
    save_wav(OUT / "wm.wav", y, sr)                    # 16-bit PCM re-encode
    y16bit, _ = load_wav(OUT / "wm.wav")
    p_wm, m_wm = detect(y, det)
    p_pcm, m_pcm = detect(y16bit, det)
    p_clean, m_clean = detect(x, det)
    print(f"source={src.name} dur={len(x) / sr:.2f}s residual_snr={snr:.1f} dB")
    print(f"watermarked float : p={p_wm:.3f} msg=0x{m_wm:04X} match={m_wm == MSG}")
    print(f"watermarked pcm16 : p={p_pcm:.3f} msg=0x{m_pcm:04X} match={m_pcm == MSG}")
    print(f"clean             : p={p_clean:.3f} msg=0x{m_clean:04X}")
    ok = p_wm >= 0.9 and m_wm == MSG and p_pcm >= 0.9 and m_pcm == MSG and p_clean < 0.5
    print("PASS" if ok else "FAIL")


if __name__ == "__main__":
    main()
