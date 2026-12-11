"""Print the model-pack licence table (Markdown) from the app manifest, for README.md.

Usage: tools/.venv/Scripts/python.exe -I tools/licence_table.py
"""
from __future__ import annotations

import json
import sys
from pathlib import Path

MANIFEST = Path(__file__).resolve().parents[1] / "core/models/src/main/resources/manifest.json"


def table() -> str:
    packs = json.loads(MANIFEST.read_text(encoding="utf-8"))["packs"]
    rows = ["| Pack | What it does | Licence | Gated | Non-commercial | How you get it |", "|---|---|---|---|---|---|"]
    for p in packs:
        size = sum(f["size"] for f in p["files"]) / 1e6
        how = "Import pack (you build it)" if p["importOnly"] else f"In-app download ({size:.0f} MB on disk)"
        rows.append(f"| `{p['id']}` | {p['title']} | [{p['license']}]({p['licenseUrl']}) | "
                    f"{'yes' if p['gated'] else 'no'} | {'yes' if p['nonCommercial'] else 'no'} | {how} |")
    return "\n".join(rows)


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    print(table())
    sys.exit(0)
