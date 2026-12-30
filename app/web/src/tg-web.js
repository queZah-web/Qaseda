// الجدولة من خلال Telegram Web الرسمي (web.telegram.org/k) المفتوح خلف الواجهة.
// المستخدم يدخل بنفسه في الموقع، ونحن نستدعي دوال الموقع نفسه.
const POLL_MS = 250;
const waiting = new Map();
let nextId = Math.floor(Math.random() * 1e9);
let cancel;

window.onSite = (id, result) => {
  waiting.get(id)?.(result);
  waiting.delete(id);
};
window.onSiteCancel = () => cancel?.();

const pause = (ms) => new Promise((r) => setTimeout(r, ms));
const evaluate = (code) =>
  new Promise((resolve) => {
    const id = nextId++;
    waiting.set(id, resolve);
    window.QasedaNative.siteEval(id, code);
  });

/** ينفّذ fn(managers, ...args) داخل الموقع. fn لا ترى أي متغير من هذا الملف. */
async function call(fn, ...args) {
  const id = nextId++;
  await evaluate(`(() => {
    const box = (window.__qaseda ??= {});
    (async () => (${fn})(rootScope.managers, ...${JSON.stringify(args)}))().then(
      (value) => { box[${id}] = { value }; },
      (e) => { box[${id}] = { error: String(e?.type || e?.message || e) }; }
    );
  })()`);
  for (let missing = 0; ; await pause(POLL_MS)) {
    const r = await evaluate(`(() => {
      const box = window.__qaseda;
      if (!box) return { lost: true };
      const r = box[${id}];
      delete box[${id}];
      return r || {};
    })()`);
    // الصفحة أعيد تحميلها أو انقطعت
    if (!r || r.lost) {
      if (++missing > 8) throw new Error("CONNECTION_FAILED");
    } else if ("error" in r) {
      const flood = /^(?:FLOOD|SLOWMODE)(?:_PREMIUM)?_WAIT_(\d+)/.exec(r.error);
      throw Object.assign(new Error(r.error), flood ? { seconds: Number(flood[1]) } : {});
    } else if ("value" in r) return r.value;
  }
}

/** "in" أو "out"، أو null إذا الموقع ما زال يتحمّل. */
const state = () =>
  evaluate(`(() => {
    if (typeof rootScope !== "object" || !rootScope.managers) return null;
    if (Number(rootScope.myId) > 0) return "in";
    const saved = JSON.parse(localStorage.getItem("account1") || "{}");
    return saved.userId ? null : "out";
  })()`);

export async function connect() {
  window.QasedaNative.siteOpen();
  for (let i = 0; i < 100; i++) {
    const s = await state();
    if (s) return s === "in";
    await pause(POLL_MS);
  }
  throw new Error("CONNECTION_FAILED");
}

export async function login() {
  let cancelled = false;
  cancel = () => { cancelled = true; };
  window.QasedaNative.siteShow();
  while ((await state()) !== "in") {
    if (cancelled) throw new Error("CANCELLED");
    await pause(POLL_MS);
  }
  window.QasedaNative.siteHide();
  return "web";
}

export async function logout() {
  await call((m) => { m.apiManager.logOut(); });
  // ننتظر خروج الموقع فعلاً، حتى لا يدخل من جديد بالحساب القديم
  for (let i = 0; i < 40 && (await state()) === "in"; i++) await pause(POLL_MS);
}

/** المجموعات التي يقدر المستخدم يكتب فيها. */
export const groups = () =>
  call(async (m) => {
    const ids = new Set();
    for (const filterId of [0, 1]) { // الرئيسية ثم المؤرشفة
      for (let i = 0, before = -1; i < 20; i++) {
        const r = await m.dialogsStorage.getDialogs({ limit: 2000, filterId });
        r.dialogs.forEach((d) => ids.add(d.peerId));
        if (r.isEnd || r.dialogs.length === before) break;
        before = r.dialogs.length;
      }
    }
    const list = await Promise.all([...ids].map(async (id) => {
      if (Number(id) > 0 || !(await m.appPeersManager.isAnyGroup(id))) return;
      const chat = await m.appChatsManager.getChat(-id);
      if (!chat || chat.migrated_to || !(await m.appMessagesManager.canSendToPeer(id))) return;
      return { id: String(id), name: chat.title, admin: Boolean(chat.pFlags?.creator || chat.admin_rights), peer: id };
    }));
    return list.filter(Boolean);
  });

// نستدعي التليجرام مباشرة عبر الموقع بدل sendText، لأنها تنتظر بصمت إذا طلب التليجرام الانتظار.
// floodMaxTimeout: 0 يرجع لنا مدة الانتظار فوراً.
const api = (group, method, params) =>
  call(async (m, peerId, method, params) => {
    const peer = await m.appPeersManager.getInputPeerById(peerId);
    const r = await m.apiManager.invokeApi(method, { peer, ...params }, { floodMaxTimeout: 0 });
    return (r?.messages || []).map((x) => ({ id: x.id, when: x.date, text: x.message || "[وسائط]" }));
  }, group.peer, method, params);

export const scheduled = async (group) =>
  (await api(group, "messages.getScheduledHistory", { hash: "0" })).sort((a, b) => a.when - b.when);

export const schedule = (group, { when, text, id }) =>
  api(group, "messages.sendMessage", { message: text, random_id: id, schedule_date: when });

export const remove = (group, ids) =>
  api(group, "messages.deleteScheduledMessages", { id: ids });

/** يعيد تحميل الموقع إذا علق اتصاله. */
export const reset = () => window.QasedaNative.siteReload?.();
