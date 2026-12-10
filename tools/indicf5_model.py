"""IndicF5 (F5-TTS v0 "Base") DiT and log-mel, re-implemented for ONNX export.

Written from reading ai4bharat/IndicF5's bundled f5_tts/model/{backbones/dit.py, modules.py, cfm.py} at
the pinned revision; that code is never imported or run here. Parameter names match the checkpoint so
`load_indicf5` can load it strictly. Notable v0 details reproduced on purpose:
  - rotary embedding (x-transformers style, interleaved pairs) is applied to the first 64 channels of the
    full q/k projection only, i.e. to head 0;
  - text ids are shifted by +1 (0 = filler) and the text gets sinusoidal positions + 4 ConvNeXt-V2 blocks;
  - CFG: the "null" pass zeroes both the audio cond and the text.
"""
from __future__ import annotations

import math
from pathlib import Path

import numpy as np
import torch
import torch.nn.functional as F
from torch import nn

DIM, DEPTH, HEADS, DIM_HEAD, FF_MULT, MEL, TEXT_DIM, CONV_LAYERS = 1024, 22, 16, 64, 2, 100, 512, 4
SR, N_FFT, HOP = 24_000, 1024, 256
CFG = 2.0


class TimeMlp(nn.Module):
    def __init__(self, dim: int, freq_dim: int = 256):
        super().__init__()
        self.freq_dim = freq_dim
        self.time_mlp = nn.Sequential(nn.Linear(freq_dim, dim), nn.SiLU(), nn.Linear(dim, dim))

    def forward(self, t: torch.Tensor) -> torch.Tensor:  # (b,) -> (b, dim)
        half = self.freq_dim // 2
        k = math.log(10000) / (half - 1)
        f = torch.exp(torch.arange(half, dtype=torch.float32) * -k)
        e = 1000.0 * t[:, None] * f[None, :]
        return self.time_mlp(torch.cat((e.sin(), e.cos()), dim=-1))


class GRN(nn.Module):
    def __init__(self, dim: int):
        super().__init__()
        self.gamma = nn.Parameter(torch.zeros(1, 1, dim))
        self.beta = nn.Parameter(torch.zeros(1, 1, dim))

    def forward(self, x):
        gx = torch.sqrt(torch.sum(x * x, dim=1, keepdim=True))  # L2 over the sequence axis
        nx = gx / (gx.mean(dim=-1, keepdim=True) + 1e-6)
        return self.gamma * (x * nx) + self.beta + x


class ConvNeXtV2Block(nn.Module):
    def __init__(self, dim: int, inner: int):
        super().__init__()
        self.dwconv = nn.Conv1d(dim, dim, kernel_size=7, padding=3, groups=dim)
        self.norm = nn.LayerNorm(dim, eps=1e-6)
        self.pwconv1 = nn.Linear(dim, inner)
        self.grn = GRN(inner)
        self.pwconv2 = nn.Linear(inner, dim)

    def forward(self, x):
        r = x
        x = self.dwconv(x.transpose(1, 2)).transpose(1, 2)
        x = self.pwconv2(self.grn(F.gelu(self.pwconv1(self.norm(x)))))
        return r + x


def freqs_cis(dim: int, end: int) -> torch.Tensor:
    f = 1.0 / (10000.0 ** (torch.arange(0, dim, 2)[: dim // 2].float() / dim))
    a = torch.outer(torch.arange(end).float(), f)
    return torch.cat([torch.cos(a), torch.sin(a)], dim=-1)


class TextEmbed(nn.Module):
    def __init__(self, num_embeds: int):
        super().__init__()
        self.text_embed = nn.Embedding(num_embeds + 1, TEXT_DIM)
        self.register_buffer("pos", freqs_cis(TEXT_DIM, 4096), persistent=False)
        self.text_blocks = nn.Sequential(*[ConvNeXtV2Block(TEXT_DIM, TEXT_DIM * 2) for _ in range(CONV_LAYERS)])

    def forward(self, shifted: torch.Tensor) -> torch.Tensor:  # (b, n) ids already +1, 0 = filler
        n = shifted.shape[1]
        return self.text_blocks(self.text_embed(shifted) + self.pos[:n][None])


class ConvPos(nn.Module):
    def __init__(self, dim: int, k: int = 31, groups: int = 16):
        super().__init__()
        self.conv1d = nn.Sequential(
            nn.Conv1d(dim, dim, k, groups=groups, padding=k // 2), nn.Mish(),
            nn.Conv1d(dim, dim, k, groups=groups, padding=k // 2), nn.Mish(),
        )

    def forward(self, x):
        return self.conv1d(x.transpose(1, 2)).transpose(1, 2)


class InputEmbed(nn.Module):
    def __init__(self):
        super().__init__()
        self.proj = nn.Linear(MEL * 2 + TEXT_DIM, DIM)
        self.conv_pos_embed = ConvPos(DIM)

    def forward(self, x, cond, text):
        x = self.proj(torch.cat((x, cond, text), dim=-1))
        return self.conv_pos_embed(x) + x


def rotate_half(x):  # interleaved pairs: (a, b) -> (-b, a)
    x = x.reshape(*x.shape[:-1], -1, 2)
    return torch.stack((-x[..., 1], x[..., 0]), dim=-1).flatten(-2)


def apply_rope(t, cos, sin):  # rotates the first 64 channels of the full projection only (v0)
    r, rest = t[..., :DIM_HEAD], t[..., DIM_HEAD:]
    return torch.cat((r * cos + rotate_half(r) * sin, rest), dim=-1)


class Attention(nn.Module):
    def __init__(self):
        super().__init__()
        inner = HEADS * DIM_HEAD
        self.to_q = nn.Linear(DIM, inner)
        self.to_k = nn.Linear(DIM, inner)
        self.to_v = nn.Linear(DIM, inner)
        self.to_out = nn.ModuleList([nn.Linear(inner, DIM)])

    def forward(self, x, cos, sin):
        b, n, _ = x.shape
        q = apply_rope(self.to_q(x), cos, sin)
        k = apply_rope(self.to_k(x), cos, sin)
        v = self.to_v(x)
        q, k, v = (z.view(b, n, HEADS, DIM_HEAD).transpose(1, 2) for z in (q, k, v))
        a = torch.softmax(torch.matmul(q, k.transpose(-1, -2)) * (DIM_HEAD ** -0.5), dim=-1)
        o = torch.matmul(a, v).transpose(1, 2).reshape(b, n, HEADS * DIM_HEAD)
        return self.to_out[0](o)


class AdaNorm(nn.Module):
    def __init__(self, chunks: int):
        super().__init__()
        self.linear = nn.Linear(DIM, DIM * chunks)

    def forward(self, t):
        return self.linear(F.silu(t))


class FF(nn.Module):
    def __init__(self):
        super().__init__()
        inner = DIM * FF_MULT
        self.ff = nn.Sequential(nn.Sequential(nn.Linear(DIM, inner), nn.GELU(approximate="tanh")), nn.Identity(), nn.Linear(inner, DIM))

    def forward(self, x):
        return self.ff(x)


class Block(nn.Module):
    def __init__(self):
        super().__init__()
        self.attn_norm = AdaNorm(6)
        self.attn = Attention()
        self.ff = FF()

    def forward(self, x, t, cos, sin):
        shift_msa, scale_msa, gate_msa, shift_mlp, scale_mlp, gate_mlp = torch.chunk(self.attn_norm(t), 6, dim=1)
        norm = F.layer_norm(x, (DIM,), eps=1e-6) * (1 + scale_msa[:, None]) + shift_msa[:, None]
        x = x + gate_msa[:, None] * self.attn(norm, cos, sin)
        norm = F.layer_norm(x, (DIM,), eps=1e-6) * (1 + scale_mlp[:, None]) + shift_mlp[:, None]
        return x + gate_mlp[:, None] * self.ff(norm)


class DiT(nn.Module):
    def __init__(self, num_embeds: int):
        super().__init__()
        self.time_embed = TimeMlp(DIM)
        self.text_embed = TextEmbed(num_embeds)
        self.input_embed = InputEmbed()
        inv = 1.0 / (10000 ** (torch.arange(0, DIM_HEAD, 2).float() / DIM_HEAD))
        self.register_buffer("inv_freq", inv, persistent=False)
        self.transformer_blocks = nn.ModuleList([Block() for _ in range(DEPTH)])
        self.norm_out = AdaNorm(2)
        self.proj_out = nn.Linear(DIM, MEL)

    def forward(self, x, cond, shifted_text, t):
        """x, cond (b, n, 100); shifted_text (b, n) ids+1 with 0 filler; t (b,)."""
        n = x.shape[1]
        te = self.time_embed(t)
        h = self.input_embed(x, cond, self.text_embed(shifted_text))
        f = torch.outer(torch.arange(n, dtype=torch.float32), self.inv_freq)
        f = torch.stack((f, f), dim=-1).flatten(-2)  # (n, 64): f0 f0 f1 f1 ...
        cos, sin = f.cos()[None], f.sin()[None]
        for blk in self.transformer_blocks:
            h = blk(h, te, cos, sin)
        scale, shift = torch.chunk(self.norm_out(te), 2, dim=1)
        h = F.layer_norm(h, (DIM,), eps=1e-6) * (1 + scale[:, None]) + shift[:, None]
        return self.proj_out(h)


class CfgStep(nn.Module):
    """One CFG velocity evaluation: v = pred + (pred - null) * 2, both passes in one batch of 2."""

    def __init__(self, dit: DiT):
        super().__init__()
        self.dit = dit

    def forward(self, x, cond, text, t):
        shifted = text + 1  # -1 padding -> 0 filler, as TextEmbedding does
        x2 = torch.cat((x, x), dim=0)
        c2 = torch.cat((cond, torch.zeros_like(cond)), dim=0)
        s2 = torch.cat((shifted, torch.zeros_like(shifted)), dim=0)
        t2 = torch.cat((t, t), dim=0)
        pred, null = torch.chunk(self.dit(x2, c2, s2, t2), 2, dim=0)
        return pred + (pred - null) * CFG


def htk_fbank(n_freqs: int = N_FFT // 2 + 1, n_mels: int = MEL, sr: int = SR) -> np.ndarray:
    """torchaudio.functional.melscale_fbanks(norm=None, mel_scale="htk", f_min=0, f_max=sr/2): (n_freqs, n_mels)."""
    all_f = np.linspace(0, sr // 2, n_freqs)
    hz2mel = lambda f: 2595.0 * np.log10(1.0 + f / 700.0)
    mel2hz = lambda m: 700.0 * (10 ** (m / 2595.0) - 1.0)
    f_pts = mel2hz(np.linspace(hz2mel(0.0), hz2mel(sr / 2), n_mels + 2))
    f_diff = f_pts[1:] - f_pts[:-1]
    slopes = f_pts[None, :] - all_f[:, None]
    down = -slopes[:, :-2] / f_diff[:-1]
    up = slopes[:, 2:] / f_diff[1:]
    return np.maximum(0.0, np.minimum(down, up))


class LogMel(nn.Module):
    """Vocos-style log-mel: (1, N) float32 -> (1, N/256+1, 100) float32.

    Frames are cut exactly by an identity-kernel conv; the windowed DFT, magnitude and mel projection then
    run as float64 MatMuls. A float32 conv-DFT was off by 2e-3 on quiet bins (and ORT's STFT op by 2e-2)."""

    def __init__(self):
        super().__init__()
        n = torch.arange(N_FFT, dtype=torch.float64)
        win = 0.5 - 0.5 * torch.cos(2 * math.pi * n / N_FFT)  # periodic Hann
        k = torch.arange(N_FFT // 2 + 1, dtype=torch.float64)[None, :]
        ang = 2 * math.pi * n[:, None] * k / N_FFT
        self.register_buffer("eye", torch.eye(N_FFT)[:, None, :], persistent=False)  # (1024, 1, 1024)
        self.register_buffer("cr", torch.cos(ang) * win[:, None], persistent=False)  # (1024, 513) float64
        self.register_buffer("ci", -torch.sin(ang) * win[:, None], persistent=False)
        self.register_buffer("fb", torch.from_numpy(htk_fbank()), persistent=False)  # (513, 100) float64

    def forward(self, audio):
        x = F.pad(audio[:, None, :], (N_FFT // 2, N_FFT // 2), mode="reflect")
        frames = F.conv1d(x, self.eye, stride=HOP).transpose(1, 2).double()  # (1, T, 1024), exact copies
        re = torch.matmul(frames, self.cr)
        im = torch.matmul(frames, self.ci)
        mel = torch.matmul(torch.sqrt(re * re + im * im), self.fb)
        return torch.log(torch.clamp(mel, min=1e-5)).float()


def reference_mel(audio: torch.Tensor) -> torch.Tensor:
    """torchaudio MelSpectrogram(power=1, center, reflect, htk, norm=None) + log clamp, via torch.stft, in
    float64: float32 FFT rounding alone moves near-silent bins (log-mel ~ -10) by up to 0.04."""
    a = audio.double()
    spec = torch.stft(a, N_FFT, HOP, N_FFT, window=torch.hann_window(N_FFT, dtype=torch.float64), center=True,
                      pad_mode="reflect", normalized=False, onesided=True, return_complex=True).abs()
    mel = torch.matmul(spec.transpose(-1, -2), torch.from_numpy(htk_fbank()))
    return torch.log(torch.clamp(mel, min=1e-5))


def load_vocab(path: Path) -> dict[str, int]:
    """Same as f5_tts get_tokenizer('custom'): line i (without its newline) -> i."""
    with open(path, encoding="utf-8", newline="") as f:
        return {line[:-1]: i for i, line in enumerate(f)}


DROP_PREFIXES = ("vocoder.", "mel_spec.")


def remap(key: str) -> str | None:
    for p in ("ema_model.", "_orig_mod.", "transformer."):
        if key.startswith(p):
            key = key[len(p):]
    if key.startswith(DROP_PREFIXES) or key in ("initted", "step") or key.endswith(("rotary_embed.inv_freq",)):
        return None
    return key


def load_indicf5(safetensors: Path, vocab_size: int) -> DiT:
    from safetensors.torch import load_file

    raw = load_file(str(safetensors))
    sd, dropped = {}, []
    for k, v in raw.items():
        nk = remap(k)
        if nk is None:
            dropped.append(k)
        else:
            sd[nk] = v.float()
    model = DiT(vocab_size)
    inv = [v for k, v in raw.items() if k.endswith("rotary_embed.inv_freq")]
    if len(inv) != 1 or not torch.allclose(inv[0].float(), model.inv_freq, rtol=1e-6):
        raise SystemExit("checkpoint rotary inv_freq differs from the re-implementation")
    missing, unexpected = model.load_state_dict(sd, strict=False)
    print(f"loaded {len(sd)} DiT tensors; dropped {len(dropped)} (vocoder/mel/rotary buffers)")
    if missing or unexpected:
        raise SystemExit(f"checkpoint mismatch:\n missing={missing[:20]}\n unexpected={unexpected[:20]}")
    return model.eval()
