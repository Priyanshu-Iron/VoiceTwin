"""Writes text/src/test/resources/dhvaani_vectors.json: DhVaani tokenizer reference outputs.

Uses dhvaani_tokenize from tools/spike/dhvaani_ort.py with the locally cached (gated) tokens.txt.
Only the characters the cases need go into the JSON, never the full vocabulary.
Usage: python -I tools/make_text_vectors.py
"""
from __future__ import annotations

import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "tools" / "spike"))
from dhvaani_ort import dhvaani_tokenize, load_tokens  # noqa: E402

CASES = [
    "आज मौसम बहुत अच्छा है।",
    "मेरी ट्रेन सात बजकर तीस मिनट पर निकलेगी",
    "क़लम और ज़मीन",
    "नमस्ते, Rahul! How are you?",
    "मेरा phone नंबर 98 है",
    "हाँ… ठीक है 🙂",
    "राम",
    "",
]
EXTRA_UNKNOWN = "🙂"  # must stay out of the vocab subset


def main() -> None:
    t2i = load_tokens()
    cases = [{"text": t, "tokens": dhvaani_tokenize(t, t2i)} for t in CASES]
    used = sorted({tok for c in cases for tok in c["tokens"]})
    assert not set(EXTRA_UNKNOWN) & set(used)
    out = ROOT / "text/src/test/resources/dhvaani_vectors.json"
    out.write_text(json.dumps({"vocab": used, "cases": cases}, ensure_ascii=False, indent=1), encoding="utf-8")
    print(f"wrote {out} ({len(cases)} cases, {len(used)} vocab chars)")


if __name__ == "__main__":
    main()
