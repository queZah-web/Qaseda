// الرد التلقائي على المحادثات الخاصة
import { answer, checkKey, cleanKey } from "./ai.js";

const POLL_MS = 15_000;
const SETTLE = 8; // ثواني ننتظرها حتى يخلص الشخص كتابة رسائله
const MAX_AGE = 3 * 3600; // ما نرد على رسالة قديمة
const MAX_DAILY = 20; // لكل شخص باليوم، حتى لا يعلق بحوار ويا بوت ثاني
const LABEL = "🤖 رد آلي";
const $ = (id) => document.getElementById(id);
const nowSec = () => Math.floor(Date.now() / 1000);

const AI_ERRORS = {
  KEY: "المفتاح غير صحيح أو ملغي. غيّره من «مفتاح الذكاء».",
  REGION: "Google ما تسمح من هذا البلد. بدّل دولة الـ VPN.",
  QUOTA: "خلص الحد المجاني حالياً. نحاول وحدنا بعد 10 دقايق.",
  NET: "ما وصلنا لخدمة الذكاء. تأكد من النت أو الـ VPN.",
  SLOW: "خدمة الذكاء تأخرت بالجواب. جرّب مرة ثانية أو بدّل سيرفر الـ VPN.",
  BLOCKED: "الـ VPN أو الشبكة تمنع خدمة الذكاء. بدّل سيرفر الـ VPN.",
  DENIED: "Google رفضت المفتاح لهذه الخدمة. سوي مفتاح جديد من نفس الصفحة.",
  BUSY: "خدمة الذكاء مشغولة. نحاول وحدنا بعد شوية.",
  BAD: "خدمة الذكاء رفضت الطلب.",
};

/** النص مع التفاصيل، حتى نعرف السبب من صورة الشاشة. */
const aiError = (e) => AI_ERRORS[e.ai] + (e.detail ? `\n\u2068${e.detail}\u2069` : "");

const state = {
  on: false, key: "", about: "", label: true, since: 0, until: 0,
  who: "all", done: {}, skip: {}, only: {}, log: [], day: "", counts: {},
  ...JSON.parse(localStorage.getItem("replies") || "{}"),
};
/** قائمة الأشخاص حسب الاختيار: المستثنين من الكل، أو المختارين فقط. */
const people = () => (state.who === "some" ? state.only : state.skip);
const allowed = (id) => (state.who === "some" ? Boolean(state.only[id]) : !state.skip[id]);
const save = () => localStorage.setItem("replies", JSON.stringify(state));

/** app: أدوات من main.js. changed() يحدّث خدمة الخلفية بعد التشغيل أو الإيقاف. */
export function setupReplies(app) {
  let running = false;
  let info = "";

  function render() {
    $("replyOn").checked = state.on;
    $("replyInfo").textContent = info
      || (state.who === "some" && !Object.keys(state.only).length ? "اختار شخص واحد على الأقل حتى يرد عليه."
        : state.on ? "شغال. خلي التطبيق والـ VPN شغالين حتى يرد."
          : state.who === "some" ? "يرد على الأشخاص اللي تختارهم فقط" : "يرد على كل من يراسلك بالخاص");
    $("replyInfo").classList.toggle("danger", Boolean(info));
    $("keyState").textContent = state.key ? "مضاف ✓" : "مطلوب";
    const names = Object.values(people());
    $("skipCount").textContent = names.length === 1 ? names[0] : names.length || "ماكو";
    $("skipLabel").textContent = state.who === "some" ? "يرد على" : "ما يرد على";
    for (const x of document.querySelectorAll("[name=who]")) x.checked = x.value === state.who;
    $("replyLabel").checked = state.label;
    $("replyLogBox").hidden = !state.log.length;
    $("replyLog").replaceChildren(...state.log.map((x) => {
      const row = document.createElement("div");
      const head = document.createElement("p");
      const name = document.createElement("bdi");
      const said = document.createElement("p");
      const reply = document.createElement("p");
      row.className = "pad logItem";
      name.textContent = x.name;
      head.append(name, ` ${app.clock(x.at)}`);
      if (x.needs) {
        const b = document.createElement("b");
        b.textContent = "يحتاجك";
        head.append(b);
      }
      said.dir = reply.dir = "auto";
      said.textContent = x.text;
      reply.className = "reply";
      reply.textContent = x.reply || "ما رد عليه";
      row.append(head, said, reply);
      return row;
    }));
  }
  function problem(text, seconds = 0) {
    info = text;
    state.until = nowSec() + seconds;
    save();
    render();
  }

  async function sendOnce(chat, text) {
    const id = (crypto.getRandomValues(new BigUint64Array(1))[0] >> 1n).toString();
    for (let i = 0; ; i++) {
      try {
        return await app.withTimeout(app.tg().say(chat, text, id), 30);
      } catch (e) {
        const code = e?.errorMessage || e?.message;
        if (code === "RANDOM_ID_DUPLICATE") return; // وصلت من المحاولة السابقة
        if (i >= 2 || !["TIMEOUT", "CONNECTION_FAILED"].includes(code)) throw e;
      }
    }
  }

  async function handle(chat) {
    const history = await app.withTimeout(app.tg().history(chat), 30);
    const last = history.at(-1);
    if (!last || last.out || last.id <= (state.done[chat.id] || 0)) return;
    const { reply, needsOwner } = await answer({ key: state.key, about: state.about, history });
    if (!state.on || !allowed(chat.id)) return; // انطفى أثناء التفكير
    state.done[chat.id] = last.id; // قبل الإرسال، حتى لا نرد مرتين أبداً
    save();
    if (reply) await sendOnce(chat, state.label ? `${reply}\n\n${LABEL}` : reply);
    state.counts[chat.id] = (state.counts[chat.id] || 0) + 1;
    if (reply || needsOwner) state.log = [
      { name: chat.name, text: last.text.slice(0, 300), reply, needs: needsOwner, at: nowSec() }, ...state.log,
    ].slice(0, 30);
    save();
    render();
  }

  async function poll() {
    if (running || !state.on || !app.ready() || nowSec() < state.until) return;
    running = true;
    try {
      const day = new Date().toDateString();
      if (state.day !== day) Object.assign(state, { day, counts: {} });
      const chats = await app.withTimeout(app.tg().chats(), 30);
      const from = Math.max(state.since, nowSec() - MAX_AGE);
      for (const chat of chats) {
        if (!state.on) break;
        if (!chat.unread || chat.out || chat.date < from || !allowed(chat.id)) continue;
        if (chat.last <= (state.done[chat.id] || 0) || (state.counts[chat.id] || 0) >= MAX_DAILY) continue;
        if (Math.abs(nowSec() - chat.date) < SETTLE) continue;
        await handle(chat);
      }
      if (info && state.on) problem("");
    } catch (e) {
      if (e.ai) problem(aiError(e), { QUOTA: 600, KEY: 600, REGION: 300 }[e.ai] || 60);
      else if (app.limited(e)) {
        state.on = false;
        problem(`${app.explain(e)} طفّينا الرد التلقائي حتى يرتاح حسابك.`);
        app.changed();
      } else problem(app.explain(e), e?.seconds || 30);
    } finally {
      running = false;
    }
  }
  setInterval(poll, POLL_MS);

  $("about").value = state.about;
  $("about").oninput = () => {
    state.about = $("about").value;
    save();
    if (info && !state.on && state.about.trim()) problem(""); // انحل التنبيه
  };
  $("replyOn").onchange = () => {
    const want = $("replyOn").checked;
    info = "";
    if (want && !state.key) {
      render();
      return openKey();
    }
    if (want && !state.about.trim()) {
      problem("اكتب معلومات عنك أولاً، حتى يعرف شنو يجاوب.");
      return $("about").focus();
    }
    state.on = want;
    state.since = nowSec(); // الرسائل الجديدة فقط
    state.until = 0;
    save();
    render();
    app.changed();
  };
  $("replyLabel").onchange = () => {
    state.label = $("replyLabel").checked;
    save();
  };

  function openKey() {
    $("aiKey").value = state.key;
    $("keyResult").textContent = "";
    $("keyOff").hidden = !state.key;
    $("keySheet").showModal();
  }
  $("keyOpen").onclick = openKey;
  $("keyForm").onsubmit = async (e) => {
    e.preventDefault();
    const key = cleanKey($("aiKey").value);
    if (!key) {
      $("keyResult").textContent = "هذا مو مفتاح كامل. انسخه من زر النسخ بصفحة Google: حروف وأرقام إنجليزية طويلة بدون فراغات.";
      return;
    }
    $("aiKey").value = key;
    $("keySave").disabled = true;
    $("keyResult").textContent = "جاري الفحص…";
    try {
      await checkKey(key);
      state.key = key;
      problem("");
      $("keySheet").close();
      app.notice("المفتاح يشتغل وانحفظ ✓");
    } catch (x) {
      $("keyResult").textContent = x.ai ? aiError(x) : app.explain(x);
    }
    $("keySave").disabled = false;
  };
  $("keyOff").onclick = () => {
    state.key = "";
    state.on = false;
    problem("");
    app.changed();
    $("keySheet").close();
  };

  $("tryForm").onsubmit = async (e) => {
    e.preventDefault();
    if (!state.key) return openKey();
    $("tryButton").disabled = true;
    $("tryResult").textContent = "يفكر…";
    try {
      const { reply, needsOwner } = await answer({
        key: state.key, about: state.about || "ماكو", history: [{ out: false, text: $("tryText").value }],
      });
      $("tryResult").textContent = (reply || "ما يحتاج رد.") + (needsOwner ? "\n\n(ينبهك أن هذه تحتاجك)" : "");
    } catch (x) {
      $("tryResult").textContent = x.ai ? aiError(x) : app.explain(x);
    }
    $("tryButton").disabled = false;
  };

  const note = (text) => {
    const p = document.createElement("p");
    p.className = "pad";
    p.textContent = text;
    $("skipList").replaceChildren(p);
  };
  for (const x of document.querySelectorAll("[name=who]")) x.onchange = () => {
    state.who = x.value;
    save();
    render();
    if (state.who === "some" && !Object.keys(state.only).length) openPeople();
  };
  async function openPeople() {
    const some = state.who === "some";
    $("skipTitle").textContent = some ? "يرد على" : "ما يرد على";
    $("skipHint").textContent = some
      ? "اضغط على اسم الشخص حتى تطلع يمه ✓، وبعدها «تم». إذا ما يظهر، خليه يدزلك رسالة أول."
      : "اضغط على اسم الشخص اللي ترد عليه بنفسك، مثل أهلك، حتى تطلع يمه ✓.";
    $("skipSearch").value = "";
    const chosen = people();
    note("جاري التحميل…");
    $("skipSearch").oninput = null;
    if (!$("skipSheet").open) $("skipSheet").showModal();
    let chats = [];
    for (let i = 0; ; i++) {
      try {
        chats = await app.withTimeout(app.tg().chats(), 20);
        break;
      } catch (e) {
        if (i < 1) continue;
        note(`ما كدرنا نجيب الأشخاص.\n${app.explain(e)}`);
        const again = document.createElement("button");
        again.className = "cell again";
        again.textContent = "إعادة المحاولة";
        again.onclick = openPeople;
        return $("skipList").append(again);
      }
    }
    // المختارين أولاً، ثم الأحدث محادثة
    const names = new Map([...Object.entries(chosen), ...chats.map((c) => [c.id, c.name])]);
    const show = () => {
      const query = $("skipSearch").value.trim().toLowerCase();
      const found = [...names].filter(([, name]) => name.toLowerCase().includes(query));
      if (!found.length) return note(names.size ? "ماكو شخص بهذا الاسم." : "ماكو محادثات خاصة.");
      $("skipList").replaceChildren(...found.map(([id, name]) => {
        const b = document.createElement("button");
        const n = document.createElement("bdi");
        b.className = "cell";
        n.textContent = name;
        b.append(n);
        const mark = document.createElement("i"); // دائرة فارغة توضح أن السطر ينضغط
        if (!chosen[id]) b.append(mark);
        if (chosen[id]) b.append(app.icon("check"));
        b.ariaPressed = String(Boolean(chosen[id]));
        b.onclick = () => {
          if (chosen[id]) delete chosen[id];
          else chosen[id] = name;
          save();
          render();
          const top = $("skipSheet").scrollTop;
          show();
          $("skipSheet").scrollTop = top;
        };
        return b;
      }));
    };
    $("skipSearch").oninput = show;
    show();
  }
  $("skipOpen").onclick = openPeople;
  $("logClear").onclick = () => {
    state.log = [];
    save();
    render();
  };
  render();

  return {
    poll,
    isOn: () => state.on,
    /** عند الخروج: بيانات الحساب تنحذف، والمفتاح والمعلومات تبقى. */
    reset() {
      Object.assign(state, { on: false, done: {}, skip: {}, only: {}, log: [], counts: {}, until: 0 });
      info = "";
      save();
      render();
    },
  };
}
