const test = require('node:test'), assert = require('node:assert');
const { planAttack } = require('../bridge.js'), P = require('../presets.js'), E = require('../engine.js');
// ما يراه التطبيق بلا تعليم: قلعة وبيوت فقط، وجنود بأدوار مقدّرة من عددهم
const seen = P.citadel.base.filter(b => b.t !== 'wall').map(b => { const s = E.DEFAULTS.buildings[b.t].size / 2; return { t: b.t === 'castle' ? 'castle' : 'house', x: b.x + s, y: b.y + s }; });
test('قاعدة مجهولة وجيش مجهول: خطة كاملة وسريعة', () => {
  const r = planAttack({ seen, army: { giant: 21, warrior: 29 }, budget: 160, maxMs: 2500 });
  assert.equal(r.orders.length, 50);
  const b = new E.Battle(P.citadel.base, [], E.makeConfig(), 0); // تُنفَّذ على القاعدة الحقيقية بدفاعاتها
  b.queue = r.orders.map(o => ({ u: o.troop, at: o.at, x: o.x, y: o.y, jx: 0, jy: 0 })); assert.ok(b.run().percent >= 50, 'percent ' + b.percent);
  assert.ok(r.orders[49].at <= 16, 'آخر جندي عند ' + r.orders[49].at);
});
