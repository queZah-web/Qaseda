import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { buildPlan } from "../src/plan.js";

for (const bad of [0, 61, 1.5]) assert.throws(() => buildPlan(["/a"], bad, 1, 0));
assert.deepEqual(buildPlan(["/a", "/b"], 60, 2, 0).map((p) => [p.when, p.text]),
  [[3600, "/a"], [7200, "/b"], [10800, "/a"], [14400, "/b"]]);

const { chromium } = createRequire(import.meta.url)("playwright");
const shots = process.env.SHOTS;
const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: 380, height: 800 }, deviceScaleFactor: 2 });
page.setDefaultTimeout(8000);
const errors = [];
page.on("pageerror", (e) => errors.push(e.message));
page.on("dialog", (d) => d.accept());
const shot = (n) => shots && page.screenshot({ path: `${shots}/${n}.png`, fullPage: true });

// نفس عنوان التطبيق الحقيقي؛ التخزين غير ثابت مع file://
const ORIGIN = "https://appassets.androidplatform.net";
await page.route(`${ORIGIN}/**`, (r) =>
  r.fulfill({ path: `dist-mock${new URL(r.request().url()).pathname}` }));
await page.goto(`${ORIGIN}/index.html`);
await shot("setup");
await page.evaluate((h) => { window.QasedaNative = { fetchKeys: () => window.onKeys(7, h) }; }, "b".repeat(32));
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

await page.locator("#count", { hasText: "0 من 100" }).waitFor();
await page.fill("#messages", "/a_b_\n\n/c");
await page.fill("#minutes", "61");
assert(await page.isDisabled("#submit"));
await page.fill("#minutes", "1");
await page.fill("#repeats", "51");
assert(await page.isDisabled("#submit"));
await page.fill("#repeats", "2");
await page.click("#submit");
await page.locator("#status", { hasText: "تمت جدولة 4" }).waitFor();
assert.deepEqual(await page.locator("#list bdi").allTextContents(), ["/a_b_", "/c", "/a_b_", "/c"]);
await page.fill("#messages", "/a_b_\n/c");
await shot("home");
await page.emulateMedia({ colorScheme: "dark" });
await shot("home-dark");
assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), 380);

await page.locator("#list button").first().click();
await page.locator("#count", { hasText: "3 من 100" }).waitFor();
await page.locator("#clear:enabled").click();
await page.locator("#count", { hasText: "0 من 100" }).waitFor();
// مجموعة هو عضو فيها فقط
assert.deepEqual(await page.locator("#group optgroup").evaluateAll((g) => g.map((x) => x.textContent)), ["مجموعتي", "مجموعة ثانية"]);
await page.selectOption("#group", "2");
await page.locator("#count", { hasText: "0 من 100" }).waitFor();
await page.fill("#messages", "/m");
await page.fill("#repeats", "1");
await page.click("#submit");
await page.locator("#count", { hasText: "1 من 100" }).waitFor();
await page.selectOption("#group", "1");
await page.locator("#count", { hasText: "0 من 100" }).waitFor();
await page.reload();
await page.locator("#home").waitFor(); // الجلسة محفوظة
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
await page.click("#proxyOpen");
await page.locator("#proxyNow", { hasText: "1.2.3.4:1080" }).waitFor();
await Promise.all([page.waitForEvent("load"), page.click("#proxyOff")]);
await page.click("#proxyOpen");
assert(await page.isHidden("#proxyOff"));

assert.deepEqual(errors, []);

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
