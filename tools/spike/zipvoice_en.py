"""P0 spike 0.3 — ZipVoice-EN cloning via sherpa-onnx 2.0.4 (API as in
python-api-examples/test-offline-tts-zipvoice-lexicon.py).

Usage: python -I tools/spike/zipvoice_en.py [ref_wav ref_txt]   (default: tools/spike/ref/en.wav/.txt)
"""
from __future__ import annotations

import sys
import time
from pathlib import Path

import numpy as np
import sherpa_onnx

sys.path.insert(0, str(Path(__file__).resolve().parent))
from common import MODELS, OUT, REF, cer, load_wav, save_wav, speaker_sim, transcribe  # noqa: E402

SENTENCES = [
    "Good morning, how are you today?",
    "The quick brown fox jumps over the lazy dog while the children watch from the garden.",
    "My train leaves at seven thirty, so I will be home by nine.",
]


def make_tts() -> sherpa_onnx.OfflineTts:
    d = MODELS / "zipvoice-en" / "sherpa-onnx-zipvoice-distill-int8-zh-en-emilia"
    cfg = sherpa_onnx.OfflineTtsConfig(
        model=sherpa_onnx.OfflineTtsModelConfig(
            zipvoice=sherpa_onnx.OfflineTtsZipvoiceModelConfig(
                tokens=str(d / "tokens.txt"),
                encoder=str(d / "encoder.int8.onnx"),
                decoder=str(d / "decoder.int8.onnx"),
                vocoder=str(MODELS / "vocos-24k" / "vocos_24khz.onnx"),
                lexicon=f"{d / 'lexicon.txt'},{MODELS / 'lexicon-en-us' / 'lexicon-en-us.txt'}",
            ),
            num_threads=4,
        ),
    )
    assert cfg.validate(), cfg
    return sherpa_onnx.OfflineTts(cfg)


def main() -> None:
    ref_wav = Path(sys.argv[1]) if len(sys.argv) > 2 else REF / "en.wav"
    ref_txt = Path(sys.argv[2]) if len(sys.argv) > 2 else REF / "en.txt"
    ref, sr = load_wav(ref_wav)
    ref_text = ref_txt.read_text(encoding="utf-8").strip()
    tts = make_tts()
    print(f"ref={ref_wav.name} ({len(ref) / sr:.1f}s)  tts_sr={tts.sample_rate}")
    warm = sherpa_onnx.GenerationConfig(); warm.reference_audio = ref.tolist(); warm.reference_sample_rate = sr
    warm.reference_text = ref_text; warm.num_steps = 4; tts.generate("Warm up.", warm)
    print("steps  n  rtf    cer    sim   text")
    for steps in (4, 8):
        for i, text in enumerate(SENTENCES, 1):
            g = sherpa_onnx.GenerationConfig()
            g.reference_audio = ref.tolist()
            g.reference_sample_rate = sr
            g.reference_text = ref_text
            g.num_steps = steps
            t0 = time.perf_counter()
            audio = tts.generate(text, g)
            dt = time.perf_counter() - t0
            y = audio.samples
            assert len(y) > 0, "no audio"
            save_wav(OUT / f"en_s{steps}_{i}.wav", y, audio.sample_rate)
            y = np.asarray(y, dtype=np.float32)
            hyp = transcribe(y, audio.sample_rate, "en")
            rtf = dt / (len(y) / audio.sample_rate)
            print(f"{steps:>5} {i:>2}  {rtf:.3f}  {cer(hyp, text):.3f}  "
                  f"{speaker_sim(y, audio.sample_rate, ref, sr):.3f}  {hyp!r}")


if __name__ == "__main__":
    main()
