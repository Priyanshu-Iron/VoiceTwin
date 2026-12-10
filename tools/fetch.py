"""Download model packs into tools/.cache/models/<packId>/ and print SHA-256 + size per file.

Usage:  tools/.venv/Scripts/python.exe -I tools/fetch.py <packId> [<packId> ...]

- HTTP downloads resume from a .part file (Range request); a server that ignores Range restarts.
- .tar.bz2 archives are extracted after rejecting links, devices and escaping paths.
- HF repos are pinned to a commit. Gated repos use the token cached by `hf auth login`
  (never pass a token on the command line).
"""
from __future__ import annotations

import hashlib
import sys
import tarfile
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent / ".cache" / "models"
GH = "https://github.com/k2-fsa/sherpa-onnx/releases/download"

URL_PACKS: dict[str, list[str]] = {
    "zipvoice-en": [f"{GH}/tts-models/sherpa-onnx-zipvoice-distill-int8-zh-en-emilia.tar.bz2"],
    "vocos-24k": [f"{GH}/vocoder-models/vocos_24khz.onnx"],
    "lexicon-en-us": [f"{GH}/tts-models/lexicon-en-us.txt"],
    "whisper-tiny": [f"{GH}/asr-models/sherpa-onnx-whisper-tiny.tar.bz2"],
    "whisper-small": [f"{GH}/asr-models/sherpa-onnx-whisper-small.tar.bz2"],
    "asr-omni": [f"{GH}/asr-models/sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-v2-int8-2026-02-05.tar.bz2"],
    "silero-vad": [f"{GH}/asr-models/silero_vad.onnx"],
    "spk-wespeaker": [f"{GH}/speaker-recongition-models/wespeaker_en_voxceleb_resnet34_LM.onnx"],
}

# repo_id, pinned revision, allow_patterns (None = everything)
HF_PACKS: dict[str, tuple[str, str, list[str] | None]] = {
    "audioseal": ("thapaee/audioseal-onnx", "6c6ee967b2bec8304ead3145389301c8231dee26", None),
    "dhvaani-onnx": (
        "Bbkblo/DhVaani-0.5-ONNX",
        "597cd20e44e85910fdb086d04c074cdc313a1a80",
        ["README.md", "dhvaani_torchfree.py", "model.json", "tokens.txt", "mel_fb.npz",
         "text_encoder_int8.onnx", "fm_decoder_int8.onnx", "vocoder_backbone.onnx", "vocos_head.npz"],
    ),
    # Gated. Weights (model.safetensors) only fetched if the P0 fallback needs a re-export.
    "dhvaani-hf": (
        "ARTPARK-IISc/DhVaani-0.5",
        "582a342b3eb310f973a8e0af06798b453234b6ab",
        ["README.md", "config.json", "model.json", "tokens.txt", "samples/*", "_backend/**", "*.py"],
    ),
    "indicf5-hf": ("ai4bharat/IndicF5", "fb652a96e508091045890dae5bb99fe511facbcf", None),
    # P8 spike only (desktop): community bidirectional ONNX export of k2-fsa/OmniVoice (weights CC-BY-NC;
    # Higgs Audio v2 codec under the Boson community licence). int4 backbone + components, about 760 MB.
    "omnivoice-onnx": (
        "Emerald7664/OmniVoice-Onnx-bidirectional",
        "8e7eecb11967356bf19676fd3ce9835fc0ca6f80",
        ["README.md", "int4/*", "components/*", "tokenizer.json", "tokenizer_config.json"],
    ),
}


def sha256_of(p: Path) -> str:
    h = hashlib.sha256()
    with p.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def http_download(url: str, dest: Path) -> Path:
    if dest.exists():
        return dest
    part = dest.with_name(dest.name + ".part")
    have = part.stat().st_size if part.exists() else 0
    req = urllib.request.Request(url, headers={"User-Agent": "voicetwin-tools"})
    if have:
        req.add_header("Range", f"bytes={have}-")
    with urllib.request.urlopen(req, timeout=60) as r:
        mode = "ab" if (have and r.status == 206) else "wb"
        total = int(r.headers.get("Content-Length", 0)) + (have if mode == "ab" else 0)
        done = have if mode == "ab" else 0
        with part.open(mode) as f:
            while chunk := r.read(1 << 20):
                f.write(chunk)
                done += len(chunk)
                if total:
                    print(f"\r  {dest.name}: {done * 100 // total}%", end="", flush=True)
    print()
    part.replace(dest)
    return dest


def safe_extract(t: tarfile.TarFile, out: Path) -> None:
    """Python 3.11.0 has no extraction filters: allow only regular files/dirs inside `out`."""
    root = out.resolve()
    members = []
    for m in t.getmembers():
        target = (root / m.name).resolve()
        if not (m.isfile() or m.isdir()) or (target != root and root not in target.parents):
            raise ValueError(f"unsafe tar member: {m.name!r}")
        members.append(m)
    t.extractall(out, members=members)


def fetch_url_pack(pack: str) -> Path:
    out = ROOT / pack
    out.mkdir(parents=True, exist_ok=True)
    for url in URL_PACKS[pack]:
        name = url.rsplit("/", 1)[1]
        if not name.endswith(".tar.bz2"):
            http_download(url, out / name)
        else:
            (ROOT / "_dl").mkdir(parents=True, exist_ok=True)
            arc = http_download(url, ROOT / "_dl" / name)
            print(f"  archive {name} sha256={sha256_of(arc)} size={arc.stat().st_size}")
            marker = out / ".extracted"
            if not marker.exists():
                with tarfile.open(arc, "r:bz2") as t:
                    safe_extract(t, out)
                marker.touch()
    return out


def fetch_hf_pack(pack: str) -> Path:
    from huggingface_hub import snapshot_download

    repo, rev, allow = HF_PACKS[pack]
    out = ROOT / pack
    snapshot_download(repo_id=repo, revision=rev, local_dir=out, allow_patterns=allow)
    return out


def main(packs: list[str]) -> int:
    unknown = [p for p in packs if p not in URL_PACKS and p not in HF_PACKS]
    if unknown or not packs:
        print(f"unknown/none: {unknown}. known: {sorted([*URL_PACKS, *HF_PACKS])}")
        return 2
    for pack in packs:
        print(f"[{pack}]")
        out = fetch_url_pack(pack) if pack in URL_PACKS else fetch_hf_pack(pack)
        for f in sorted(p for p in out.rglob("*") if p.is_file() and ".cache" not in p.relative_to(out).parts
                        and p.name != ".extracted"):
            print(f"  {f.relative_to(out).as_posix()}  sha256={sha256_of(f)}  size={f.stat().st_size}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
