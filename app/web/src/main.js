import * as keysTg from "./tg.js";
import * as webTg from "./tg-web.js";
import { newJob, takeBatch, remaining, sameMessage, MAX_SCHEDULED, MAX_TOTAL } from "./plan.js";

const $ = (id) => document.getElementById(id);
const store = {
  get: () => JSON.parse(localStorage.getItem("account") || "null"),
  set: (v) => localStorage.setItem("account", JSON.stringify(v)),
  clear: () => localStorage.removeItem("account"),
};
const nowSec = () => Math.floor(Date.now() / 1000);
const pause = (ms) => new Promise((r) => setTimeout(r, ms));
/** حتى لا يعلق التطبيق إذا انقطع الـ VPN. */
function withTimeout(promise, seconds) {
  let timer;
  const limit = new Promise((_, reject) => {
    timer = setTimeout(() => reject(new Error("TIMEOUT")), seconds * 1000);
  });
  return Promise.race([promise, limit]).finally(() => clearTimeout(timer));
}
// أطول من 60 ثانية، لأن المكتبة قد تنتظر وحدها حتى دقيقة إذا طلب التليجرام
const CALL = 75;
const OFFLINE = ["TIMEOUT", "CONNECTION_FAILED"];
const time = (s) =>
  new Date(s * 1000).toLocaleString("ar-IQ-u-nu-latn", {
    month: "numeric", day: "numeric", hour: "numeric", minute: "2-digit",
  });

let tg = webTg; // أو keysTg إذا دخل المستخدم بالمفاتيح
// الجدول الذي لم يكتمل؛ محفوظ حتى يكمل إذا انغلق التطبيق
const jobs = {
  get: () => JSON.parse(localStorage.getItem("job") || "null"),
  set: (v) => localStorage.setItem("job", JSON.stringify(v)),
  clear: () => {
    localStorage.removeItem("job");
    background("");
  },
};
const background = (text) => window.QasedaNative?.background?.(text);
let groups = [];
let queue = [];
let loaded = false; // هل قائمة المجموعة الحالية محمّلة؟
let busy = false;

function status(text, error = false) {
  $("status").textContent = text;
  $("status").hidden = !text;
  $("status").classList.toggle("error", error);
}

function view(id) {
  for (const v of ["setup", "ask", "home", "offline"]) $(v).hidden = v !== id;
  $("logout").hidden = id !== "home";
}

const ERRORS = {
  PHONE_NUMBER_INVALID: "رقم الهاتف غير صحيح. اكتبه مع رمز الدولة، مثل ‎+964…",
  PHONE_CODE_INVALID: "الكود غير صحيح.",
  PHONE_CODE_EXPIRED: "انتهت صلاحية الكود. أغلق التطبيق وافتحه من جديد.",
  PASSWORD_HASH_INVALID: "كلمة السر غير صحيحة.",
  CANCELLED: "تم إلغاء الدخول.",
  PEER_FLOOD: "التليجرام قيّد حسابك مؤقتاً بسبب كثرة الإرسال.",
  API_ID_INVALID: "api_id أو api_hash غير صحيح.",
  SCHEDULE_TOO_MUCH: "وصلت حد التليجرام: 100 رسالة مجدولة.",
  CHAT_WRITE_FORBIDDEN: "ما عندك صلاحية الكتابة بهذه المجموعة.",
  USER_BANNED_IN_CHANNEL: "التليجرام مقيّد حسابك من الكتابة بالمجموعات حالياً.",
  CONNECTION_FAILED: "انقطع الاتصال بالتليجرام. تأكد من الـ VPN أو البروكسي.",
  TIMEOUT: "انقطع الاتصال بالتليجرام. تأكد من الـ VPN، وشوف القائمة قبل ما تعيد.",
};
function explain(e) {
  if (e?.seconds) return `التليجرام طلب الانتظار ${e.seconds} ثانية قبل المحاولة مرة ثانية.`;
  const code = e?.errorMessage || e?.message || String(e);
  return ERRORS[code] || `صار خطأ: ${code}`;
}

/** يعرض سؤالاً واحداً وينتظر الجواب. */
function ask(title, label, attrs = {}) {
  $("askTitle").textContent = title;
  $("askLabel").textContent = label;
  const input = $("askInput");
  input.value = "";
  input.type = attrs.type || "text";
  input.inputMode = attrs.inputMode || "text";
  view("ask");
  if (!$("status").classList.contains("error")) status("");
  input.focus();
  return new Promise((resolve) => {
    $("ask").onsubmit = (e) => {
      e.preventDefault();
      $("ask").onsubmit = (e2) => e2.preventDefault();
      status("لحظة…");
      resolve(input.value.trim());
    };
  });
}

async function begin() {
  const account = store.get();
  if (!account) {
    status("");
    return view("setup");
  }
  tg = account.web ? webTg : keysTg;
  view(null);
  status("جاري الاتصال…");
  try {
    if (!(await withTimeout(tg.connect(account), 30))) {
      const session = await tg.login({
        phone: () => ask("تسجيل الدخول", "رقم الهاتف مع رمز الدولة", { type: "tel", inputMode: "tel" }),
        code: () => ask("كود التحقق", "الكود اللي وصلك بالتليجرام", { inputMode: "numeric" }),
        password: () => ask("التحقق بخطوتين", "كلمة السر", { type: "password" }),
        error: (e) => {
          status(explain(e), true);
          // بيانات التطبيق خطأ: نوقف ونرجع لشاشة الربط
          return e?.errorMessage === "API_ID_INVALID" || Boolean(e?.seconds);
        },
      });
      store.set({ ...account, session });
    }
    groups = await withTimeout(tg.groups(), CALL);
  } catch (e) {
    if (OFFLINE.includes(e?.message)) {
      status("");
      return view("offline"); // المفاتيح والدخول يبقون محفوظين
    }
    if (!store.get()?.session) {
      store.clear();
      view("setup");
    }
    if (!$("status").classList.contains("error")) status(explain(e), true);
    return;
  }
  view("home");
  if (!groups.length) {
    $("composer").hidden = true;
    return status("ما لقينا مجموعة تكدر تكتب بيها.", true);
  }
  $("composer").hidden = false;
  $("group").replaceChildren(
    ...[["مجموعات تديرها", true], ["مجموعات أنت عضو بيها", false]].flatMap(([label, admin]) => {
      const some = groups.filter((g) => g.admin === admin);
      if (!some.length) return [];
      const box = document.createElement("optgroup");
      box.label = label;
      box.append(...some.map((g) => new Option(g.name, g.id)));
      return [box];
    })
  );
  status("");
  const job = jobs.get();
  if (job && !groups.some((g) => g.id === job.group)) jobs.clear();
  else if (job) $("group").value = job.group;
  await refresh();
  continueJob();
}

const current = () => groups.find((g) => g.id === $("group").value);

/** المجدولة التي لم يحن وقتها. */
const pending = async (group) =>
  (await withTimeout(tg.scheduled(group), CALL)).filter((m) => m.when > nowSec() - 30);

async function refresh() {
  const group = current();
  loaded = false;
  queue = [];
  render();
  try {
    const items = await pending(group);
    if (group !== current()) return;
    queue = items;
    loaded = true;
  } catch (e) {
    status(explain(e), true);
  }
  render();
}

function render() {
  $("count").textContent = loaded ? `${queue.length} من ${MAX_SCHEDULED}` : "";
  $("clear").hidden = !queue.length;
  if (queue.length) {
    $("list").replaceChildren(...queue.map((m) => {
      const li = document.createElement("li");
      const t = document.createElement("time");
      const b = document.createElement("bdi");
      const x = document.createElement("button");
      t.textContent = time(m.when);
      b.textContent = m.text;
      x.textContent = "حذف";
      x.className = "link danger";
      x.disabled = busy;
      x.onclick = () => removeItems([m.id]);
      li.append(t, b, x);
      return li;
    }));
  } else {
    const li = document.createElement("li");
    li.className = "empty";
    li.textContent = loaded ? "ماكو رسائل مجدولة بهذه المجموعة." : "جاري التحميل…";
    $("list").replaceChildren(li);
  }
  summarize();
}

/** يضيف خانة رسالة. كل خانة رسالة كاملة، مهما كان عدد أسطرها. */
function addMessage() {
  const box = document.createElement("div");
  const input = document.createElement("textarea");
  input.rows = 5;
  input.dir = "auto";
  input.maxLength = 4096; // حد التليجرام للرسالة
  input.setAttribute("aria-labelledby", "messagesLabel");
  input.placeholder = "الصق رسالتك كاملة هنا";
  box.append(input);
  if ($("messages").children.length) {
    const x = document.createElement("button");
    x.type = "button";
    x.className = "link danger";
    x.textContent = "حذف هذه الرسالة";
    x.onclick = () => {
      box.remove();
      summarize();
    };
    box.append(x);
  }
  $("messages").append(box);
  return input;
}
const messageTexts = () =>
  [...$("messages").querySelectorAll("textarea")].map((t) => t.value).filter((t) => t.trim());

function summarize() {
  const lines = messageTexts();
  const repeats = $("repeats").valueAsNumber;
  const minutes = $("minutes").valueAsNumber;
  const total = lines.length * repeats;
  let ok = false;
  let text = "";
  if (lines.length && $("composer").checkValidity()) {
    if (total > MAX_TOTAL) text = `المجموع ${total} رسالة، والحد ${MAX_TOTAL}. قلل التكرار.`;
    else {
      ok = true;
      text = `المجموع ${total}، والأخيرة ${time(nowSec() + total * minutes * 60)}`;
      if (total > MAX_SCHEDULED - queue.length)
        text += ". أكثر من حد التليجرام، فالتطبيق يضيف الباقي وحده بالخلفية.";
    }
  }
  const job = jobs.get();
  $("job").hidden = !job;
  if (job) $("jobText").textContent =
    `باقي ${remaining(job)} من ${job.total} رسالة. يضيفها التطبيق بالخلفية، فلا تسده من قائمة التطبيقات.`;
  $("jobStop").disabled = busy;
  $("summary").textContent = text;
  $("submit").disabled = !ok || !loaded || busy || Boolean(job);
  $("clear").disabled = $("group").disabled = $("logout").disabled = $("proxyOpen").disabled = busy;
}

async function work(fn) {
  if (busy) return;
  busy = true;
  render();
  let failure;
  try {
    await fn();
  } catch (e) {
    failure = e;
  }
  await refresh(); // نعرض ما هو موجود فعلاً في التليجرام
  busy = false;
  render();
  if (failure) status(explain(failure), true);
  if (native) window.onShared();
}

const removeItems = (ids) =>
  work(async () => {
    await withTimeout(tg.remove(current(), ids), CALL);
    status("تم الحذف.");
  });

// أخطاء مؤقتة: نحاول مرة ثانية بعد دقيقتين بدلاً من إلغاء الجدول
const canRetry = (e) =>
  Boolean(e?.seconds) || [...OFFLINE, "SCHEDULE_TOO_MUCH"].includes(e?.errorMessage || e?.message);

let retryAt = 0;

/** يضيف من الجدول بقدر الأماكن الفارغة. يُستدعى كل دقيقتين حتى يكتمل. */
function continueJob() {
  const job = jobs.get();
  if (!job || busy || nowSec() < retryAt) return;
  const group = groups.find((g) => g.id === job.group);
  if (!group) return;
  return work(async () => {
    background(`باقي ${remaining(job)} رسالة`);
    if (!Array.isArray(job.trying)) job.trying = []; // جدول من نسخة أقدم
    while (remaining(job)) {
      let error;
      try {
        const have = await pending(group);
        // انقطع الاتصال بعد الإرسال وقبل الجواب؟ لا نكررها
        job.trying = job.trying.filter((t) => !have.some((m) => sameMessage(m, t)));
        let free = MAX_SCHEDULED - have.length;
        while (free > 0 && remaining(job) && !error) {
          const batch = takeBatch(job, free, nowSec());
          jobs.set(job);
          status(`جاري الجدولة ${job.total - remaining(job) + 1} من ${job.total}. تكدر تقفل الشاشة.`);
          const results = await Promise.allSettled(
            batch.map((item) => withTimeout(tg.schedule(group, item), CALL)));
          job.trying = job.trying.filter((m) => results[batch.indexOf(m)]?.status !== "fulfilled");
          jobs.set(job);
          error = results.find((r) => r.status === "rejected")?.reason;
          free -= batch.length;
          await pause(300);
        }
      } catch (e) {
        error = e;
      }
      if (!error) break;
      if (!canRetry(error)) {
        jobs.clear();
        throw error;
      }
      if (error.seconds <= 60) { // انتظار قصير طلبه التليجرام
        status(`التليجرام طلب الانتظار ${error.seconds} ثانية، ونكمل وحدنا.`);
        await pause((error.seconds + 1) * 1000);
        continue;
      }
      retryAt = nowSec() + (error.seconds || 0);
      status(`${explain(error)} نحاول وحدنا بعد شوية.`, true);
      return;
    }
    if (remaining(job)) {
      background(`باقي ${remaining(job)} رسالة، آخر وحدة مجدولة ${time(job.last)}`);
      status("الجدولة مستمرة بالخلفية. تكدر تقفل الشاشة.");
    } else {
      jobs.clear();
      status(`تمت جدولة ${job.total} رسالة. تكدر تسد التطبيق.`);
    }
  });
}
window.onTick = continueJob;
setInterval(continueJob, 120_000);

$("composer").onsubmit = (e) => {
  e.preventDefault();
  if (busy || jobs.get()) return;
  jobs.set(newJob($("group").value, messageTexts(),
    $("minutes").valueAsNumber, $("repeats").valueAsNumber, nowSec()));
  $("messages").replaceChildren();
  addMessage();
  retryAt = 0;
  continueJob();
};
$("addMessage").onclick = () => addMessage().focus();
addMessage();
$("jobStop").onclick = () => {
  jobs.clear();
  status("توقفت الإضافة. الرسائل المجدولة تبقى، وتكدر تحذفها من القائمة.");
  render();
};
$("composer").oninput = (e) => {
  if (e.target.id === "minutesRange") $("minutes").value = e.target.value;
  if (e.target.id === "minutes" && e.target.checkValidity()) $("minutesRange").value = e.target.value;
  summarize();
};
$("group").onchange = refresh;
$("clear").onclick = () => {
  if (!confirm(`حذف ${queue.length} رسالة مجدولة؟`)) return;
  if (jobs.get()?.group === $("group").value) jobs.clear(); // حتى لا يعيد تعبئتها
  removeItems(queue.map((m) => m.id));
};
$("logout").onclick = async () => {
  if (!confirm("تسجيل الخروج من التطبيق؟")) return;
  try {
    await withTimeout(tg.logout(), CALL);
  } catch (e) {
    return status(explain(e), true);
  }
  jobs.clear();
  store.clear();
  begin();
};
function useKeys(apiId, apiHash) {
  store.set({ apiId, apiHash });
  begin();
}
$("manual").onsubmit = (e) => {
  e.preventDefault();
  useKeys(Number($("apiId").value), $("apiHash").value.trim());
};
// غلاف أندرويد يفتح موقع التليجرام، ثم يستدعي onKeys بالنتيجة
window.onKeys = useKeys;
$("webLogin").onclick = () => {
  if (!window.QasedaNative) return status("هذه الميزة تشتغل داخل تطبيق الأندرويد فقط.", true);
  store.set({ web: true });
  begin();
};
$("fetchKeys").onclick = () => {
  if (window.QasedaNative) window.QasedaNative.fetchKeys();
  else status("هذه الميزة تشتغل داخل تطبيق الأندرويد فقط.", true);
};
const native = window.QasedaNative;
const PROXY = {
  ok: "البروكسي يشتغل وانحفظ ✓",
  off: "توقف البروكسي.",
  invalid: "ما عرفنا نقرأ العنوان. لازم يكون رابط t.me/proxy أو t.me/socks كامل، أو مثل 1.2.3.4:1080",
  dead: "البروكسي ما يوصل للتليجرام. جرّب غيره.",
  unsupported: "حدّث Android System WebView من متجر Play وجرّب مرة ثانية.",
};
function showProxy(text) {
  const label = native.proxyLabel();
  $("proxyNow").textContent = label ? `الحالي: \u2068${label}\u2069` : "ماكو بروكسي حالياً.";
  $("proxyOff").hidden = !label;
  if (text) $("proxyText").value = text;
  $("proxyResult").textContent = "";
  $("proxy").hidden = false;
  $("proxy").scrollIntoView();
}
function proxyWaiting(on) {
  for (const id of ["proxySave", "proxyOff", "proxyClose"]) $(id).disabled = on;
}
window.onProxy = (result) => {
  proxyWaiting(false);
  $("proxyResult").textContent = PROXY[result];
  // نعيد الاتصال حتى يمر من الطريق الجديد
  if (result === "ok" || result === "off") setTimeout(() => location.reload(), 1500);
};
window.onShared = () => {
  if (busy) return; // يبقى محفوظاً، ويظهر بعد انتهاء الجدولة
  const text = native.takeShared();
  if (text) showProxy(text);
};
$("proxy").onsubmit = (e) => {
  e.preventDefault();
  proxyWaiting(true);
  $("proxyResult").textContent = "جاري الفحص…";
  native.setProxy($("proxyText").value, $("proxyKind").value === "http");
};
$("proxyOff").onclick = () => {
  proxyWaiting(true);
  native.clearProxy();
};
$("proxyClose").onclick = () => { $("proxy").hidden = true; };
$("proxyOpen").onclick = () => showProxy();
$("proxyOpen").hidden = !native;
if (native) window.onShared();

$("retry").onclick = () => location.reload();
$("openVpn").hidden = !native;
$("openVpn").onclick = () => window.QasedaNative.openVpnSettings();

begin();
