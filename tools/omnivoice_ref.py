"""P8 spike: OmniVoice (k2-fsa) voice cloning on the desktop, from the community bidirectional ONNX export.

Re-implements OmniVoice's masked-diffusion generation (`omnivoice/models/omnivoice.py` at the commit
pinned in tools/.cache/src/omnivoice/COMMIT, Apache-2.0; read, not executed) over
Emerald7664/OmniVoice-Onnx-bidirectional@8e7eecb (int4 backbone + components).

Evaluates the same FLEURS hi_1 reference and sentences as tools/indicf5_ref.py (CER by the Omnilingual
judge, WeSpeaker similarity, RTF), plus English with the LibriSpeech clip used for ZipVoice in P0.

Usage: tools/.venv/Scripts/python.exe -I tools/omnivoice_ref.py [--steps 16 32] [--threads 4] [--lang hi en]
"""
from __future__ import annotations

import argparse
import math
import sys
import time
import unicodedata
from pathlib import Path

import numpy as np
import onnxruntime as ort

TOOLS = Path(__file__).resolve().parent
sys.path.insert(0, str(TOOLS))
sys.path.insert(0, str(TOOLS / "spike"))
from indicf5_ref import SENTENCES as HI_SENTENCES  # noqa: E402

PACK = TOOLS / ".cache" / "models" / "omnivoice-onnx"
C, VOCAB, MASK, HOP24, RATE = 8, 1025, 1024, 960, 24000  # 8 codebooks, 25 frames/s at 24 kHz
# The P0 ZipVoice sentences (tools/spike/zipvoice_en.py), for a like-for-like English comparison.
EN_SENTENCES = [
    "Good morning, how are you today?",
    "The quick brown fox jumps over the lazy dog while the children watch from the garden.",
    "My train leaves at seven thirty, so I will be home by nine.",
]
# OmniVoiceGenerationConfig defaults
GUIDANCE, T_SHIFT, LAYER_PENALTY, POS_TEMP = 2.0, 0.1, 5.0, 5.0


def time_steps(n: int, shift: float = T_SHIFT) -> np.ndarray:
    t = np.linspace(0.0, 1.0, n + 1)
    return shift * t / (1 + (shift - 1) * t)


def schedule(total: int, steps: int) -> list[int]:
    """Slots committed per step: ceil(total·Δt), the last step takes the rest."""
    ts, rem, out = time_steps(steps), total, []
    for s in range(steps):
        k = rem if s == steps - 1 else min(math.ceil(total * (ts[s + 1] - ts[s])), rem)
        out.append(int(k))
        rem -= int(k)
    return out


def spoken_weight(text: str) -> int:
    """Duration proxy: letters and digits, ignoring combining marks, spaces and punctuation."""
    return sum(1 for ch in text if unicodedata.category(ch)[0] in "LN")


def target_frames(text: str, ref_text: str, ref_frames: int, speed: float = 1.0) -> int:
    """RuleDurationEstimator's shape (ratio to the reference, power boost under 50 frames) on a simpler weight."""
    est = spoken_weight(text) / max(spoken_weight(ref_text), 1) * ref_frames
    if est < 50:
        est = 50 * (est / 50) ** (1 / 3)
    return max(1, int(est / speed))


def log_softmax(x: np.ndarray) -> np.ndarray:
    m = x.max(-1, keepdims=True)
    return x - m - np.log(np.exp(x - m).sum(-1, keepdims=True))


class OmniVoice:
    def __init__(self, threads: int = 4):
        from tokenizers import Tokenizer

        o = ort.SessionOptions()
        o.intra_op_num_threads = threads
        o.log_severity_level = 3
        s = lambda p: ort.InferenceSession(str(PACK / p), o, providers=["CPUExecutionProvider"])  # noqa: E731
        self.llm = s("int4/llm_decoder.onnx")
        self.embed = s("components/audio_embeddings_encoder.onnx")
        self.heads = s("components/audio_heads_decoder.onnx")
        self.vocoder = s("components/higgs_decoder.onnx")
        self.acoustic = s("components/acoustic_encoder.onnx")
        self.semantic = s("components/semantic_encoder.onnx")
        self.quantizer = s("components/quantizer_encoder.onnx")
        self.tok = Tokenizer.from_file(str(PACK / "tokenizer.json"))

    # -- reference -----------------------------------------------------------------------------
    def encode_ref(self, wav24: np.ndarray) -> np.ndarray:
        """Higgs audio tokenizer encode → codes (8, frames)."""
        from common import resample

        wav24 = wav24[: len(wav24) // HOP24 * HOP24].astype(np.float32)
        wav16 = resample(wav24, RATE, 16000).astype(np.float32)
        ac = self.acoustic.run(["acoustic_features"], {"waveform_24k": wav24[None, None].astype(np.float16)})[0]
        se = self.semantic.run(["semantic_features"], {"waveform_16k": wav16[None].astype(np.float16)})[0]
        n = min(ac.shape[-1], se.shape[-1])
        codes = self.quantizer.run(["codes"], {"acoustic_features": ac[..., :n], "semantic_features": se[..., :n]})[0]
        return codes[:, 0, :]

    # -- prompt --------------------------------------------------------------------------------
    def ids(self, text: str) -> list[int]:
        return self.tok.encode(text, add_special_tokens=False).ids

    def prompt(self, text: str, ref_text: str, lang: str | None, ref_codes: np.ndarray, frames: int):
        style = "<|denoise|>" + f"<|lang_start|>{lang or 'None'}<|lang_end|><|instruct_start|>None<|instruct_end|>"
        full = " ".join(f"{ref_text.strip()} {text.strip()}".split())
        head = self.ids(style) + self.ids(f"<|text_start|>{full}<|text_end|>")
        n_head, n_ref = len(head), ref_codes.shape[1]
        ids = np.full((1, C, n_head + n_ref + frames), MASK, dtype=np.int64)
        ids[0, :, :n_head] = np.asarray(head)[None, :]
        ids[0, :, n_head:n_head + n_ref] = ref_codes
        audio = np.zeros((1, ids.shape[2]), dtype=bool)
        audio[0, n_head:] = True
        return ids, audio

    def logits(self, ids: np.ndarray, audio: np.ndarray) -> np.ndarray:
        emb = self.embed.run(["inputs_embeds"], {"input_ids": ids, "audio_mask": audio})[0]
        s = ids.shape[2]
        hid = self.llm.run(["hidden_states"], {"inputs_embeds": emb, "attention_mask": np.ones((1, 1, s, s), dtype=bool)})[0]
        return self.heads.run(["logits"], {"hidden_states": hid})[0]  # (1, 8, S, 1025)

    # -- generation ----------------------------------------------------------------------------
    def synth(self, ref24: np.ndarray, ref_text: str, text: str, steps: int, lang: str | None, seed: int = 0):
        rng = np.random.default_rng(seed)
        rms = float(np.sqrt(np.mean(ref24 ** 2)))
        if 0 < rms < 0.1:
            ref24 = ref24 * (0.1 / rms)
        ref_codes = self.encode_ref(ref24)
        if ref_text.strip()[-1:] not in ".!?।":
            ref_text = ref_text.strip() + "."
        frames = target_frames(text, ref_text, ref_codes.shape[1])
        cond_ids, cond_audio = self.prompt(text, ref_text, lang, ref_codes, frames)
        unc_ids, unc_audio = cond_ids[:, :, -frames:].copy(), np.ones((1, frames), dtype=bool)
        tokens = np.full((C, frames), MASK, dtype=np.int64)
        layer = np.arange(C)[:, None] * LAYER_PENALTY
        for k in schedule(frames * C, steps):
            c = log_softmax(self.logits(cond_ids, cond_audio)[0, :, -frames:, :])
            u = log_softmax(self.logits(unc_ids, unc_audio)[0])
            lp = log_softmax(c + GUIDANCE * (c - u))
            lp[..., MASK] = -np.inf
            pred, score = lp.argmax(-1), lp.max(-1) - layer
            g = rng.random(score.shape)
            score = score / POS_TEMP - np.log(-np.log(g + 1e-10) + 1e-10)
            score[tokens != MASK] = -np.inf
            if k > 0:
                idx = np.argpartition(-score.ravel(), k - 1)[:k]
                flat = tokens.ravel()
                flat[idx] = pred.ravel()[idx]
            cond_ids[0, :, -frames:] = tokens
            unc_ids[0] = tokens
        wav = self.vocoder.run(["waveform_24k"], {"codes": tokens[:, None, :]})[0][0, 0]
        return wav * (rms / 0.1) if 0 < rms < 0.1 else wav


def main() -> int:
    from common import cer, load_wav, resample, save_wav, speaker_sim, transcribe, OUT

    sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser()
    ap.add_argument("--steps", type=int, nargs="+", default=[16, 32])
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--lang", nargs="+", default=["hi", "en"])
    ap.add_argument("--seed", type=int, default=0)
    a = ap.parse_args()
    t0 = time.perf_counter()
    eng = OmniVoice(a.threads)
    print(f"load {time.perf_counter() - t0:.1f} s", flush=True)
    refs = {
        "hi": (TOOLS / ".cache" / "datasets" / "fleurs-hi" / "clips" / "hi_1.wav", HI_SENTENCES),
        "en": (TOOLS / ".cache" / "models" / "whisper-tiny" / "sherpa-onnx-whisper-tiny" / "test_wavs" / "0.wav", EN_SENTENCES),
    }
    for lang in a.lang:
        clip, sentences = refs[lang]
        x, sr = load_wav(clip)
        ref24 = resample(x, sr, RATE).astype(np.float32)
        if lang == "hi":
            ref_text = clip.with_suffix(".txt").read_text(encoding="utf-8").strip()
        else:
            trans = dict(line.split(" ", 1) for line in (clip.parent / "trans.txt").read_text().splitlines() if " " in line)
            ref_text = trans[clip.name].strip().lower()
        for steps in a.steps:
            rows = []
            for i, text in enumerate(sentences, 1):
                t1 = time.perf_counter()
                y = eng.synth(ref24, ref_text, text, steps, lang, seed=a.seed)
                dt = time.perf_counter() - t1
                save_wav(OUT / f"omnivoice_{lang}_s{steps}_{i}.wav", y, RATE)
                hyp = transcribe(y, RATE, lang)
                row = dict(rtf=dt / (len(y) / RATE), cer=cer(hyp, text), sim=speaker_sim(y, RATE, x, sr))
                rows.append(row)
                print(f"{lang} s={steps:<2} n={i} dur={len(y) / RATE:.2f}s rtf={row['rtf']:.2f} cer={row['cer']:.3f} "
                      f"sim={row['sim']:.3f}", flush=True)
            print(f"{lang} s={steps}: mean CER {np.mean([r['cer'] for r in rows]):.3f} "
                  f"sim {np.mean([r['sim'] for r in rows]):.3f} RTF {np.mean([r['rtf'] for r in rows]):.2f}", flush=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
