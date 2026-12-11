"""Export IndicF5 to the VoiceTwin `indicf5-hi` import pack (PC only; gated weights stay local).

Usage: tools/.venv/Scripts/python.exe -I tools/export_indicf5.py [--skip-step]

Inputs : tools/.cache/models/indicf5-hf/  (tools/fetch.py indicf5-hf, uses your cached `hf auth login`)
Outputs: tools/.cache/models/indicf5-hi/{indicf5_mel.onnx, indicf5_step_int8.onnx, vocab.txt}
         + indicf5_step.onnx (fp32, desktop reference only; not part of the pack)

Checks printed (and failing the run if violated):
  mel graph vs float64 torch.stft reference   max abs < 1e-3 on bins > 1e-4 (spec §10), < 1e-2 on near-silent bins
  step graph (fp32 ONNX) vs PyTorch module    max abs < 1e-3
  int8 vs fp32 step                           relative error reported
Then make the pack with tools/make_pack.py indicf5-hi tools/.cache/models/indicf5-hi <out.zip>.
Never redistribute the pack: IndicF5 weights are licensed to you only.
"""
from __future__ import annotations

import argparse
import hashlib
import shutil
import sys
from pathlib import Path

import numpy as np
import onnxruntime as ort
import torch

sys.path.insert(0, str(Path(__file__).resolve().parent))
from indicf5_model import CfgStep, LogMel, MEL, load_indicf5, load_vocab, reference_mel  # noqa: E402

ROOT = Path(__file__).resolve().parent / ".cache" / "models"
SRC = ROOT / "indicf5-hf"
OUT = ROOT / "indicf5-hi"
OPSET = 17


def sha(p: Path) -> str:
    h = hashlib.sha256()
    with p.open("rb") as f:
        for c in iter(lambda: f.read(1 << 20), b""):
            h.update(c)
    return h.hexdigest()


def test_audio() -> np.ndarray:
    import soundfile as sf
    from scipy.signal import resample_poly

    clip = ROOT.parent / "datasets" / "fleurs-hi" / "clips" / "hi_1.wav"
    x, sr = sf.read(clip, dtype="float32", always_2d=True)
    x = x.mean(axis=1)
    if sr != 24000:
        g = np.gcd(sr, 24000)
        x = resample_poly(x, 24000 // g, sr // g).astype(np.float32)
    return x[: 24000 * 5]


def export_mel() -> Path:
    path = OUT / "indicf5_mel.onnx"
    m = LogMel().eval()
    dummy = torch.zeros(1, 24000)
    torch.onnx.export(m, (dummy,), str(path), input_names=["audio"], output_names=["mel"],
                      dynamic_axes={"audio": {1: "n"}, "mel": {1: "frames"}}, opset_version=OPSET, dynamo=False)
    x = test_audio()
    got = ort.InferenceSession(str(path), providers=["CPUExecutionProvider"]).run(None, {"audio": x[None]})[0]
    ref = reference_mel(torch.from_numpy(x)[None]).numpy()
    d = np.abs(got - ref)
    speech = ref > np.log(1e-4)
    err, err_quiet = float(d[speech].max()), float(d.max())
    print(f"mel parity vs float64 torch.stft: shape {got.shape} (expect frames={len(x) // 256 + 1}) "
          f"max abs {err:.2e} (bins > 1e-4), {err_quiet:.2e} (all, incl. near-silent)")
    if got.shape != (1, len(x) // 256 + 1, MEL) or err >= 1e-3 or err_quiet >= 1e-2:
        raise SystemExit("mel parity FAILED")
    return path


def export_step() -> tuple[Path, Path]:
    from onnxruntime.quantization import QuantType, quantize_dynamic

    vocab = load_vocab(SRC / "checkpoints" / "vocab.txt")
    dit = load_indicf5(SRC / "model.safetensors", len(vocab))
    step = CfgStep(dit).eval()
    fp32 = OUT / "indicf5_step.onnx"
    n = 300
    g = torch.Generator().manual_seed(0)
    x = torch.randn(1, n, MEL, generator=g)
    cond = torch.randn(1, n, MEL, generator=g) * 0.5
    cond[:, 200:] = 0
    text = torch.full((1, n), -1, dtype=torch.long)
    text[0, :80] = torch.randint(1, len(vocab), (80,), generator=g)
    t = torch.tensor([0.3])
    with torch.no_grad():
        torch.onnx.export(step, (x, cond, text, t), str(fp32), input_names=["x", "cond", "text", "t"], output_names=["v"],
                          dynamic_axes={"x": {1: "n"}, "cond": {1: "n"}, "text": {1: "n"}, "v": {1: "n"}},
                          opset_version=OPSET, dynamo=False)
        ref = step(x, cond, text, t).numpy()
    feeds = {"x": x.numpy(), "cond": cond.numpy(), "text": text.numpy(), "t": t.numpy()}
    got = ort.InferenceSession(str(fp32), providers=["CPUExecutionProvider"]).run(None, feeds)[0]
    err = float(np.abs(got - ref).max())
    print(f"step parity fp32: max abs {err:.2e} (|v| max {np.abs(ref).max():.2f})")
    if err >= 1e-3:
        raise SystemExit("step parity FAILED")
    int8 = OUT / "indicf5_step_int8.onnx"
    quantize_dynamic(str(fp32), str(int8), weight_type=QuantType.QInt8, op_types_to_quantize=["MatMul"])
    q = ort.InferenceSession(str(int8), providers=["CPUExecutionProvider"]).run(None, feeds)[0]
    rel = float(np.linalg.norm(q - ref) / np.linalg.norm(ref))
    print(f"int8 vs fp32 step: relative L2 error {rel:.3f}")
    return fp32, int8


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--skip-step", action="store_true", help="mel graph and vocab only")
    a = ap.parse_args()
    OUT.mkdir(parents=True, exist_ok=True)
    files = [export_mel()]
    shutil.copyfile(SRC / "checkpoints" / "vocab.txt", OUT / "vocab.txt")
    files.append(OUT / "vocab.txt")
    if not a.skip_step:
        files.append(export_step()[1])
    for f in files:
        print(f"{f.name}\t{sha(f)}\t{f.stat().st_size}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
