"""Clone a voice with Habibi-TTS and synthesize Iraqi sentences.

Usage: tts_worker.py jobs.json out_dir
jobs.json: {"ref_audio", "ref_text", "models": ["IRQ", "Unified"], "texts": [...]}
"""
import json
import sys
from pathlib import Path

import soundfile as sf
import torch
from cached_path import cached_path
from f5_tts.infer.utils_infer import load_model, load_vocoder, preprocess_ref_audio_text
from f5_tts.model import DiT
from habibi_tts.infer.utils_infer import infer_process
from habibi_tts.model.utils import dialect_id_map

REPO = "hf://SWivid/Habibi-TTS"
# name: (folder, checkpoint file, dialect id)
MODELS = {
    "IRQ": ("Specialized/IRQ", "model_100000.safetensors", None),
    "Unified": ("Unified", "model_200000.safetensors", dialect_id_map["IRQ"]),
}
ARCH = dict(dim=1024, depth=22, heads=16, ff_mult=2, text_dim=512, conv_layers=4)


def quiet(*args, **kwargs):
    pass


def missing_letters(texts, vocab_path):
    vocab = set(Path(vocab_path).read_text(encoding="utf-8").split("\n"))
    return sorted({c for t in texts for c in t if not c.isspace()} - vocab)


def main(jobs_path, out_dir):
    jobs = json.loads(Path(jobs_path).read_text(encoding="utf-8"))
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    ref_audio, ref_text = preprocess_ref_audio_text(jobs["ref_audio"], jobs["ref_text"], show_info=quiet)
    vocoder = load_vocoder()
    report = {"missing": {}, "files": []}
    for name in jobs["models"]:
        folder, ckpt, dialect_id = MODELS[name]
        vocab = str(cached_path(f"{REPO}/{folder}/vocab.txt"))
        report["missing"][name] = missing_letters([ref_text, *jobs["texts"]], vocab)
        model = load_model(DiT, ARCH, str(cached_path(f"{REPO}/{folder}/{ckpt}")), vocab_file=vocab)
        for i, text in enumerate(jobs["texts"], 1):
            torch.manual_seed(0)
            wave, rate, _ = infer_process(
                ref_audio, ref_text, text, model, vocoder, show_info=quiet, progress=None, dialect_id=dialect_id
            )
            path = out / f"{i:02d}_{name}.wav"
            sf.write(path, wave, rate)
            report["files"].append({"n": i, "model": name, "text": text, "path": str(path)})
        del model
        torch.cuda.empty_cache()
    (out / "report.json").write_text(json.dumps(report, ensure_ascii=False), encoding="utf-8")


if __name__ == "__main__":
    main(*sys.argv[1:])
