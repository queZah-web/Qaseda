// يبني الواجهة إلى dist (أو dist-mock بتليجرام وهمي للاختبار)
import { build } from "esbuild";
import { nodeModulesPolyfillPlugin } from "esbuild-plugins-node-modules-polyfill";
import { cpSync, mkdirSync } from "node:fs";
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
cpSync("src/style.css", `${out}/style.css`);
await build({
  entryPoints: ["src/main.js"],
  outfile: `${out}/app.js`,
  bundle: true,
  minify: !mock,
  format: "iife",
  target: "chrome90",
  define: { global: "globalThis" },
  plugins: [...(mock ? [mockTelegram] : []), nodeModulesPolyfillPlugin({ globals: { Buffer: true, process: true } })],
});
