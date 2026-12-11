"""Vendor sherpa-onnx's Android AAR (ONNX Runtime statically linked) as a local Maven repo.

Usage: tools/.venv/Scripts/python.exe -I tools/fetch_sherpa_aar.py

Writes third_party/m2/com/k2fsa/sherpa-onnx-static/<v>/sherpa-onnx-static-<v>.{aar,pom}
(git-ignored). The SHA-256 is pinned below; a mismatch aborts and deletes the download.
"""
from __future__ import annotations

import hashlib
import sys
import urllib.request
from pathlib import Path

VERSION = "2.0.4"
URL = (f"https://github.com/k2-fsa/sherpa-onnx/releases/download/v{VERSION}/"
       f"sherpa-onnx-static-link-onnxruntime-{VERSION}.aar")
# Pinned 2026-12-10; matches the digest GitHub publishes for this release asset.
SHA256 = "0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087"

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "third_party" / "m2" / "com" / "k2fsa" / "sherpa-onnx-static" / VERSION
POM = f"""<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>com.k2fsa</groupId>
  <artifactId>sherpa-onnx-static</artifactId>
  <version>{VERSION}</version>
  <packaging>aar</packaging>
</project>
"""


def main() -> int:
    OUT.mkdir(parents=True, exist_ok=True)
    aar = OUT / f"sherpa-onnx-static-{VERSION}.aar"
    if not aar.exists():
        part = aar.with_suffix(".aar.part")
        urllib.request.urlretrieve(URL, part)
        part.replace(aar)
    got = hashlib.sha256(aar.read_bytes()).hexdigest()
    if SHA256 == "PIN_ME":
        print(f"NOT PINNED. sha256={got}  -> put this in SHA256 after checking the release page")
        return 1
    if got != SHA256:
        aar.unlink()
        print(f"SHA-256 MISMATCH: expected {SHA256}, got {got}; deleted")
        return 1
    (OUT / f"sherpa-onnx-static-{VERSION}.pom").write_text(POM, encoding="utf-8")
    print(f"ok {aar.relative_to(ROOT)} sha256={got}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
