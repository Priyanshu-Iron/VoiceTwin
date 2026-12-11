"""P0 spike 0.4 step 2 — DhVaani direct ONNX Runtime reference path (prototype of the Kotlin
fallback engine). Own port of the logic in Bbkblo/DhVaani-0.5-ONNX `dhvaani_torchfree.py`
(read, not executed):

- tokens: per character from tokens.txt (tab-separated; " " is a token); unknown chars dropped;
  a final "." is appended unless the text ends in ;:,.!?；：，。！？ (note: "।" is NOT in that set)
- prompt mel: zero-padded center STFT, periodic Hann (window + HTK fbank from mel_fb.npz),
  magnitude, log(clamp 1e-7), frames = (round(dur*sr) + 128) // 256; * feat_scale 0.1
- prompt RMS raised to 0.1 if lower; output scaled back by rms/0.1
- Euler flow matching: t = linspace(0,1,N+1); t = s*t/(1+(s-1)*t), s=t_shift=0.5;
  guidance is an input of fm_decoder (CFG inside the graph)
- vocoder: backbone -> linear head (1026) -> exp(mag clipped at log 100), phase -> ISTFT "same"
"""
from __future__ import annotations

import sys
import unicodedata
from pathlib import Path

import numpy as np
import onnxruntime as ort

sys.path.insert(0, str(Path(__file__).resolve().parent))
from common import MODELS, resample  # noqa: E402

DIR = MODELS / "dhvaani-onnx"
SR, N_FFT, HOP, FEAT_SCALE, TARGET_RMS = 24000, 1024, 256, 0.1, 0.1
END_PUNCT = set(";:,.!?；：，。！？")


def load_tokens(path: Path = DIR / "tokens.txt") -> dict[str, int]:
    t2i: dict[str, int] = {}
    for line in path.read_text(encoding="utf-8").split("\n"):
        if line:
            tok, tid = line.split("\t")
            t2i[tok] = int(tid)
    return t2i


def prepare_text(text: str) -> str:
    text = unicodedata.normalize("NFC", text).strip()
    if not text:
        return "."
    return text if text[-1] in END_PUNCT else text + "."


def dhvaani_tokenize(text: str, t2i: dict[str, int]) -> list[str]:
    """Token symbols (what sherpa's GenerationConfig.tokens wants). Unknown chars dropped+logged."""
    out, dropped = [], []
    for ch in prepare_text(text):
        (out if ch in t2i else dropped).append(ch)
    if dropped:
        print(f"  [tokenizer] dropped {sorted(set(dropped))!r}")
    return out


def session(name: str, threads: int = 4) -> ort.InferenceSession:
    so = ort.SessionOptions()
    so.intra_op_num_threads = threads
    so.inter_op_num_threads = 1
    return ort.InferenceSession(str(DIR / name), sess_options=so, providers=["CPUExecutionProvider"])


_mel = np.load(DIR / "mel_fb.npz")
FB, WIN = _mel["fb"].astype(np.float32), _mel["window"].astype(np.float32)


def fbank(wav: np.ndarray) -> np.ndarray:
    wp = np.pad(wav.astype(np.float32), (N_FFT // 2, N_FFT // 2))
    n = 1 + (len(wp) - N_FFT) // HOP
    frames = np.lib.stride_tricks.as_strided(wp, (n, N_FFT), (wp.strides[0] * HOP, wp.strides[0])).copy()
    logmel = np.log(np.clip(np.abs(np.fft.rfft(frames * WIN, axis=1)).astype(np.float32) @ FB, 1e-7, None))
    want = int((round(len(wav)) + HOP // 2) // HOP)
    if logmel.shape[0] >= want:
        return logmel[:want]
    return np.pad(logmel, ((0, want - logmel.shape[0]), (0, 0)), mode="edge")


def istft_same(spec: np.ndarray, window: np.ndarray, n_fft: int, hop: int) -> np.ndarray:
    """spec (n_fft//2+1, T) complex -> wave, Vocos padding='same'."""
    frames = np.fft.irfft(spec, n=n_fft, axis=0) * window[:, None]
    T = spec.shape[1]
    size = (T - 1) * hop + n_fft
    y, env = np.zeros(size, np.float32), np.zeros(size, np.float32)
    w2 = window**2
    for t in range(T):
        y[t * hop: t * hop + n_fft] += frames[:, t]
        env[t * hop: t * hop + n_fft] += w2
    pad = (n_fft - hop) // 2
    return y[pad: size - pad] / np.maximum(env[pad: size - pad], 1e-11)


class DhVaaniVocoder:
    def __init__(self) -> None:
        self.bb = session("vocoder_backbone.onnx")
        z = np.load(DIR / "vocos_head.npz")
        self.W, self.b = z["linear_weight"].astype(np.float32), z["linear_bias"].astype(np.float32)
        self.window = z["window"].astype(np.float32)

    def decode(self, mels: np.ndarray) -> np.ndarray:  # mels (100, T), already / feat_scale
        h = self.bb.run(None, {"mels": mels[None].astype(np.float32)})[0][0]  # (T, 512)
        x = (h @ self.W.T + self.b).T  # (1026, T)
        mag, p = np.split(x, 2, axis=0)
        mag = np.exp(np.clip(mag, None, np.log(1e2)))
        return np.clip(istft_same(mag * (np.cos(p) + 1j * np.sin(p)), self.window, N_FFT, HOP), -1, 1)


class DhVaaniOrt:
    def __init__(self, threads: int = 4) -> None:
        self.te = session("text_encoder_int8.onnx", threads)
        self.fm = session("fm_decoder_int8.onnx", threads)
        self.voc = DhVaaniVocoder()
        self.t2i = load_tokens()

    def ids(self, text: str) -> np.ndarray:
        return np.asarray([[self.t2i[c] for c in dhvaani_tokenize(text, self.t2i)]], dtype=np.int64)

    def mel(self, text: str, ref: np.ndarray, ref_sr: int, ref_text: str, steps: int = 8,
            guidance: float = 1.0, speed: float = 1.0, t_shift: float = 0.5, seed: int = 666
            ) -> tuple[np.ndarray, float]:
        """Returns (generated mel (100, T) before vocoder, prompt_rms)."""
        wav = resample(ref, ref_sr, SR)
        rms = float(np.sqrt(np.mean(wav**2)))
        if 0 < rms < TARGET_RMS:
            wav = wav * (TARGET_RMS / rms)
        prompt = (fbank(wav)[None] * FEAT_SCALE).astype(np.float32)
        plen = prompt.shape[1]
        cond = self.te.run(None, {"tokens": self.ids(text), "prompt_tokens": self.ids(ref_text),
                                  "prompt_features_len": np.array(plen, np.int64),
                                  "speed": np.array(speed, np.float32)})[0].astype(np.float32)
        _, n, d = cond.shape
        x = np.random.RandomState(seed).randn(1, n, d).astype(np.float32)
        speech = np.zeros_like(x)
        speech[:, : min(plen, n)] = prompt[:, : min(plen, n)]
        t = np.linspace(0, 1, steps + 1, dtype=np.float32)
        t = (t_shift * t / (1 + (t_shift - 1) * t)).astype(np.float32)
        for k in range(steps):
            v = self.fm.run(None, {"t": np.array(t[k], np.float32), "x": x, "text_condition": cond,
                                   "speech_condition": speech,
                                   "guidance_scale": np.array(guidance, np.float32)})[0]
            x = x + v * (t[k + 1] - t[k])
        return (x[0, plen:].T / FEAT_SCALE).astype(np.float32), rms

    def synth(self, text: str, ref: np.ndarray, ref_sr: int, ref_text: str, **kw) -> np.ndarray:
        mel, rms = self.mel(text, ref, ref_sr, ref_text, **kw)
        y = self.voc.decode(mel)
        if rms < TARGET_RMS:
            y = y * (rms / TARGET_RMS)
        return np.clip(y, -1, 1).astype(np.float32)
