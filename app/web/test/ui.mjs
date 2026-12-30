import assert from "node:assert/strict";
import { createRequire } from "node:module";
import { pathToFileURL } from "node:url";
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

await page.goto(pathToFileURL("dist-mock/index.html").href);
await page.fill("#apiId", "1");
await page.fill("#apiHash", "a".repeat(32));
await shot("setup");
await page.click("#setup button");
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
assert.deepEqual(errors, []);
await browser.close();
console.log("UI OK");
