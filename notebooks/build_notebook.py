"""Build the two voice test notebooks, embedding their worker scripts so each is self-contained."""
import json
from pathlib import Path

HERE = Path(__file__).parent

INTRO = """# تجربة استنساخ الصوت باللهجة البغدادية

شغّل الخطوات بالترتيب: اضغط زر التشغيل ▶ يم كل خطوة، وانتظر تخلص قبل اللي بعدها.

**قبل ما تبدي:** من القائمة Runtime ← Change runtime type، اختار **T4 GPU** واحفظ.

**سجّل هذا النص بصوتك** بمسجّل الموبايل، بمكان هادئ وبطريقة حچيك الطبيعية (7 إلى 11 ثانية):

> هلو، شلونكم؟ آني اليوم بالبيت، وراح أحچي وياكم شوية بلهجتي البغدادية. الجو كلش حلو، وأريد أطلع أتمشى يم الشط وأشرب چاي.

استخدم صوتك إنت، أو صوت شخص موافق. التسجيل ينرفع لجلسة Colab المؤقتة بحسابك على Google.
"""

SETUP = """#@title 1) التجهيز (ياخذ كم دقيقة) { display-mode: "form" }
import os, subprocess, sys
from pathlib import Path

# Colab's own uv, Python and matplotlib settings break the separate environment.
ENV = {k: v for k, v in os.environ.items() if not k.startswith("UV_") and k not in ("PYTHONPATH", "PYTHONHOME")}
ENV["MPLBACKEND"] = "Agg"

def run(*cmd):
    r = subprocess.run(cmd, capture_output=True, text=True, env=ENV)
    if r.returncode:
        print((r.stdout + r.stderr)[-3000:])
        raise SystemExit("❌ صار خطأ. انسخ الكلام اللي فوق ودزه إلي.")
    return r.stdout

if subprocess.run(["which", "nvidia-smi"], capture_output=True).returncode:
    raise SystemExit("❌ ماكو GPU. من القائمة Runtime ← Change runtime type اختار T4 GPU وشغّل هاي الخطوة مرة ثانية.")

WORK = Path("/content/voice"); WORK.mkdir(exist_ok=True)
PY = str(WORK / "env/bin/python")
run(sys.executable, "-m", "pip", "install", "-q", "uv")
if not Path(PY).exists():
    run(sys.executable, "-m", "uv", "venv", "--python", "3.12", str(WORK / "env"))
print("⏳ ديتنصب، انتظر...")
run(sys.executable, "-m", "uv", "pip", "install", "--python", PY, *PACKAGES)
(WORK / WORKER_NAME).write_text(WORKER_SOURCE, encoding="utf-8")
print("✅ جاهز")
"""

UPLOAD = """#@title 2) ارفع تسجيلك: صوت أو فيديو { display-mode: "form" }
#@markdown إذا گلت شي يختلف عن النص المكتوب، عدّله هنا حتى يطابق تسجيلك بالضبط:
ref_text = "هلو، شلونكم؟ آني اليوم بالبيت، وراح أحچي وياكم شوية بلهجتي البغدادية. الجو كلش حلو، وأريد أطلع أتمشى يم الشط وأشرب چاي." #@param {type:"string"}
#@markdown إذا الملف طويل، حدد المقطع: يبدي من أي ثانية، وكم ثانية طوله (4 إلى 11):
start_second = 0 #@param {type:"number"}
clip_seconds = 11.8 #@param {type:"number"}
#@markdown شيل الصح إذا تريد مقطع ثاني من نفس الملف بدون ما ترفعه مرة ثانية:
upload_new_file = True #@param {type:"boolean"}
from google.colab import files
from IPython.display import Audio, display

raw = WORK / "raw_upload"
if upload_new_file or not raw.exists():
    up = files.upload()
    if not up:
        raise SystemExit("❌ ما انرفع ملف. شغّل الخطوة مرة ثانية.")
    raw.write_bytes(next(iter(up.values())))
ref = WORK / "ref.wav"
trim = "silenceremove=start_periods=1:start_threshold=-45dB,areverse"
run("ffmpeg", "-y", "-ss", str(start_second), "-t", str(clip_seconds), "-i", str(raw), "-vn", "-ac", "1", "-ar", "24000", "-af", f"{trim},{trim}", str(ref))
secs = float(run("ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", str(ref)))
display(Audio(str(ref)))
if not 4 <= secs <= 11.8:
    ref.unlink()
    raise SystemExit(f"❌ طول التسجيل {secs:.1f} ثانية. لازم يكون بين 4 و 11 ثانية. غيّر المقطع أو سجّل مرة ثانية.")
print(f"✅ طول التسجيل {secs:.1f} ثانية. اسمعه وتأكد إن النص فوق يطابقه كلمة بكلمة.")
"""

LETTERS = """#@title 3) اختبار الحروف: اسمع واختار { display-mode: "form" }
import json

def respell(s, g, ch):
    return s.replace("گ", g).replace("چ", ch).replace("پ", "ب")

def speak(items, out, takes=1, speed=1.0):
    if not (WORK / "ref.wav").exists():
        raise SystemExit("❌ ارفع تسجيلك بالخطوة 2 أولاً.")
    jobs = WORK / "jobs.json"
    jobs.write_text(json.dumps(dict(ref_audio=str(WORK / "ref.wav"), models=["IRQ"], takes=takes, speed=speed, steps=48,
                                    items=[dict(text=t, ref_text=r) for _, t, r in items]),
                               ensure_ascii=False), encoding="utf-8")
    print("⏳ ديشتغل، انتظر...")
    run(PY, str(WORK / "tts_worker.py"), str(jobs), str(out))
    report = json.loads((out / "report.json").read_text(encoding="utf-8"))
    if report["missing"]["IRQ"]:
        print("⚠️ حروف ما يعرفها النموذج:", " ".join(report["missing"]["IRQ"]))
    for n, (label, _, _) in enumerate(items, 1):
        print(f"\\n{label}")
        for f in report["files"]:
            if f["n"] == n:
                display(Audio(f["path"]))

G_TEXT = "گلتله لازم أگعد من وكت."
CH_TEXT = "باچر الصبح أشرب چاي بالبيت."
speak([(f"حرف گ مكتوب: {g}", respell(G_TEXT, g, "ج"), respell(ref_text, g, "ج")) for g in ("گ", "ق", "ك", "غ")]
      + [(f"حرف چ مكتوب: {c}", respell(CH_TEXT, "ق", c), respell(ref_text, "ق", c)) for c in ("چ", "ج", "تش", "ك")],
      WORK / "letters")
"""

CUSTOM = """#@title 4) اكتب أي شي تريده { display-mode: "form" }
text = "باچر الصبح لازم أگعد من وكت، عندي شغل هواية." #@param {type:"string"}
#@markdown اختار الأحسن من الخطوة 3:
gaf = "ق" #@param ["گ", "ق", "ك", "غ"]
cheh = "ج" #@param ["چ", "ج", "تش", "ك"]
#@markdown السرعة: أقل من 1 يعني أبطأ، وممكن يصير اللفظ أوضح:
speed = 0.9 #@param {type:"slider", min:0.7, max:1.2, step:0.05}
if not text.strip():
    raise SystemExit("❌ اكتب نص أولاً.")
speak([(text, respell(text.strip(), gaf, cheh), respell(ref_text, gaf, cheh))], WORK / "custom", takes=3, speed=speed)
"""

SENTENCES = """#@title 5) اسمع 10 جمل باختياراتك من الخطوة 4 { display-mode: "form" }
TEN = [
    "شلونك اليوم؟ شنو أخبارك، صارلي هواية ما شفتك.",
    "آني هسه بالبيت، أريد أشرب چاي وأرتاح شوية.",
    "باچر الصبح لازم أگعد من وكت، عندي شغل هواية.",
    "گلتله لا تروح، بس هو ما سمع كلامي.",
    "شگد سعر هذا؟ لا عيني، هذا كلش غالي.",
    "وين چنت البارحة؟ خابرتك عشر مرات وما جاوبتني.",
    "ماكو أحلى من گعدة العصر يم دجلة، وريحة السمچ المسگوف.",
    "يمعود لا تضوج، كلشي يصير زين إن شاء الله.",
    "اشترينا پاچة من السوگ، وتعشينا كلنا سوا.",
    "والله العظيم ما أدري شگول، خليني أفكر وأرد عليك.",
]
speak([(f"{n}. {t}", respell(t, gaf, cheh), respell(ref_text, gaf, cheh)) for n, t in enumerate(TEN, 1)],
      WORK / "ten", speed=speed)
"""


OMNI_TEN = """#@title 3) اسمع الجمل بالنموذج الجديد { display-mode: "form" }
import json

def speak(texts, languages, out, takes=1, speed=1.0):
    if not (WORK / "ref.wav").exists():
        raise SystemExit("❌ ارفع تسجيلك بالخطوة 2 أولاً.")
    jobs = WORK / "jobs.json"
    jobs.write_text(json.dumps(dict(ref_audio=str(WORK / "ref.wav"), ref_text=ref_text, texts=texts,
                                    languages=languages, takes=takes, speed=speed), ensure_ascii=False), encoding="utf-8")
    print("⏳ ديشتغل. أول مرة ياخذ وقت أطول لأن ينزّل النموذج...")
    run(PY, str(WORK / "omni_worker.py"), str(jobs), str(out))
    report = json.loads((out / "report.json").read_text(encoding="utf-8"))
    names = {"acm": "أ (عراقي)", None: "ب (تلقائي)"}
    for n, text in enumerate(texts, 1):
        print(f"\\n{n}. {text}")
        for f in report:
            if f["n"] == n:
                print("   نسخة", names[f["language"]]); display(Audio(f["path"]))

speak([
    "گلتله لازم أگعد من وكت.",
    "باچر الصبح أشرب چاي بالبيت.",
    "شگد سعر هذا؟ لا عيني، هذا كلش غالي.",
    "وين چنت البارحة؟ خابرتك عشر مرات وما جاوبتني.",
    "اشترينا پاچة من السوگ، وتعشينا كلنا سوا.",
    "شلونك اليوم؟ شنو أخبارك، صارلي هواية ما شفتك.",
], ["acm", None], WORK / "test")
"""

OMNI_CUSTOM = """#@title 4) اكتب أي شي تريده { display-mode: "form" }
text = "باچر الصبح لازم أگعد من وكت، عندي شغل هواية." #@param {type:"string"}
version = "أ (عراقي)" #@param ["أ (عراقي)", "ب (تلقائي)"]
speed = 1.0 #@param {type:"slider", min:0.7, max:1.2, step:0.05}
if not text.strip():
    raise SystemExit("❌ اكتب نص أولاً.")
speak([text.strip()], ["acm" if version.startswith("أ") else None], WORK / "custom", takes=3, speed=speed)
"""


def lines(s):
    return s.strip("\n").splitlines(keepends=True)


def code(s):
    return dict(cell_type="code", execution_count=None, metadata={"cellView": "form"}, outputs=[], source=lines(s))


def build(name, worker, packages, steps):
    setup = SETUP
    for key, value in {
        "*PACKAGES": ", ".join(json.dumps(p) for p in packages),
        "WORKER_NAME": json.dumps(worker),
        "WORKER_SOURCE": repr((HERE / worker).read_text(encoding="utf-8")),
        "/content/voice": f"/content/{Path(worker).stem}",
    }.items():
        setup = setup.replace(key, value)
    intro = dict(cell_type="markdown", metadata={}, source=lines(INTRO))
    nb = dict(
        nbformat=4,
        nbformat_minor=0,
        metadata=dict(accelerator="GPU", colab=dict(gpuType="T4", provenance=[]),
                      kernelspec=dict(name="python3", display_name="Python 3")),
        cells=[intro, *map(code, (setup, UPLOAD, *steps))],
    )
    (HERE / name).write_text(json.dumps(nb, ensure_ascii=False, indent=1), encoding="utf-8")


TORCH = ["torch==2.8.*", "torchaudio==2.8.*"]
build("qaseda_voice_test.ipynb", "tts_worker.py",
      ["habibi-tts==0.1.4", "f5-tts==1.2.1", *TORCH, "torchcodec==0.7.*"], (LETTERS, CUSTOM, SENTENCES))
build("qaseda_voice_test_2.ipynb", "omni_worker.py", ["omnivoice==0.2.1", *TORCH], (OMNI_TEN, OMNI_CUSTOM))
