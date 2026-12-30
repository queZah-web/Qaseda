import * as keysTg from "./tg.js";
import * as webTg from "./tg-web.js";
import { newJob, takeBatch, remaining, sameMessage, BATCH, MAX_SCHEDULED, MAX_TOTAL, REFILL_AT } from "./plan.js";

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
const CALL = 30;
const OFFLINE = ["TIMEOUT", "CONNECTION_FAILED"];
/** انقطاع أو خلل مؤقت بسيرفر التليجرام: نعيد المحاولة ولا نلغي الجدول. */
const isTemporary = (code) =>
  OFFLINE.includes(code) || /INTERNAL|TIMED?_?OUT|CALL_FAIL|WORKER_BUSY|MSG_WAIT|NETWORK/i.test(code);
const fmt = (s, options) => new Date(s * 1000).toLocaleString("ar-IQ-u-nu-latn", options);
const clock = (s) => fmt(s, { hour: "numeric", minute: "2-digit" });
const dayKey = (s) => new Date(s * 1000).toDateString();
function day(s) {
  if (dayKey(s) === dayKey(nowSec())) return "اليوم";
  if (dayKey(s) === dayKey(nowSec() + 86400)) return "باچر";
  return fmt(s, { weekday: "long", day: "numeric", month: "long" });
}
const time = (s) => (day(s) === "اليوم" ? clock(s) : `${day(s)} ${clock(s)}`);
const minutesText = (n) =>
  n === 1 ? "كل دقيقة" : n === 2 ? "كل دقيقتين" : n <= 10 ? `كل ${n} دقايق` : n === 60 ? "كل ساعة" : `كل ${n} دقيقة`;
function duration(minutes) {
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  return [h && `${h} س`, m && `${m} د`].filter(Boolean).join(" ");
}
const messages = (n) => (n === 1 ? "رسالة وحدة" : n === 2 ? "رسالتين" : `${n} ${n <= 10 ? "رسائل" : "رسالة"}`);
const native = window.QasedaNative;

let tg = webTg; // أو keysTg إذا دخل المستخدم بالمفاتيح
// الجداول التي لم تكتمل، جدول واحد لكل مجموعة؛ محفوظة حتى تكمل إذا انغلق التطبيق
const jobs = {
  all: () => JSON.parse(localStorage.getItem("jobs") || "[]"),
  get: (group) => jobs.all().find((j) => j.group === group),
  save: (all) => {
    localStorage.setItem("jobs", JSON.stringify(all));
    if (!all.length) background("");
  },
  add: (some) => jobs.save([...jobs.all(), ...some]),
  /** يحدّث جدولاً موجوداً. إذا أوقفه المستخدم ما يرجع. */
  update: (job) => jobs.save(jobs.all().map((j) => (j.group === job.group ? job : j))),
  remove: (group) => jobs.save(jobs.all().filter((j) => j.group !== group)),
  clear: () => jobs.save([]),
};
const background = (text) => window.QasedaNative?.background?.(text);
{
  const old = localStorage.getItem("job"); // نسخة 3.0 وأقدم: جدول واحد
  if (old) localStorage.setItem("jobs", `[${old}]`);
  localStorage.removeItem("job");
}
let groups = [];
let groupId; // المجموعة المعروضة في "المجدولة"
let targets = []; // المجموعات المختارة للجدولة الجديدة
let queue = [];
let loaded = false; // هل قائمة المجموعة الحالية محمّلة؟
let shownGroup;
let busy = false;

function status(text, error = false) {
  $("status").textContent = text;
  $("status").hidden = !text;
  $("status").classList.toggle("error", error);
}
/** رسالة قصيرة تختفي وحدها. */
function notice(text) {
  status(text);
  setTimeout(() => { if ($("status").textContent === text) status(""); }, 3000);
}
$("status").onclick = () => status("");

const TITLES = { new: "جدولة جديدة", list: "المجدولة", settings: "الإعدادات" };
let tab = "new";
function showTab(name) {
  tab = name;
  $("title").textContent = TITLES[name];
  $("groupOpen").hidden = name === "settings" || !groups.length;
  showGroupName();
  for (const p of document.querySelectorAll("[data-pane]")) p.hidden = p.dataset.pane !== name;
  if (!groups.length && name === "new") $("composer").hidden = true;
  for (const b of $("tabs").children) b.ariaCurrent = b.dataset.tab === name ? "page" : null;
  if (name === "settings") {
    $("proxyLabel").textContent = native?.proxyLabel?.() || "بدون";
    $("accountKind").textContent = store.get()?.web ? "Telegram Web" : "المفاتيح";
  }
  scrollTo(0, 0);
}
for (const b of $("tabs").children) b.onclick = () => {
  if (!busy && !$("status").classList.contains("error")) status("");
  showTab(b.dataset.tab);
};
$("version").textContent = VERSION;

function view(id) {
  for (const v of ["loading", "setup", "ask", "home", "offline"]) $(v).hidden = v !== id;
  $("bar").hidden = $("tabs").hidden = id !== "home";
}

/** نافذة تأكيد. ترجع true إذا وافق المستخدم. */
function confirmBox(title, text, ok) {
  $("alertTitle").textContent = title;
  $("alertText").textContent = text;
  $("alertOk").textContent = ok;
  $("alert").showModal();
  return new Promise((resolve) => {
    $("alertOk").onclick = () => { $("alert").close("ok"); };
    $("alertCancel").onclick = () => { $("alert").close(""); };
    $("alert").onclose = () => {
      resolve($("alert").returnValue === "ok");
      $("alert").returnValue = "";
    };
  });
}
for (const sheet of document.querySelectorAll(".sheet")) {
  sheet.querySelector(".close").onclick = () => sheet.close();
  sheet.onclick = (e) => { if (e.target === sheet) sheet.close(); };
}
/** زر الرجوع بالأندرويد. يرجع true إذا أغلق شيئاً. */
window.onBack = () => {
  const open = [...document.querySelectorAll("dialog[open]")].pop();
  if (open) open.close();
  else if (!$("home").hidden && tab !== "new") showTab("new");
  else return false;
  return true;
};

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
  view("loading");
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
    if (OFFLINE.includes(e?.message) || store.get()?.session) {
      status(OFFLINE.includes(e?.message) ? "" : explain(e), true);
      return view("offline"); // المفاتيح والدخول يبقون محفوظين
    }
    store.clear();
    view("setup");
    if (!$("status").classList.contains("error")) status(explain(e), true);
    return;
  }
  view("home");
  status("");
  const saved = draft.get();
  targets = saved.groups || [saved.group];
  setGroups(jobs.all()[0]?.group || targets[0]);
  if (!groups.length) return;
  for (const job of jobs.all()) // خرج من المجموعة
    if (!groups.some((g) => g.id === job.group)) jobs.remove(job.group);
  await refresh();
  if (jobs.all().length) showTab("list");
  continueJob();
}

/** يحدّث المجموعات ويختار `wanted` إذا موجودة. */
function setGroups(wanted) {
  groups.sort((a, b) => b.admin - a.admin); // التي يديرها أولاً
  groupId = (groups.find((g) => g.id === wanted) || groups[0])?.id;
  targets = targets.filter((id) => groups.some((g) => g.id === id));
  if (!targets.length && groupId) targets = [groupId];
  showTab(tab);
  if (!groups.length) status("ما لقينا مجموعة تكدر تكتب بيها. انضم لمجموعة من التليجرام واضغط تحديث.", true);
}

const groupCount = (n) => (n === 2 ? "مجموعتين" : `${n} ${n <= 10 ? "مجموعات" : "مجموعة"}`);
const nameOf = (id) => groups.find((g) => g.id === id)?.name || "";
function showGroupName() {
  const several = tab === "new";
  $("groupLabel").textContent = several ? "المجموعات" : "المجموعة";
  $("groupName").textContent = !several ? nameOf(groupId)
    : targets.length > 1 ? groupCount(targets.length) : nameOf(targets[0]) || "اختار";
}

/** في "جديدة" يختار عدة مجموعات، وفي "المجدولة" يختار واحدة ليعرضها. */
function showGroupList() {
  const several = tab === "new";
  $("groupTitle").textContent = !several ? "المجموعة"
    : targets.length ? `اخترت ${targets.length}` : "اختار المجموعات";
  const query = $("groupSearch").value.trim().toLowerCase();
  const found = groups.filter((g) => g.name.toLowerCase().includes(query));
  $("groupList").replaceChildren(...[["تديرها", true], ["عضو بيها", false]].flatMap(([label, admin]) => {
    const some = found.filter((g) => g.admin === admin);
    if (!some.length) return [];
    const title = document.createElement("h3");
    title.textContent = label;
    const box = document.createElement("div");
    box.className = "group";
    box.append(...some.map((g) => {
      const b = document.createElement("button");
      b.className = "cell";
      const name = document.createElement("bdi");
      name.textContent = g.name;
      b.append(name);
      const on = several ? targets.includes(g.id) : g.id === groupId;
      if (on) b.append(icon("check"));
      b.ariaPressed = String(on);
      b.onclick = () => {
        if (several) {
          targets = on ? targets.filter((id) => id !== g.id) : [...targets, g.id];
          const top = $("groupSheet").scrollTop;
          showGroupList();
          $("groupSheet").scrollTop = top;
          showGroupName();
          saveDraft();
          summarize();
          return;
        }
        $("groupSheet").close();
        if (g.id === groupId) return;
        groupId = g.id;
        showGroupName();
        refresh();
      };
      return b;
    }));
    return [title, box];
  }));
  if (!found.length) $("groupList").replaceChildren(emptyText("ماكو مجموعة بهذا الاسم."));
}
$("groupSearch").oninput = showGroupList;
$("groupOpen").onclick = () => {
  $("groupSearch").value = "";
  showGroupList();
  $("groupSheet").showModal();
};

function icon(name) {
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  const use = document.createElementNS("http://www.w3.org/2000/svg", "use");
  use.setAttribute("href", `#i-${name}`);
  svg.append(use);
  return svg;
}
function emptyText(text) {
  const p = document.createElement("p");
  p.className = "empty";
  p.textContent = text;
  return p;
}

const current = () => groups.find((g) => g.id === groupId);

/** المجدولة التي لم يحن وقتها. */
const pending = async (group) =>
  (await withTimeout(tg.scheduled(group), CALL)).filter((m) => m.when > nowSec() - 30);

async function refresh() {
  const group = current();
  if (!group) return;
  if (group.id !== shownGroup) { // لا نفرّغ القائمة عند تحديث نفس المجموعة
    shownGroup = group.id;
    loaded = false;
    queue = [];
    render();
  }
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
  $("count").textContent = loaded ? `${queue.length} من ${MAX_SCHEDULED}` : "…";
  $("ring").style.strokeDasharray = `${queue.length} 100`;
  $("next").textContent = queue.length
    ? `الجاية ${time(queue[0].when)}، والأخيرة ${time(queue.at(-1).when)}`
    : loaded ? "ماكو شي مجدول" : "جاري التحميل";
  $("badge").textContent = queue.length;
  $("badge").hidden = $("clear").hidden = !queue.length;
  const days = [];
  for (const m of queue) {
    if (!days.length || dayKey(days.at(-1)[0].when) !== dayKey(m.when)) days.push([]);
    days.at(-1).push(m);
  }
  $("list").replaceChildren(...days.flatMap((items) => {
    const title = document.createElement("h3");
    title.textContent = day(items[0].when);
    const box = document.createElement("div");
    box.className = "group";
    box.append(...items.map((m) => {
      const row = document.createElement("div");
      const t = document.createElement("time");
      const b = document.createElement("bdi");
      const x = document.createElement("button");
      row.className = "cell item";
      t.textContent = clock(m.when);
      b.textContent = m.text;
      b.onclick = () => row.classList.toggle("open");
      x.className = "danger";
      x.setAttribute("aria-label", `حذف رسالة ${clock(m.when)}`);
      x.append(icon("trash"));
      x.disabled = busy;
      x.onclick = () => removeItems([m.id]);
      row.append(t, b, x);
      return row;
    }));
    return [title, box];
  }));
  summarize();
}

/** يضيف خانة رسالة. كل خانة رسالة كاملة، مهما كان عدد أسطرها. */
function addMessage(text = "") {
  const box = document.createElement("div");
  const input = document.createElement("textarea");
  const foot = document.createElement("footer");
  const size = document.createElement("small");
  input.dir = "auto";
  input.maxLength = 4096; // حد التليجرام للرسالة
  input.setAttribute("aria-labelledby", "messagesLabel");
  input.placeholder = "اكتب رسالتك أو الصقها كاملة";
  input.value = text;
  const count = () => { size.textContent = `${input.value.length} / 4096`; };
  input.addEventListener("input", count);
  count();
  foot.append(size);
  if ($("messages").children.length) {
    const x = document.createElement("button");
    x.type = "button";
    x.className = "danger";
    x.textContent = "حذف";
    x.onclick = () => {
      box.remove();
      saveDraft();
      summarize();
    };
    foot.append(x);
  }
  box.append(input, foot);
  $("messages").append(box);
  return input;
}

// المسودة محفوظة، حتى لا يضيع المكتوب إذا انغلق التطبيق
const draft = { get: () => JSON.parse(localStorage.getItem("draft") || "{}") };
const saveDraft = () => localStorage.setItem("draft", JSON.stringify({
  groups: targets,
  texts: [...$("messages").querySelectorAll("textarea")].map((t) => t.value),
  minutes: $("minutes").value,
  repeats: $("repeats").value,
}));
const messageTexts = () =>
  [...$("messages").querySelectorAll("textarea")].map((t) => t.value).filter((t) => t.trim());

function summarize() {
  const lines = messageTexts();
  const repeats = $("repeats").valueAsNumber;
  const minutes = $("minutes").valueAsNumber;
  const total = lines.length * repeats;
  const unfinished = targets.find((id) => jobs.get(id));
  const valid = $("composer").checkValidity();
  let text = "";
  if (!targets.length) text = "اختار مجموعة وحدة على الأقل.";
  else if (unfinished) text = `«${nameOf(unfinished)}» جدولها بعده ما كمل. شيلها من الاختيار أو تابعه من «المجدولة».`;
  else if (!valid) text = "الفاصل من 1 إلى 60 دقيقة، والتكرار من 1 إلى 500.";
  else if (total > MAX_TOTAL) text = `الحد ${MAX_TOTAL} رسالة. قلل التكرار.`;
  else if (total > MAX_SCHEDULED - (targets.includes(groupId) ? queue.length : 0))
    text = "التليجرام يقبل 100 بالمرة لكل مجموعة، والباقي يضيفه التطبيق وحده. خلي التطبيق والـ VPN شغالين.";
  const ok = targets.length > 0 && !unfinished && valid && total > 0 && total <= MAX_TOTAL;
  $("totals").hidden = !ok;
  if (ok) {
    $("totalCount").textContent = targets.length > 1 ? `${total} × ${targets.length}` : total;
    $("totalTime").textContent = duration(total * minutes);
    $("totalEnd").textContent = time(nowSec() + total * minutes * 60);
  }
  $("minutesText").textContent = $("minutes").checkValidity() ? minutesText(minutes) : "";
  for (const b of document.querySelectorAll("[data-repeats]"))
    b.classList.toggle("on", Number(b.dataset.repeats) === repeats);
  showJobs();
  $("summary").textContent = text;
  $("submit").disabled = !ok || !loaded || busy;
  $("clear").disabled = $("logout").disabled = $("reload").disabled = busy;
  for (const b of document.querySelectorAll(".openProxy")) b.disabled = busy;
  $("reload").classList.toggle("spin", busy);
}

const jobCards = new Map(); // نحدّث نفس البطاقة، حتى لا تضيع ضغطة المستخدم
function showJobs() {
  const all = jobs.all();
  for (const [id, card] of jobCards) if (!all.some((j) => j.group === id)) {
    card.remove();
    jobCards.delete(id);
  }
  for (const job of all) {
    let card = jobCards.get(job.group);
    if (!card) {
      card = $("jobCard").content.firstElementChild.cloneNode(true);
      card.querySelector("button").onclick = () => {
        jobs.remove(job.group);
        status("توقفت الإضافة. الرسائل المجدولة تبقى، وتكدر تحذفها من القائمة.");
        render();
      };
      jobCards.set(job.group, card);
      $("jobs").append(card);
    }
    const added = job.total - remaining(job);
    card.querySelector("bdi").textContent = nameOf(job.group);
    card.querySelector("progress").value = (added / job.total) * 100;
    card.querySelector("p").textContent = `انجدولت ${added} من ${job.total}. لا تمسح التطبيق من القائمة حتى تكمل.`;
  }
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
    notice("تم الحذف ✓");
  });

const codeOf = (e) => e?.errorMessage || e?.message;
const MAX_TRIES = 8;

/** ينتظر ويعرض العد التنازلي. */
async function countdown(seconds, text, stopped) {
  const end = Date.now() + seconds * 1000;
  for (let left; (left = Math.ceil((end - Date.now()) / 1000)) > 0 && !stopped(); await pause(500))
    status(`${text} نكمل وحدنا بعد ${left} ثانية.`);
}

/** يجدول رسالة، ويعتبر المكررة ناجحة لأنها وصلت من محاولة سابقة. */
const send = (group, item) =>
  withTimeout(tg.schedule(group, item), CALL).catch((e) => {
    if (codeOf(e) !== "RANDOM_ID_DUPLICATE") throw e;
  });

/**
 * يعبّي حتى 100 رسالة في كل مجموعة بدون توقف، ثم ينتظر حتى ينزل العدد إلى 90 ويعبّي من جديد.
 * يُستدعى كل دقيقتين حتى تكتمل الجداول.
 */
function continueJob() {
  if (busy) return;
  const ready = jobs.all().filter((j) =>
    nowSec() >= (j.retryAt || 0) && groups.some((g) => g.id === j.group));
  if (!ready.length) return;
  return work(async () => {
    const finished = [];
    const problems = [];
    let problem = false; // هل الحالة المعروضة تحذير لازم يبقى؟
    for (const job of ready) {
      if (!jobs.get(job.group)) continue; // أوقفه المستخدم
      const name = nameOf(job.group);
      try {
        const result = await fill(job, ready.length > 1 ? `${name}: ` : "");
        if (result === "done") finished.push(job);
        if (result === "wait") problem = true;
        if (result === "offline") return;
      } catch (e) {
        jobs.remove(job.group);
        problems.push(ready.length > 1 ? `«${name}»: ${explain(e)}` : explain(e));
        if (codeOf(e) === "PEER_FLOOD") { // الحساب كله مقيّد، فلا نكمل على باقي المجموعات
          jobs.clear();
          break;
        }
      }
    }
    summarize();
    const left = jobs.all();
    if (left.length) {
      const total = left.reduce((n, j) => n + j.total, 0);
      const rest = left.reduce((n, j) => n + remaining(j), 0);
      background(`انجدولت ${total - rest} من ${total}، آخر وحدة ${time(Math.max(...left.map((j) => j.last)))}`);
      if (!problem && !problems.length && ready.some((j) => jobs.get(j.group)))
        status(`امتلأت الـ 100 ✓ باقي ${rest}، ونضيفها وحدنا لما ينزل العدد إلى ${REFILL_AT}.`);
    }
    const sum = finished.reduce((n, j) => n + j.total, 0);
    const done = sum && `تمت جدولة ${messages(sum)}${finished.length > 1 ? ` في ${groupCount(finished.length)}` : ""}.`;
    if (problems.length) status([done, ...problems].filter(Boolean).join(" "), true);
    else if (done && !left.length) status(`${done} تكدر تسد التطبيق.`);
  });
}

/**
 * يعبّي مجموعة واحدة. يرجع "done" أو "full" أو "stopped" أو "wait" (انتظار طويل) أو "offline"،
 * ويرمي الخطأ الذي لا تنفع معه إعادة المحاولة.
 */
async function fill(job, label) {
  const group = groups.find((g) => g.id === job.group);
  const stopped = () => !jobs.get(job.group);
  const save = () => jobs.update(job);
  const added = () => job.total - remaining(job);
  const show = () => {
    if (!stopped()) background(`${label}انجدولت ${added()} من ${job.total} رسالة`);
  };
  if (!Array.isArray(job.trying)) job.trying = []; // جدول من نسخة أقدم
  job.filling ??= true;
  show();
  let size = BATCH;
  let tries = 0;
  while (remaining(job) && !stopped()) {
    let error;
    try {
      const have = await pending(group);
      job.trying = job.trying.filter((t) => !have.some((m) => sameMessage(m, t)));
      save();
      if (!job.filling && have.length > REFILL_AT) break;
      job.filling = true;
      let free = MAX_SCHEDULED - have.length;
      while (free > 0 && remaining(job) && !error && !stopped()) {
        status(`${label}جاري الجدولة، ${added()} من ${job.total}. تكدر تقفل الشاشة.`);
        const batch = takeBatch(job, free, nowSec(), size);
        save();
        summarize();
        const results = await Promise.allSettled(batch.map((item) => send(group, item)));
        const failed = batch.filter((_, i) => results[i].status === "rejected");
        job.trying = job.trying.filter((m) => !batch.includes(m) || failed.includes(m));
        save();
        free -= batch.length - failed.length;
        if (failed.length < batch.length) tries = 0;
        const errors = results.filter((x) => x.status === "rejected").map((x) => x.reason);
        error = errors.find((e) => e?.seconds) || errors[0];
        if (!error) size = Math.min(BATCH, size + 1); // نرجع للسرعة تدريجياً
        show();
      }
      if (!error) {
        job.filling = false; // امتلأت الـ 100 أو اكتمل الجدول
        save();
        break;
      }
    } catch (e) {
      error = e;
    }
    if (stopped()) break;
    if (codeOf(error) === "SCHEDULE_TOO_MUCH") {
      job.filling = false;
      save();
      break;
    }
    if (error.seconds) {
      size = Math.max(1, Math.floor(size / 2)); // نخفف السرعة
      if (error.seconds > 300) {
        job.retryAt = nowSec() + error.seconds;
        save();
        status(`${label}${explain(error)} نكمل وحدنا بعدها.`, true);
        return "wait";
      }
      await countdown(error.seconds + 1, `${label}التليجرام طلب الانتظار.`, stopped);
    } else if (isTemporary(codeOf(error))) {
      if (++tries > MAX_TRIES) {
        status("انقطع الاتصال. تأكد من الـ VPN أو البروكسي، ونحاول وحدنا بعد دقيقتين.", true);
        return "offline";
      }
      await countdown(Math.min(5 * tries, 30), "انقطع الاتصال.", stopped);
    } else throw error;
  }
  if (stopped()) return "stopped";
  if (remaining(job)) return "full";
  jobs.remove(job.group);
  summarize();
  return "done";
}
window.onTick = continueJob;
setInterval(continueJob, 120_000);

$("reload").onclick = async () => {
  if (busy) return;
  status("جاري التحديث…");
  let failure;
  await work(async () => {
    try {
      groups = await withTimeout(tg.groups(), CALL);
      setGroups(groupId);
    } catch (e) {
      failure = e;
    }
  });
  if (OFFLINE.includes(codeOf(failure))) {
    tg.reset?.();
    return location.reload();
  }
  if (failure) return status(explain(failure), true);
  if ($("status").textContent === "جاري التحديث…") notice("تم التحديث ✓");
  continueJob();
};

$("composer").onsubmit = (e) => {
  e.preventDefault();
  if (busy || !targets.length || targets.some((id) => jobs.get(id))) return;
  // ثواني قليلة بين المجموعات، حتى لا تنرسل كلها بنفس اللحظة
  jobs.add(targets.map((id, i) => newJob(id, messageTexts(),
    $("minutes").valueAsNumber, $("repeats").valueAsNumber, nowSec() + i * 3)));
  if (!targets.includes(groupId)) groupId = targets[0];
  showTab("list");
  continueJob();
};
$("addMessage").onclick = () => addMessage().focus();
{
  const { texts, minutes, repeats } = draft.get();
  for (const t of texts?.length ? texts : [""]) addMessage(t);
  if (minutes) $("minutes").value = $("minutesRange").value = minutes;
  if (repeats) $("repeats").value = repeats;
}
for (const b of document.querySelectorAll("[data-step]")) b.onclick = () => {
  const input = $(b.dataset.for);
  const next = (input.valueAsNumber || 0) + Number(b.dataset.step);
  input.value = Math.min(Math.max(next, input.min), input.max);
  changed();
};
for (const b of document.querySelectorAll("[data-repeats]")) b.onclick = () => {
  $("repeats").value = b.dataset.repeats;
  changed();
};
function changed() {
  if ($("minutes").checkValidity()) $("minutesRange").value = $("minutes").value;
  saveDraft();
  summarize();
}
$("composer").oninput = (e) => {
  if (e.target.id === "minutesRange") $("minutes").value = e.target.value;
  changed();
};
$("clear").onclick = async () => {
  if (!(await confirmBox("حذف كل المجدولة؟", `راح نحذف ${messages(queue.length)} من «${current().name}».`, "حذف"))) return;
  jobs.remove(groupId); // حتى لا يعيد تعبئتها
  removeItems(queue.map((m) => m.id));
};
$("logout").onclick = async () => {
  if (!(await confirmBox("تسجيل الخروج؟", "الرسائل المجدولة تبقى وتنرسل بوقتها.", "خروج"))) return;
  status("جاري الخروج…");
  try {
    await withTimeout(tg.logout(), CALL);
  } catch (e) {
    return status(explain(e), true);
  }
  jobs.clear();
  store.clear();
  tab = "new";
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
  if (!$("proxy").open) $("proxy").showModal();
}
function proxyWaiting(on) {
  for (const id of ["proxySave", "proxyOff", "proxyClose"]) $(id).disabled = on;
}
window.onProxy = (result) => {
  proxyWaiting(false);
  $("proxyResult").textContent = PROXY[result];
  if (result === "ok" && store.get()?.web && native.proxyLabel().startsWith("MTProto")) {
    $("proxyResult").textContent =
      "البروكسي يشتغل، بس نوع MTProto يفيد الدخول بالمفاتيح فقط. دخولك الحالي يحتاج VPN أو SOCKS5.";
    return;
  }
  // نعيد الاتصال حتى يمر من الطريق الجديد
  if (result === "ok" || result === "off") setTimeout(() => location.reload(), 1500);
};
window.onShared = () => {
  if (busy) return; // يبقى محفوظاً، ويظهر بعد انتهاء الجدولة
  const text = native.takeShared();
  if (text) showProxy(text);
};
$("proxyForm").onsubmit = (e) => {
  e.preventDefault();
  proxyWaiting(true);
  $("proxyResult").textContent = "جاري الفحص…";
  native.setProxy($("proxyText").value, $("proxyForm").elements.kind.value === "http");
};
$("proxyOff").onclick = () => {
  proxyWaiting(true);
  native.clearProxy();
};
for (const b of document.querySelectorAll(".openProxy")) {
  b.hidden = !native;
  b.onclick = () => showProxy();
}
if (native) window.onShared();

$("retry").onclick = () => location.reload();
for (const b of document.querySelectorAll(".openVpn")) {
  b.hidden = !native;
  b.onclick = () => native.openVpnSettings();
}

begin();
