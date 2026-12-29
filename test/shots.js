// يصور اللعبة التجريبية لاختبار التعرف: node test/shots.js
const { chromium } = require('playwright'), fs = require('fs'), path = require('path');
(async () => {
  const dir = path.join(__dirname, 'shots'), src = path.join(__dirname, '..'), b = await chromium.launch();
  const p = await b.newPage({ viewport: { width: 800, height: 360 }, deviceScaleFactor: 2 });
  await p.route('http://game/**', r => { const n = new URL(r.request().url()).pathname.slice(1), f = n === 'game.html' ? path.join(src, 'android/testgame/src/main/assets', n) : path.join(src, n); return fs.existsSync(f) ? r.fulfill({ path: f }) : r.fulfill({ status: 404 }); });
  for (const base of ['citadel', 'fort']) {
    await p.goto('http://game/game.html?zoom=1&base=' + base); await p.waitForTimeout(400);
    if (base === 'fort') await p.evaluate(() => { game.left.bomber = 0; }).then(() => p.waitForTimeout(200));
    await p.screenshot({ path: path.join(dir, base + '.png') });
    const t = await p.evaluate(() => { const o = [], S = game.S; for (const k of game.cards()) o.push(['t', k.k, k.x, k.y + k.r * .1, k.r * 1.7, k.r * 1.5]); for (const b of game.B.blds) if (b.t !== 'wall') { const [x, y] = game.iso(b.cx, b.cy); o.push(['b', b.t, x, y, b.s * S * 1.35, b.s * S * 1.35]); } for (const [x, y] of [[0, 0], [24, 0], [24, 24], [0, 24]]) o.push(['c', 'corner', ...game.iso(x, y), 0, 0]); return o.map(r => r.map(v => typeof v === 'number' ? (v * 2).toFixed(1) : v).join(' ')).join('\n'); });
    fs.writeFileSync(path.join(dir, base + '.txt'), t + '\n');
  }
  await b.close();
})();
