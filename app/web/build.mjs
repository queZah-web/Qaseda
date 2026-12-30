// يبني الواجهة إلى dist (أو dist-mock بتليجرام وهمي للاختبار)
import { build } from "esbuild";
import { nodeModulesPolyfillPlugin } from "esbuild-plugins-node-modules-polyfill";
import { cpSync, mkdirSync, readFileSync } from "node:fs";
import { resolve } from "node:path";

const mock = process.argv.includes("--mock");
const out = mock ? "dist-mock" : "dist";
const mockTelegram = {
  name: "mock-telegram",
  setup: (b) => b.onResolve({ filter: /^\.\/tg\.js$/ }, () => ({ path: resolve("test/mock-tg.js") })),
};
mkdirSync(out, { recursive: true });
cpSync("src/index.html", `${out}/index.html`);
cpSync("src/keys.js", `${out}/keys.js`);
for (const f of ["arabic", "latin"])
  cpSync(`node_modules/@fontsource-variable/vazirmatn/files/vazirmatn-${f}-wght-normal.woff2`, `${out}/vazirmatn-${f}.woff2`);
const version = /versionName "(.+)"/.exec(readFileSync("../android/app/build.gradle", "utf8"))[1];
cpSync("src/style.css", `${out}/style.css`);
await build({
  entryPoints: ["src/main.js"],
  outfile: `${out}/app.js`,
  bundle: true,
  minify: !mock,
  format: "iife",
  target: "chrome90",
  define: { global: "globalThis", VERSION: JSON.stringify(version) },
  plugins: [...(mock ? [mockTelegram] : []), nodeModulesPolyfillPlugin({ globals: { Buffer: true, process: true } })],
});
