import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { cleanKey } from "../src/ai.js";
import { newJob, takeBatch, remaining, safeMinutes, paceOf, PACES } from "../src/plan.js";

for (const bad of [0, 61, 1.5]) assert.throws(() => newJob("g", ["/a"], bad, 1, 0));
{
  const job = newJob("g", ["/a", "/b"], 60, 4, 0);
  const batch = takeBatch(job, 100, 0);
  const plain = (list) => list.map(({ when, text }) => ({ when, text }));
  assert.equal(new Set(batch.map((m) => m.id)).size, 5);
  assert.deepEqual(plain(batch.slice(0, 3)), [
    { when: 3600, text: "/a" }, { when: 7200, text: "/b" }, { when: 10800, text: "/a" }]);
  assert.equal(batch.length, 5);
  assert.equal(remaining(job), 8);
  job.trying = [batch[0]]; // فشلت وفات وقتها: تأخذ وقتاً جديداً ثم تكمل البقية
  assert.equal(remaining(job), 4);
  const again = takeBatch(job, 2, 20000);
  assert.equal(again[0].id, batch[0].id);
  assert.deepEqual(plain(again), [{ when: 21600, text: "/a" }, { when: 25200, text: "/b" }]);
  assert.equal(remaining(job), 4);
}

{
  const job = newJob("g", ["/a"], 10, 3, 0, { start: 5000 }); // أول رسالة وقت البداية
  assert.deepEqual(takeBatch(job, 100, 0).map((m) => m.when), [5000, 5600, 6200]);
  const late = newJob("g", ["/a"], 10, 1, 0); // التطبيق كان مسدود وفات الوقت
  assert.equal(takeBatch(late, 100, 9000)[0].when, 9600);
  assert.equal(paceOf({ safe: true }), PACES.medium); // جدول من نسخة 4.0
  assert.deepEqual([safeMinutes(1, 2), safeMinutes(1, 9), safeMinutes(20, 2), safeMinutes(1, 99)], [5, 9, 20, 60]);
}

{
  const key = `AIza${"b-_9".repeat(9)}`;
  for (const t of [key, `\u200f${key}\u200e`, ` ${key}\n`, `المفتاح: "${key}".`, `key=${key}`.replace("key=", "key ")]) assert.equal(cleanKey(t), key);
  assert.equal(cleanKey(`AQ.${"Ab8_".repeat(10)}`), `AQ.${"Ab8_".repeat(10)}`);
  assert.equal(cleanKey("هلو"), "");
}

const { chromium } = createRequire(import.meta.url)("playwright");
const shots = process.env.SHOTS;
const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: 380, height: 800 }, deviceScaleFactor: 2 });
page.setDefaultTimeout(8000);
const go = (p, name) => p.click(`[data-tab="${name}"]`);
const count = (p, text) => p.locator("#count", { hasText: text }).waitFor({ state: "attached" });
/** يختار مجموعات الجدولة بالضبط. */
const target = async (p, ...names) => {
  await go(p, "new");
  await p.click("#groupOpen");
  for (const name of await p.locator("#groupList bdi").allTextContents()) {
    const b = p.locator("#groupList button").filter({ has: p.getByText(name, { exact: true }) });
    if ((await b.getAttribute("aria-pressed") === "true") !== names.includes(name)) await b.click();
  }
  await p.click("#groupSheet .close");
};
const pick = async (p, name) => {
  await p.click("#groupOpen");
  await p.locator("#groupList button", { hasText: name }).click();
};
const errors = [];
page.on("pageerror", (e) => errors.push(e.message));
const shot = (n) => shots && page.screenshot({ path: `${shots}/${n}.png`, fullPage: true });

// نفس عنوان التطبيق الحقيقي؛ التخزين غير ثابت مع file://
const ORIGIN = "https://appassets.androidplatform.net";
await page.route(`${ORIGIN}/**`, (r) =>
  r.fulfill({ path: `dist-mock${new URL(r.request().url()).pathname}` }));
await page.goto(`${ORIGIN}/index.html`);
await shot("setup");
await page.evaluate((h) => { window.QasedaNative = { fetchKeys: () => window.onKeys(7, h) }; }, "b".repeat(32));
await page.click("summary");
await page.click("#fetchKeys");
await page.locator("#ask").waitFor();
assert.deepEqual(await page.evaluate(() => JSON.parse(localStorage.account)), { apiId: 7, apiHash: "b".repeat(32) });
// الإدخال اليدوي يبقى متاحاً
await page.evaluate(() => localStorage.clear());
await page.reload();
await page.click("summary");
await page.fill("#apiId", "1");
await page.fill("#apiHash", "a".repeat(32));
await page.click("#manual button");
const answer = async (label, value) => {
  await page.locator("#askLabel", { hasText: label }).waitFor();
  await page.fill("#askInput", value);
  await page.click("#ask button");
};
await answer("رقم الهاتف", "+9640000000");
await answer("الكود", "999");
await page.locator("#status.error", { hasText: "الكود غير صحيح" }).waitFor();
await answer("الكود", "12345");
await answer("كلمة السر", "x");

await count(page, "0 من 100");
await page.click("#addMessage");
await page.locator("#messages textarea").nth(1).fill("/c");
await go(page, "new");
  await page.fill("#messages textarea", "/a_b_");
await page.fill("#minutes", "61");
assert(await page.isDisabled("#submit"));
await page.fill("#minutes", "1");
await page.fill("#repeats", "251");
assert(await page.isDisabled("#submit"));
await page.fill("#repeats", "2");
await page.click("#submit");
await page.locator("#status", { hasText: "تمت جدولة 4" }).waitFor();
await page.locator("#reload:enabled").waitFor();
assert.deepEqual(await page.locator("#list bdi").allTextContents(), ["/a_b_", "/c", "/a_b_", "/c"]);
await go(page, "new");
  await page.fill("#messages textarea", "🌙 قصيدة   اليوم 🌙\n\n   سطر بعد فراغ\n@my_user");
await page.click('#messages .remove'); // حذف الرسالة الثانية
await page.click('[data-repeats="100"]');
await page.click('[data-for="minutes"][data-step="1"]');
assert.equal(await page.inputValue("#minutesRange"), "2");
assert.equal(await page.textContent("#totalCount"), "100");
await page.click("#messages .keep");
for (const scheme of ["dark", "light"]) {
  await page.emulateMedia({ colorScheme: scheme });
  for (const name of ["new", "list", "settings"]) {
    await go(page, name);
    await shot(`${name}-${scheme}`);
  }
}
await go(page, "new");
await page.click("#groupOpen");
await shot("groups");
assert.equal(await page.evaluate(() => window.onBack()), true); // زر الرجوع يسد النافذة
assert(await page.isHidden("#groupSheet"));
assert.equal(await page.evaluate(() => window.onBack()), false);
await go(page, "list");
assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), 380);

await page.locator("#list .item button").first().click();
await count(page, "3 من 100");
await page.locator("#clear:enabled").click();
await shot("alert");
await page.click("#alertCancel");
assert.equal(await page.locator("#list .item").count(), 3);
await page.click("#clear");
await page.click("#alertOk");
await count(page, "0 من 100");
// مجموعة هو عضو فيها فقط
await page.click("#groupOpen");
assert.deepEqual(await page.locator("#groupList bdi").allTextContents(), ["مجموعتي", "مجموعة ثانية"]);
await page.fill("#groupSearch", "ثانية");
assert.equal(await page.locator("#groupList bdi").count(), 1);
await page.click("#groupSheet .close");
await target(page);
assert(await page.isDisabled("#submit")); // بدون مجموعة
await target(page, "مجموعة ثانية");
await go(page, "new");
  await page.fill("#messages textarea", "/m");
await page.fill("#repeats", "1");
await page.click("#submit");
await count(page, "1 من 100");
await pick(page, "مجموعتي");
await count(page, "0 من 100");
await page.reload();
await page.locator("#home").waitFor(); // الجلسة محفوظة، والمسودة أيضاً
assert.equal(await page.inputValue("#messages textarea"), "/m");
// بدون VPN: رسالة واضحة، والدخول ما ينحذف
await page.evaluate(() => localStorage.setItem("offline", "1"));
await page.reload();
await page.locator("#offline").waitFor();
await shot("offline");
await page.evaluate(() => localStorage.removeItem("offline"));
await page.click("#retry");
await page.locator("#home").waitFor();
// البروكسي: مشاركة رابط، رفض، ثم حفظ
await page.addInitScript(() => {
  let shared = localStorage.shareUsed ? "" : "https://t.me/socks?server=1.2.3.4&port=1080";
  localStorage.shareUsed = 1;
  window.QasedaNative = {
    proxyLabel: () => localStorage.proxy || "",
    takeShared: () => { const s = shared; shared = ""; return s; },
    setProxy: (t) => setTimeout(() => {
      if (t.includes("dead")) return window.onProxy("dead");
      localStorage.proxy = "SOCKS5 1.2.3.4:1080";
      window.onProxy("ok");
    }, 50),
    clearProxy: () => { localStorage.removeItem("proxy"); window.onProxy("off"); },
  };
});
await page.reload();
await page.locator("#proxy").waitFor();
const link = await page.inputValue("#proxyText");
assert.match(link, /1\.2\.3\.4/);
await shot("proxy");
await page.fill("#proxyText", "https://t.me/proxy?server=dead");
await page.click("#proxySave");
await page.locator("#proxyResult", { hasText: "ما يوصل" }).waitFor();
await page.fill("#proxyText", link);
await Promise.all([page.waitForEvent("load"), page.click("#proxySave")]);
await page.locator("#home").waitFor();
assert(await page.isHidden("#proxy"));
await go(page, "settings");
await page.locator("[data-pane=settings] .openProxy").click();
await page.locator("#proxyNow", { hasText: "1.2.3.4:1080" }).waitFor();
await Promise.all([page.waitForEvent("load"), page.click("#proxyOff")]);
await go(page, "settings");
await page.locator("[data-pane=settings] .openProxy").click();
assert(await page.isHidden("#proxyOff"));

assert.deepEqual(errors, []);

// الدخول العادي: Telegram Web وهمي في صفحة ثانية، والواجهة تتحكم به كما في الأندرويد
{
  const context = await browser.newContext({ viewport: { width: 380, height: 800 } });
  const fake = await context.newPage();
  await fake.setContent(`<script>
    const people = [], talk = {}, replies = [];
    function say(id, message, ago = 60, out = false) {
      let u = people.find((u) => u.id === id);
      if (!u) people.push(u = { id, name: "شخص " + id, unread: 0, pFlags: id === 13 ? { bot: true } : {} });
      u.unread++;
      (talk[id] ??= []).push({ id: next++, message, date: Date.now() / 1000 - ago | 0, pFlags: { out }, peer_id: { user_id: id } });
    }
    let items = [], next = 1; const flooded = new Set();
    const chats = {
      5: { title: "مجموعة عضو", pFlags: {} },
      6: { title: "مجموعتي", pFlags: { creator: true } },
      7: { title: "قديمة", pFlags: {}, migrated_to: {} },
      8: { title: "مقفولة", pFlags: {} },
      9: { title: "قناة", pFlags: {} },
    };
    var rootScope = { myId: 0, managers: {
      apiManager: { logOut() { rootScope.myId = 0; }, async invokeApi(method, p, o) {
        if (o.floodMaxTimeout !== 0) throw { type: "BAD" };
        if (method === "messages.getHistory") return { users: [], messages: [...talk[p.peer.id]].reverse() };
        if (method === "messages.sendMessage" && p.peer.id > 0) {
          if (p.schedule_date) throw { type: "BAD" };
          replies.push([p.peer.id, p.message]);
          say(p.peer.id, p.message, 0, true);
          people.find((u) => u.id === p.peer.id).unread = 0;
          return {};
        }
        const peer = p.peer.id;
        if (method === "messages.getScheduledHistory")
          return { messages: items.filter((m) => m.peer === peer) };
        if (method === "messages.deleteScheduledMessages") {
          items = items.filter((m) => !p.id.includes(m.id));
          return {};
        }
        if (method !== "messages.sendMessage" || !(p.schedule_date > Date.now() / 1000)) throw { type: "BAD" };
        if (p.message === "/no") throw { type: "CHAT_WRITE_FORBIDDEN" };
        if (window.delay) await new Promise((r) => setTimeout(r, window.delay));
        if (window.offline) throw { type: "CONNECTION_FAILED" };
        if (items.some((m) => m.random === p.random_id)) throw { type: "RANDOM_ID_DUPLICATE" };
        if (window.floodEvery && items.length % window.floodEvery === window.floodEvery - 1 && !flooded.has(items.length)) {
          flooded.add(items.length);
          throw { type: "FLOOD_WAIT_2" };
        }
        if (window.limited) throw { type: "PEER_FLOOD" };
        if (window.forbid === peer) throw { type: "CHAT_WRITE_FORBIDDEN" };
        if (items.filter((m) => m.peer === peer).length >= 100) throw { type: "SCHEDULE_TOO_MUCH" };
        items.push({ id: next++, random: p.random_id, peer, date: p.schedule_date, message: p.message });
        // وصلت الرسالة لكن ضاع الجواب
        if (window.loseReply) { window.loseReply = false; throw { type: "CONNECTION_FAILED" }; }
        return { updates: [] };
      } },
      dialogsStorage: { async getDialogs({ filterId }) {
        if (window.stuck) throw { type: "CONNECTION_FAILED" };
        return { isEnd: true, dialogs: [...(filterId ? [-6] : [100, -5, -7, -8, -9]).map((peerId) => ({ peerId })),
          ...(filterId ? [] : people.map((u) => ({ peerId: u.id, unread_count: u.unread, top_message: talk[u.id].at(-1).id })))] };
      } },
      appPeersManager: { isAnyGroup: async (id) => id !== -9, getInputPeerById: async (id) => ({ id }) },
      appUsersManager: { getUser: async (id) => { const u = people.find((u) => u.id === id); return u && { first_name: u.name, pFlags: u.pFlags }; } },
      appChatsManager: { getChat: async (id) => chats[id] },
      appMessagesManager: {
        getMessageByPeer: async (id, mid) => talk[id]?.find((m) => m.id === mid),
        canSendToPeer: async (id) => id !== -8,
      },
    } };
  </script>`);
  // about:blank بدون تخزين
  await fake.evaluate(() => Object.defineProperty(window, "localStorage", { value: { getItem: () => null } }));
  const app = await context.newPage();
  app.setDefaultTimeout(8000);
  app.on("pageerror", (e) => errors.push(e.message));
  await app.route(`${ORIGIN}/**`, (r) =>
    r.fulfill({ path: `dist-mock${new URL(r.request().url()).pathname}` }));
  const shown = [];
  await app.exposeFunction("_site", (what) => { shown.push(what); });
  await app.exposeFunction("_eval", (code) => fake.evaluate((c) => (0, eval)(c) ?? null, code));
  await app.addInitScript(() => {
    window.QasedaNative = {
      proxyLabel: () => "", takeShared: () => "", siteOpen: () => _site("open"),
      siteShow: () => _site("show"), siteHide: () => _site("hide"), background: (t) => _site("bg:" + t),
      siteEval: (id, code) => _eval(code).then((r) => window.onSite(id, r)),
    };
  });
  await app.goto(`${ORIGIN}/index.html`);
  await app.click("#webLogin");
  await app.waitForFunction(() => window.onSiteCancel);
  while (!shown.includes("show")) await app.waitForTimeout(50);
  await app.evaluate(() => window.onSiteCancel()); // المستخدم ألغى
  await app.locator("#setup").waitFor();
  await app.click("#webLogin");
  await fake.evaluate(() => { rootScope.myId = 42; }); // المستخدم دخل
  await count(app, "0 من 100");
  assert.equal(shown.at(-1), "hide");
  await app.click("#groupOpen");
  assert.deepEqual(await app.locator("#groupList bdi").allTextContents(), ["مجموعتي", "مجموعة عضو"]);
  await app.click("#groupSheet .close");
  const FULL = "✦ كلام   بفراغات ✦\n\n   سطر ثاني\n@my_user '\"</script>";
  await go(app, "new");
  await app.fill("#messages textarea", FULL);
  await app.fill("#repeats", "2");
  await app.fill("#minutes", "1");
  await app.click("#submit");
  await app.locator("#status", { hasText: "تمت جدولة رسالتين" }).waitFor();
  await app.locator("#reload:enabled").waitFor();
  assert.deepEqual(await app.locator("#list bdi").allTextContents(), [FULL, FULL]);
  await go(app, "new");
  await app.fill("#messages textarea", "/no");
  await app.fill("#repeats", "1");
  await app.click("#submit");
  await app.locator("#status.error", { hasText: "صلاحية الكتابة" }).waitFor();
  assert((await app.locator(".job").count()) === 0);
  await app.locator("#list .item button").first().click();
  await count(app, "1 من 100");
  await app.reload(); // الدخول محفوظ
  await count(app, "1 من 100");

  // 100 رسالة مع تأخير شبكة ثانية كاملة لكل رسالة
  await go(app, "list");
  await app.click("#clear");
  await app.click("#alertOk");
  await count(app, "0 من 100");
  await fake.evaluate(() => { window.delay = 1000; window.floodEvery = 30; window.loseReply = true; });
  await go(app, "new");
  await app.fill("#messages textarea", "/fast");
  await app.fill("#minutes", "1");
  await app.fill("#repeats", "100");
  const started = Date.now();
  await app.click("#submit");
  await app.locator("#status", { hasText: "تمت جدولة 100" }).waitFor({ timeout: 60000 });
  console.log(`100 رسالة: ${Math.round((Date.now() - started) / 1000)} ثانية`);
  const times = await fake.evaluate(() => { window.delay = 0; window.floodEvery = 0; return items.map((m) => m.date); });
  assert.equal(new Set(times).size, 100); // بدون تكرار
  times.sort((a, b) => a - b).slice(1).forEach((t, i) => assert.equal(t - times[i], 60));
  assert(shown.some((x) => x.startsWith("bg:انجدولت 9")));
  await fake.evaluate(() => { items = []; });
  await app.reload();
  await count(app, "0 من 100");

  // أكثر من 100: يعبّي الأماكن، ينتظر، ثم يكمل بالخلفية
  await fake.evaluate(() => {
    for (let i = 0; i < 97; i++)
      items.push({ id: next++, peer: -6, date: Date.now() / 1000 + 1e5, message: "old" });
  });
  await go(app, "new");
  await app.click("#addMessage");
  await app.locator("#messages textarea").nth(1).fill("/y");
  await go(app, "new");
  await app.fill("#messages textarea", "/x");
  await app.fill("#minutes", "3");
  await app.fill("#repeats", "3");
  await app.click("#submit");
  await app.locator(".job p", { hasText: "انجدولت 3 من 6" }).waitFor();
  await app.locator(".job button").waitFor();
  await app.locator("#status", { hasText: "امتلأت الـ 100" }).waitFor();
  assert(shown.at(-1).startsWith("bg:انجدولت 3 من 6"));
  assert(await app.isDisabled("#submit"));
  const total = () => fake.evaluate(() => items.length);
  const drop = (n) => fake.evaluate((n) => { // انرسلت n رسالة
    for (let i = 0; i < n; i++) items.splice(items.findIndex((m) => m.message === "old"), 1);
  }, n);
  await app.locator("#reload:enabled").waitFor();
  await drop(9); // 91: لا يضيف بعد
  await app.click("#reload");
  await count(app, "91 من 100");
  await app.waitForTimeout(700);
  assert.equal(await total(), 91);
  // 90 والاتصال مقطوع، ثم رجع
  await drop(1);
  await fake.evaluate(() => { window.offline = true; });
  await app.locator("#reload:enabled").waitFor();
  await app.evaluate(() => { window.onTick(); });
  await app.locator("#status", { hasText: "انقطع الاتصال" }).waitFor();
  await fake.evaluate(() => { window.offline = false; });
  await app.reload(); // انغلق التطبيق وانفتح: يكمل وحده
  await app.locator("#status", { hasText: "تمت جدولة 6" }).waitFor();
  const job = await fake.evaluate(() => items.filter((m) => /^.[xy]$/.test(m.message)).map((m) => [m.message, m.date]));
  assert.deepEqual(job.map((m) => m[0]), ["/x", "/y", "/x", "/y", "/x", "/y"]);
  job.slice(1).forEach((m, i) => assert.equal(m[1] - job[i][1], 180));
  assert.equal(shown.at(-1), "bg:");

  // أكثر من مجموعة: كل وحدة تمتلئ كاملة وبدون تكرار
  const per = () => fake.evaluate(() => [-6, -5].map((p) =>
    new Set(items.filter((m) => m.peer === p).map((m) => m.date)).size));
  const send = async (repeats) => {
    await fake.evaluate(() => { items = []; });
    await target(app, "مجموعتي", "مجموعة عضو");
    if (await app.locator("#messages .remove").count()) await app.click("#messages .remove");
    await app.fill("#messages textarea", "/multi");
    await app.fill("#repeats", String(repeats));
    if (shots && repeats === 100) await app.screenshot({ path: `${shots}/multi-new.png` });
    await app.click("#submit");
  };
  await app.locator("#reload:enabled").waitFor();
  await send(100);
  await app.locator("#status", { hasText: "تمت جدولة 200 رسالة في مجموعتين" }).waitFor({ timeout: 30000 });
  assert.deepEqual(await per(), [100, 100]);
  assert.equal(await total(), 200);
  // مجموعة ترفض: الثانية تكمل
  await fake.evaluate(() => { window.forbid = -6; });
  await app.locator("#reload:enabled").waitFor();
  await send(3);
  await app.locator("#status.error", { hasText: "تمت جدولة 3 رسائل. «مجموعتي»" }).waitFor();
  assert.deepEqual(await per(), [0, 3]);
  await fake.evaluate(() => { window.forbid = 0; });
  // أكثر من 100 لكل مجموعة: جدولين، نوقف واحد والثاني يكمل
  await app.locator("#reload:enabled").waitFor();
  await send(102);
  await app.locator("#status", { hasText: "باقي 4" }).waitFor({ timeout: 30000 });
  assert.deepEqual(await per(), [100, 100]);
  assert.equal(await app.locator(".job").count(), 2);
  if (shots) await app.screenshot({ path: `${shots}/multi-list.png` });
  await app.locator(".job", { hasText: "مجموعتي" }).locator("button").click();
  assert.equal(await app.locator(".job").count(), 1);
  await fake.evaluate(() => { items = items.filter((m, i) => m.peer === -6 ? i > 12 : m.id % 5); });
  const before = await per();
  assert(before[1] <= 90);
  await app.reload();
  await app.locator("#status", { hasText: "تمت جدولة 102" }).waitFor();
  assert.deepEqual(await per(), [before[0], before[1] + 2]);
  assert.equal(shown.at(-1), "bg:");
  // إعداد خاص لكل مجموعة: رسالة وفاصل وبداية مختلفة
  await app.locator("#reload:enabled").waitFor();
  await fake.evaluate(() => { items = []; });
  await target(app, "مجموعتي", "مجموعة عضو");
  await app.fill("#messages textarea", "/one");
  await app.fill("#minutes", "7");
  await app.fill("#repeats", "2");
  await app.check("#custom");
  const chip = (name) => app.locator("#chips button").filter({ has: app.getByText(name, { exact: true }) }).click();
  await chip("مجموعة عضو");
  assert.equal(await app.inputValue("#messages textarea"), "/one"); // تبدأ بنسخة
  await app.fill("#messages textarea", "");
  assert(await app.isDisabled("#submit"));
  await app.locator("#summary", { hasText: "«مجموعة عضو»: اكتب الرسالة" }).waitFor();
  await app.fill("#messages textarea", "/two");
  await app.fill("#minutes", "20");
  await app.fill("#repeats", "3");
  const at = await app.evaluate(() => {
    const d = new Date(Date.now() + 2 * 3600e3);
    return [d.toTimeString().slice(0, 5), Math.floor(d.setSeconds(0, 0) / 1000)];
  });
  await app.fill("#start", at[0]);
  if (shots) await app.screenshot({ path: `${shots}/custom.png`, fullPage: true });
  await chip("مجموعتي");
  assert.deepEqual([await app.inputValue("#messages textarea"), await app.inputValue("#minutes"), await app.inputValue("#start")], ["/one", "7", ""]);
  await app.reload(); // كلها محفوظة
  await app.locator("#reload:enabled").waitFor();
  await chip("مجموعة عضو");
  assert.equal(await app.inputValue("#messages textarea"), "/two");
  assert.equal(await app.textContent("#totalCount"), "5");
  await app.uncheck("#custom");
  await app.check("#custom"); // إطفاء بالغلط ما يضيّع الإعدادات
  await chip("مجموعتي");
  assert.equal(await app.inputValue("#messages textarea"), "/one");
  await app.click("#submit");
  await app.locator("#status", { hasText: "تمت جدولة 5 رسائل في مجموعتين" }).waitFor();
  const rows = await fake.evaluate(() => [-6, -5].map((p) => items.filter((m) => m.peer === p).map((m) => [m.message, m.date])));
  assert.deepEqual(rows.map((x) => x.map((m) => m[0])), [["/one", "/one"], ["/two", "/two", "/two"]]);
  assert.equal(rows[0][1][1] - rows[0][0][1], 420);
  assert.deepEqual(rows[1].map((m) => m[1]), [0, 1200, 2400].map((x) => at[1] + 3 + x));
  // رسالة محفوظة
  await app.locator("#reload:enabled").waitFor();
  await go(app, "new");
  await app.click("#messages .keep");
  await app.click("#templatesOpen");
  await app.click("#templateList .use");
  assert.equal(await app.locator("#messages textarea").nth(1).inputValue(), "/one");
  await app.click("#templatesOpen");
  await app.click("#templateList .danger");
  assert(await app.isHidden("#templatesOpen"));
  await app.click("#messages .remove");
  await app.uncheck("#custom");

  // الحماية: فاصل 5 على الأقل، ودقيقة بين المجموعات، والتقييد يوقف بدون حذف الجدول
  await fake.evaluate(() => { items = []; });
  await app.fill("#minutes", "1");
  await app.fill("#start", "");
  await app.check("#safe");
  await app.locator("#minutesText", { hasText: "كل 5 دقايق بسبب الحماية" }).waitFor();
  if (shots) await app.screenshot({ path: `${shots}/safe.png`, fullPage: true });
  await app.click("#submit");
  await app.locator("#status", { hasText: "تمت جدولة 4 رسائل" }).waitFor();
  const calm = await fake.evaluate(() => [-6, -5].map((p) => items.filter((m) => m.peer === p).map((m) => m.date)));
  assert.equal(calm[0][1] - calm[0][0], 300);
  assert.equal(calm[1][0] - calm[0][0], 60);
  await fake.evaluate(() => { items = []; window.limited = true; });
  await app.locator("#reload:enabled").waitFor();
  await go(app, "new");
  await app.click("#submit");
  await app.locator("#status.error", { hasText: "وقفنا كل الجداول 24 ساعة" }).waitFor();
  assert.equal(await app.locator(".job", { hasText: "ينتظر لحد باچر" }).count(), 2);
  await fake.evaluate(() => { window.limited = false; });
  await app.locator("#reload:enabled").waitFor();
  await app.evaluate(() => window.onTick());
  await app.waitForTimeout(500);
  assert.equal(await total(), 0); // ما يحاول قبل الوقت
  await app.locator(".job button").first().click();
  await app.locator(".job button").first().click();
  await go(app, "new");
  await app.uncheck("#safe");

  // سرعة محمية: وحدة وحدة وبينها راحة، والاختيار محفوظ
  await app.locator(".paceRow span", { hasText: "محمية" }).click();
  await app.locator("#paceText", { hasText: "5 إلى 6" }).waitFor();
  if (shots) await app.screenshot({ path: `${shots}/pace.png`, fullPage: true });
  await app.reload();
  await app.locator("#reload:enabled").waitFor();
  assert(await app.isChecked("[value=calm]"));
  await target(app, "مجموعتي");
  await app.fill("#repeats", "3");
  const slow = Date.now();
  await app.click("#submit");
  await app.locator("#status", { hasText: "تمت جدولة 3" }).waitFor();
  assert(Date.now() - slow >= 5000);
  assert.equal(await total(), 3);
  await app.locator("#reload:enabled").waitFor();
  await target(app, "مجموعتي", "مجموعة عضو");
  await app.locator(".paceRow span", { hasText: "سريعة" }).click();

  // الرد التلقائي: ذكاء وهمي، وكل من يراسل إلا البوتات والمستثنين والرسائل القديمة
  const asked = [];
  const GOOD = `AIza${"g".repeat(35)}`;
  let mode = "ok";
  await app.route("https://generativelanguage.googleapis.com/**", async (route) => {
    const q = route.request();
    const cors = { "access-control-allow-origin": "*", "access-control-allow-headers": "*" };
    if (q.method() === "OPTIONS") return route.fulfill({ status: 200, headers: cors });
    if (q.headers()["x-goog-api-key"] !== GOOD)
      return route.fulfill({ status: 400, headers: cors, json: { error: { details: [{ reason: "API_KEY_INVALID" }] } } });
    if (mode === "quota" || (mode === "lite" && !q.url().includes("lite")))
      return route.fulfill({ status: 429, headers: cors, json: {} });
    if (mode === "html") return route.fulfill({ status: 403, headers: cors, body: "<html>" });
    if (q.method() === "GET") return route.fulfill({ headers: cors, json: { models: [] } });
    const body = q.postDataJSON();
    asked.push(body);
    const said = body.contents[0].parts[0].text;
    const out = said.includes("تمام") ? { reply: "", needsOwner: false }
      : said.includes("وين بيتك") ? { reply: "راح يرد عليك بنفسه", needsOwner: true } : { reply: "السعر 10", needsOwner: false };
    return route.fulfill({ headers: cors, json: { candidates: [{ content: { parts: [{ text: "x", thought: true }, { text: JSON.stringify(out) }] } }] } });
  });
  await fake.evaluate(() => { say(11, "رسالة قديمة", 600); say(13, "بوت"); say(777000, "Login code: 12345"); });
  await app.locator("#reload:enabled").waitFor();
  await go(app, "replies");
  await app.locator("#replyOn").click(); // بدون مفتاح: يفتح شاشة المفتاح
  await app.fill("#aiKey", "wrong".repeat(8));
  await app.click("#keySave");
  await app.locator("#keyResult", { hasText: "غير صحيح" }).waitFor();
  mode = "html";
  await app.fill("#aiKey", `\u200f${GOOD}\u200e`); // حروف مخفية من النسخ
  await app.click("#keySave");
  await app.locator("#keyResult", { hasText: "تمنع" }).waitFor();
  mode = "ok";
  await app.click("#keySave");
  await app.locator("#keyState", { hasText: "مضاف" }).waitFor();
  await app.locator("#replyOn").click();
  await app.locator("#replyInfo", { hasText: "اكتب معلومات" }).waitFor();
  assert(!(await app.isChecked("#replyOn")));
  await app.fill("#about", "السعر 10 آلاف");
  await app.fill("#tryText", "شكد السعر؟");
  await app.click("#tryButton");
  await app.locator("#tryResult", { hasText: "السعر 10" }).waitFor();
  assert(asked.at(-1).systemInstruction.parts[0].text.includes("السعر 10 آلاف"));
  await fake.evaluate(() => { window.stuck = true; });
  await app.click("#skipOpen");
  await app.locator("#skipList .again").waitFor();
  await fake.evaluate(() => { window.stuck = false; });
  await app.click("#skipList .again");
  await app.locator("#skipList [aria-pressed]").first().waitFor();
  assert.deepEqual(await app.locator("#skipList bdi").allTextContents(), ["شخص 11"]);
  await app.click("#skipSheet .close");
  await app.locator("#replyOn").click();
  assert(shown.at(-1).startsWith("bg:الرد التلقائي"));
  const answers = () => fake.evaluate(() => replies);
  const poll = async () => { await app.evaluate(() => window.onTick()); await app.waitForTimeout(1500); };
  await poll();
  assert.deepEqual(await answers(), []); // قبل التشغيل
  const since = (s) => app.evaluate((s) => { const r = JSON.parse(localStorage.replies); r.since -= s; localStorage.replies = JSON.stringify(r); }, s);
  await since(120);
  await app.reload();
  await app.locator("#reload:enabled").waitFor();
  await fake.evaluate(() => { say(12, "هلو"); say(12, "شكد السعر"); say(14, "وين بيتك"); say(15, "تمام"); say(16, "بعده يكتب", 0); });
  mode = "lite"; // خلص حد الأول: يستخدم الثاني
  await poll();
  await poll();
  assert.deepEqual(await answers(), [[12, "السعر 10\n\n🤖 رد آلي"], [14, "راح يرد عليك بنفسه\n\n🤖 رد آلي"]]);
  assert(!JSON.stringify(asked).includes("Login code"));
  await go(app, "replies");
  assert.equal(await app.locator(".logItem").count(), 2);
  assert.equal(await app.locator(".logItem b").count(), 1);
  if (shots) await app.screenshot({ path: `${shots}/replies.png`, fullPage: true });
  await app.click("#skipOpen");
  await app.locator("#skipList button", { hasText: "شخص 12" }).click();
  if (shots) await app.screenshot({ path: `${shots}/skip.png` });
  await app.click("#skipSheet .close");
  // الرد على شخص واحد فقط
  await app.locator(".segments span", { hasText: "أشخاص أختارهم" }).click(); // تنفتح القائمة وحدها
  await app.locator("#skipList button").first().waitFor();
  await app.fill("#skipSearch", "16");
  assert.equal(await app.locator("#skipList button").count(), 1);
  await app.locator("#skipList button", { hasText: "شخص 16" }).click();
  await app.click("#skipSheet .close");
  assert.equal(await app.textContent("#skipCount"), "شخص 16");
  if (shots) await app.screenshot({ path: `${shots}/one.png` });
  await fake.evaluate(() => { say(14, "سؤال"); say(12, "سؤال"); say(16, "شكد؟"); });
  await poll();
  assert.deepEqual((await answers()).slice(2).map((x) => x[0]), [16]);
  await app.locator(".segments span", { hasText: "الكل" }).click();
  assert.equal(await app.textContent("#skipCount"), "شخص 12"); // المستثنين محفوظين
  mode = "quota";
  await fake.evaluate(() => { people.find((u) => u.id === 16).unread = 0; say(12, "ثاني"); say(14, "ثاني"); });
  await poll();
  await app.locator("#replyInfo", { hasText: "الحد المجاني" }).waitFor();
  assert.equal((await answers()).length, 3);
  await app.locator("#replyOn").click();
  assert.equal(shown.at(-1), "bg:");

  // جدول محفوظ من نسخة 3.0
  await app.evaluate(() => localStorage.setItem("job", JSON.stringify({ group: "-5", messages: ["/old"], minutes: 5, total: 1, done: 0, last: 0, trying: [], filling: true })));
  const id = await app.evaluate(() => JSON.parse(localStorage.draft).groups);
  await app.evaluate((g) => localStorage.setItem("job", JSON.stringify({ ...JSON.parse(localStorage.job), group: g })), id[1]);
  await app.reload();
  await app.locator("#status", { hasText: "تمت جدولة رسالة وحدة" }).waitFor();
  assert.equal(await app.evaluate(() => localStorage.job), undefined);

  // الخروج يرجع لشاشة الدخول
  await go(app, "settings");
  await app.locator("#logout:enabled").click();
  await app.click("#alertOk");
  await app.locator("#setup").waitFor();
  assert.deepEqual(errors, []);
}

// قراءة المفاتيح من نسخة تقريبية لصفحات my.telegram.org
const pages = {
  "/": '<a href="/apps">API development tools</a>',
  "/auth": '<input id="my_login_phone">',
  "/apps": `<form id="app_create_form"><input name="app_title"><input name="app_shortname">
    <input type="radio" name="app_platform" value="android"><input name="app_url"><textarea name="app_desc"></textarea>
    <button type="submit" disabled>Create</button></form>
    <script>
      const seen = {}, form = document.forms[0];
      form.oninput = (e) => {
        seen[e.target.name] = e.target.value;
        form.querySelector("button").disabled = !(seen.app_title && seen.app_shortname && seen.app_url && seen.app_desc);
      };
    </script>`,
};
const site = await browser.newPage();
await site.route("https://my.telegram.org/**", (r) =>
  r.fulfill({ contentType: "text/html", body: pages[new URL(r.request().url()).pathname] }));
const script = readFileSync("src/keys.js", "utf8");
await site.goto("https://my.telegram.org/auth?to=apps");
assert.equal((await site.evaluate(script)).state, "login");
await site.goto("https://my.telegram.org/");
await Promise.all([site.waitForURL("**/apps"), site.evaluate(script)]);
assert.equal((await site.evaluate(script)).state, "create");
assert.match(await site.inputValue('[name="app_shortname"]'), /^[a-z0-9]{5,32}$/);
assert(await site.isChecked('[value="android"]'));
assert(await site.isEnabled("button")); // الموقع لاحظ الكتابة
await site.fill('[name="app_title"]', "");
await site.evaluate(script);
assert.equal(await site.inputValue('[name="app_title"]'), ""); // ما نكتب فوق تعديل المستخدم
pages["/apps"] = `<label>App api_id:</label><div><span><strong>12345</strong></span></div>
  <label>App api_hash:</label><div><span>${"0a".repeat(16)}</span></div>`;
await site.reload();
assert.deepEqual(await site.evaluate(script), { state: "done", apiId: 12345, apiHash: "0a".repeat(16) });
pages["/apps"] = `<label>api_id</label><input value="678"><button>Copy</button>
  <label>api_hash</label><input value="${"0b".repeat(16)}">`;
await site.reload();
assert.deepEqual(await site.evaluate(script), { state: "done", apiId: 678, apiHash: "0b".repeat(16) });
pages["/apps"] = "Loading";
await site.reload();
assert.equal((await site.evaluate(script)).state, "wait");
await browser.close();
console.log("UI OK");
