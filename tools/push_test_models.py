"""Push the ASR/VAD/speaker and TTS packs and test clips to a device for instrumented tests.

Run: tools/.venv/Scripts/python -I tools/push_test_models.py --serial emulator-5554

Device layout: /data/local/tmp/voicetwin/<packId>/<file>   (same paths as the manifest)
               /data/local/tmp/voicetwin/test/{en.wav,en.txt,en2.wav,hi.wav,hi.txt}
Test clips are 16 kHz mono PCM16. Nothing here is committed: the Hindi clip is the user's own
recording (tools/spike/ref/hi.wav) if present, else a FLEURS Hindi clip (tools/fetch_fleurs_hi.py),
else DhVaani's gated sample with a desktop Whisper-small transcript (parity check only).
"""
import argparse
import math
import subprocess
import sys
import tempfile
from pathlib import Path

import numpy as np
import soundfile as sf
from scipy.signal import resample_poly

ROOT = Path(__file__).resolve().parents[1]
CACHE = ROOT / "tools/.cache/models"
ADB = "D:/Android/Sdk/platform-tools/adb.exe"
DEV = "/data/local/tmp/voicetwin"

PACKS = {
    "silero-vad": ["silero_vad.onnx"],
    "asr-omni": [f"sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-v2-int8-2026-02-05/{x}" for x in ("model.int8.onnx", "tokens.txt")],
    "spk-wespeaker": ["wespeaker_en_voxceleb_resnet34_LM.onnx"],
    "zipvoice-en": [f"sherpa-onnx-zipvoice-distill-int8-zh-en-emilia/{x}"
                    for x in ("encoder.int8.onnx", "decoder.int8.onnx", "tokens.txt", "lexicon.txt")] + ["lexicon-en-us.txt"],
    "vocos-24k": ["vocos_24khz.onnx"],
    "audioseal": ["audioseal-16bit-generator.onnx", "audioseal-16bit-detector.onnx"],
    # Gated: copied from the local cache to the test device only, never committed or redistributed.
    "dhvaani-hi": ["text_encoder_int8.onnx", "fm_decoder_int8.onnx", "tokens.txt"],
    # Gated, exported locally by tools/export_indicf5.py; test device only.
    "indicf5-hi": ["indicf5_mel.onnx", "indicf5_step_int8.onnx", "vocab.txt"],
}
# Device path "<pack>/<file>" -> local cache path, where the cache layout differs from the pack.
SOURCES = {
    "zipvoice-en/lexicon-en-us.txt": CACHE / "lexicon-en-us/lexicon-en-us.txt",
    **{f"dhvaani-hi/{f}": CACHE / "dhvaani-onnx" / f for f in ("text_encoder_int8.onnx", "fm_decoder_int8.onnx", "tokens.txt")},
}
TINY_WAVS = CACHE / "whisper-tiny/sherpa-onnx-whisper-tiny/test_wavs"


def adb(serial: str, *args: str) -> None:
    subprocess.run([ADB, "-s", serial, *args], check=True, stdout=subprocess.DEVNULL)


def to16k(src: Path, dst: Path) -> None:
    x, sr = sf.read(src, dtype="float64", always_2d=True)
    x = x.mean(axis=1)
    if sr != 16000:
        g = math.gcd(sr, 16000)
        x = resample_poly(x, 16000 // g, sr // g)
    sf.write(dst, np.clip(x, -1, 1), 16000, subtype="PCM_16")


def desktop_transcript_hi(wav16: Path) -> str:
    import sherpa_onnx

    d = CACHE / "whisper-small/sherpa-onnx-whisper-small"
    rec = sherpa_onnx.OfflineRecognizer.from_whisper(
        encoder=str(d / "small-encoder.int8.onnx"), decoder=str(d / "small-decoder.int8.onnx"),
        tokens=str(d / "small-tokens.txt"), language="hi", task="transcribe", num_threads=4)
    x, sr = sf.read(wav16, dtype="float32")
    s = rec.create_stream()
    s.accept_waveform(sr, x)
    rec.decode_stream(s)
    return s.result.text.strip()


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--serial", required=True)
    a = ap.parse_args()
    for pack, files in PACKS.items():
        for f in files:
            src = SOURCES.get(f"{pack}/{f}", CACHE / pack / f)
            if not src.is_file():
                print(f"missing {src}: run tools/fetch.py {pack}", file=sys.stderr)
                return 1
            adb(a.serial, "shell", "mkdir", "-p", f"{DEV}/{pack}/{Path(f).parent.as_posix()}")
            adb(a.serial, "push", str(src), f"{DEV}/{pack}/{f}")
            print("pushed", pack, f)
    adb(a.serial, "shell", "mkdir", "-p", f"{DEV}/test")
    trans = dict(line.split(" ", 1) for line in (TINY_WAVS / "trans.txt").read_text().splitlines() if " " in line)
    with tempfile.TemporaryDirectory() as tmp:
        t = Path(tmp)
        (t / "en.txt").write_text(trans["0.wav"].strip(), encoding="utf-8")
        to16k(TINY_WAVS / "0.wav", t / "en.wav")
        to16k(TINY_WAVS / "1.wav", t / "en2.wav")
        user_hi = ROOT / "tools/spike/ref/hi.wav"
        if user_hi.is_file() and (ROOT / "tools/spike/ref/hi.txt").is_file():
            to16k(user_hi, t / "hi.wav")
            (t / "hi.txt").write_text((ROOT / "tools/spike/ref/hi.txt").read_text(encoding="utf-8").strip(), encoding="utf-8")
            print("hindi clip: user recording")
        elif (fl := ROOT / "tools/.cache/datasets/fleurs-hi/clips/hi_1.wav").is_file():
            to16k(fl, t / "hi.wav")
            (t / "hi.txt").write_text(fl.with_suffix(".txt").read_text(encoding="utf-8").strip(), encoding="utf-8")
            print("hindi clip: FLEURS hi_1 (CC-BY-4.0) with its transcript")
        else:
            to16k(CACHE / "dhvaani-hf/samples/hindi.wav", t / "hi.wav")
            (t / "hi.txt").write_text(desktop_transcript_hi(t / "hi.wav"), encoding="utf-8")
            print("hindi clip: DhVaani sample + desktop whisper-small transcript")
        for name in ("en.wav", "en.txt", "en2.wav", "hi.wav", "hi.txt"):
            adb(a.serial, "push", str(t / name), f"{DEV}/test/{name}")
    adb(a.serial, "shell", "chmod", "-R", "a+rX", DEV)
    print("done")
    return 0


if __name__ == "__main__":
    sys.exit(main())
