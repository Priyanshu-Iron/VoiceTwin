"""Fetch a few Hindi test clips from Google FLEURS (CC-BY-4.0) for local testing.

FLEURS speakers volunteered recordings for speech research; clips are used only locally to test
ASR and cloning, never committed or shipped. Output (git-ignored):
  tools/.cache/datasets/fleurs-hi/clips/hi_<n>.wav (16 kHz mono PCM16 as in FLEURS) + hi_<n>.txt

Run: tools/.venv/Scripts/python -I tools/fetch_fleurs_hi.py [count]
"""
import csv
import sys
import tarfile
from pathlib import Path

from huggingface_hub import hf_hub_download

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "tools/.cache/datasets/fleurs-hi"
REPO, REV = "google/fleurs", "70bb2e84b976b7e960aa89f1c648e09c59f894dd"


def main(count: int) -> int:
    sys.stdout.reconfigure(encoding="utf-8")
    tsv = Path(hf_hub_download(REPO, "data/hi_in/dev.tsv", repo_type="dataset", revision=REV, local_dir=OUT))
    tgz = Path(hf_hub_download(REPO, "data/hi_in/audio/dev.tar.gz", repo_type="dataset", revision=REV, local_dir=OUT))
    rows = list(csv.reader(tsv.open(encoding="utf-8"), delimiter="\t", quoting=csv.QUOTE_NONE))
    # columns: id, file, raw transcription, normalized, phonemes, num_samples, gender
    seen_ids, picked = set(), []
    for r in rows:
        dur = int(r[5]) / 16000
        if r[0] in seen_ids or not 6.0 <= dur <= 14.0:
            continue
        seen_ids.add(r[0])
        picked.append(r)
        if len(picked) == count:
            break
    want = {r[1]: r for r in picked}
    clips = OUT / "clips"
    clips.mkdir(parents=True, exist_ok=True)
    n = 0
    with tarfile.open(tgz, "r:gz") as tf:
        for m in tf:
            name = Path(m.name).name
            if not m.isfile() or name not in want:
                continue  # regular files we asked for only; never extract paths from the archive
            r = want[name]
            n += 1
            data = tf.extractfile(m).read()
            (clips / f"hi_{n}.wav").write_bytes(data)
            (clips / f"hi_{n}.txt").write_text(r[2].strip(), encoding="utf-8")
            print(f"hi_{n}: {int(r[5]) / 16000:.1f}s {r[6]} | {r[2][:60]}")
    print(f"{n} clips in {clips}")
    return 0 if n else 1


if __name__ == "__main__":
    sys.exit(main(int(sys.argv[1]) if len(sys.argv) > 1 else 8))
