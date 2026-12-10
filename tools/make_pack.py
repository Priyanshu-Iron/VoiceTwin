"""Build an import pack (zip) for a gated model, for VoiceTwin's "Import pack…" button.

Usage: tools/.venv/Scripts/python.exe -I tools/make_pack.py <packId> <srcDir> <out.zip>

Takes exactly the files the app manifest lists for <packId> from <srcDir>, checks each SHA-256
against the manifest, and writes them plus pack.json into <out.zip>. The app re-verifies on import.
Never redistribute the resulting zip: gated weights are licensed to you only.
"""
from __future__ import annotations

import hashlib
import json
import sys
import zipfile
from pathlib import Path

MANIFEST = Path(__file__).resolve().parents[1] / "core/models/src/main/resources/manifest.json"


def main(pack_id: str, src: Path, out: Path) -> int:
    packs = {p["id"]: p for p in json.loads(MANIFEST.read_text(encoding="utf-8"))["packs"]}
    entry = packs.get(pack_id)
    if entry is None or not entry["importOnly"]:
        print(f"{pack_id!r} is not an import-only pack. Import-only: "
              f"{[p for p, e in packs.items() if e['importOnly']]}")
        return 2
    for f in entry["files"]:
        path = src / f["path"]
        if not path.is_file():
            print(f"missing {path}")
            return 1
        got = hashlib.sha256(path.read_bytes()).hexdigest()
        if got != f["sha256"]:
            print(f"checksum mismatch {f['path']}: {got} != {f['sha256']}")
            return 1
    out.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(out, "w", compression=zipfile.ZIP_STORED) as z:  # onnx barely compresses
        z.writestr("pack.json", json.dumps({"id": pack_id, "version": 1}))
        for f in entry["files"]:
            z.write(src / f["path"], arcname=f["path"])
    print(f"wrote {out} ({out.stat().st_size / 1e6:.1f} MB, {len(entry['files'])} files)")
    return 0


if __name__ == "__main__":
    if len(sys.argv) != 4:
        print(__doc__)
        sys.exit(2)
    sys.exit(main(sys.argv[1], Path(sys.argv[2]), Path(sys.argv[3])))
