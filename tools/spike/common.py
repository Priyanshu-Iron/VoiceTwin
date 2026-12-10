"""Shared helpers for the P0 desktop spikes (throwaway, not app code)."""
from __future__ import annotations

import functools
import sys
import unicodedata
from pathlib import Path

import jiwer
import numpy as np
import sherpa_onnx
import soundfile as sf
from scipy.signal import resample_poly

sys.stdout.reconfigure(encoding="utf-8")  # -I ignores PYTHONIOENCODING
sys.stderr.reconfigure(encoding="utf-8")

TOOLS = Path(__file__).resolve().parents[1]
MODELS = TOOLS / ".cache" / "models"
SPIKE = Path(__file__).resolve().parent
REF = SPIKE / "ref"
OUT = SPIKE / "out"


def load_wav(path: Path | str) -> tuple[np.ndarray, int]:
    x, sr = sf.read(str(path), dtype="float32", always_2d=True)
    return np.ascontiguousarray(x[:, 0]), int(sr)


def save_wav(path: Path | str, x: np.ndarray, sr: int) -> None:
    Path(path).parent.mkdir(parents=True, exist_ok=True)
    sf.write(str(path), np.asarray(x, dtype=np.float32), sr, subtype="PCM_16")


def resample(x: np.ndarray, sr_in: int, sr_out: int) -> np.ndarray:
    if sr_in == sr_out:
        return x.astype(np.float32)
    g = np.gcd(sr_in, sr_out)
    return resample_poly(x, sr_out // g, sr_in // g).astype(np.float32)


@functools.cache
def _extractor() -> sherpa_onnx.SpeakerEmbeddingExtractor:
    cfg = sherpa_onnx.SpeakerEmbeddingExtractorConfig(
        model=str(MODELS / "spk-wespeaker" / "wespeaker_en_voxceleb_resnet34_LM.onnx"), num_threads=4)
    assert cfg.validate(), cfg
    return sherpa_onnx.SpeakerEmbeddingExtractor(cfg)


def _embed(x: np.ndarray, sr: int) -> np.ndarray:
    ex = _extractor()
    s = ex.create_stream()
    s.accept_waveform(sample_rate=sr, waveform=x)
    s.input_finished()
    assert ex.is_ready(s)
    return np.asarray(ex.compute(s), dtype=np.float32)


def speaker_sim(a: np.ndarray, sr_a: int, b: np.ndarray, sr_b: int) -> float:
    ea, eb = _embed(a, sr_a), _embed(b, sr_b)
    return float(ea @ eb / (np.linalg.norm(ea) * np.linalg.norm(eb) + 1e-9))


@functools.cache
def _whisper(size: str, lang: str) -> sherpa_onnx.OfflineRecognizer:
    d = MODELS / f"whisper-{size}" / f"sherpa-onnx-whisper-{size}"
    return sherpa_onnx.OfflineRecognizer.from_whisper(
        encoder=str(d / f"{size}-encoder.int8.onnx"), decoder=str(d / f"{size}-decoder.int8.onnx"),
        tokens=str(d / f"{size}-tokens.txt"), language=lang, task="transcribe", num_threads=4)


def transcribe(x: np.ndarray, sr: int, lang: str) -> str:
    rec = _whisper("small", lang)  # judge: small for both (tiny mis-scores numbers)
    s = rec.create_stream()
    s.accept_waveform(sr, x)
    rec.decode_stream(s)
    return s.result.text.strip()


def norm_text(t: str) -> str:
    t = unicodedata.normalize("NFC", t).lower()
    t = "".join(" " if unicodedata.category(c).startswith("P") or c in "।॥" else c for c in t)
    return " ".join(t.split())


def cer(hyp: str, ref: str) -> float:
    h, r = norm_text(hyp), norm_text(ref)
    return float(jiwer.cer(r, h)) if r else float(bool(h))
