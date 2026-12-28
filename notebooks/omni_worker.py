"""Clone a voice with OmniVoice and synthesize Iraqi sentences.

Usage: omni_worker.py jobs.json out_dir
jobs.json: {"ref_audio", "ref_text", "texts": [...], "languages": ["acm", null], "takes": 1, "speed": 1.0}
"""
import json
import sys
from pathlib import Path

import soundfile as sf
import torch
from omnivoice import OmniVoice


def main(jobs_path, out_dir):
    jobs = json.loads(Path(jobs_path).read_text(encoding="utf-8"))
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    model = OmniVoice.from_pretrained("k2-fsa/OmniVoice", device_map="cuda:0", dtype=torch.float16)
    prompt = model.create_voice_clone_prompt(ref_audio=jobs["ref_audio"], ref_text=jobs["ref_text"])
    files = []
    for n, text in enumerate(jobs["texts"], 1):
        for language in jobs["languages"]:
            for take in range(1, jobs["takes"] + 1):
                torch.manual_seed(take)
                audio = model.generate(
                    text=text, language=language, voice_clone_prompt=prompt, speed=jobs["speed"], num_step=32
                )
                path = out / f"{n:02d}_{language or 'auto'}_{take}.wav"
                sf.write(path, audio[0], model.sampling_rate)
                files.append({"n": n, "language": language, "take": take, "path": str(path)})
    (out / "report.json").write_text(json.dumps(files), encoding="utf-8")


if __name__ == "__main__":
    main(*sys.argv[1:])
