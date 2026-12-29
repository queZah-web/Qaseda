const test = require('node:test'), assert = require('node:assert');
const { snap, planAttack } = require('../bridge.js'), P = require('../presets.js'), E = require('../engine.js');
const army = { giant: 6, warrior: 20, archer: 20 };
const seen = P.fort.base.filter(b => b.t !== 'wall').map((b, i) => ({ t: b.t, x: b.x + E.DEFAULTS.buildings[b.t].size / 2 + Math.sin(i) * .4, y: b.y + E.DEFAULTS.buildings[b.t].size / 2 + Math.cos(i) * .4 }));
test('مواضع غير دقيقة من الشاشة تصبح قاعدة سليمة', () => { const b = snap(seen); assert.equal(b.length, seen.length); assert.equal(E.cleanBase(b).length, b.length); });
test('الخطة تنزل كل الجيش على الحافة', () => {
  const r = planAttack({ seen, army, budget: 60 }); assert.equal(r.orders.length, 46);
  for (const o of r.orders) assert.ok(o.x >= 0 && o.y >= 0 && o.x < 24 && o.y < 24 && (o.x < 2 || o.y < 2 || o.x > 22 || o.y > 22));
});
test('هدف الموارد يأخذ موارد لا تقل عن هدف النجوم', () => {
  const small = { goblin: 14, giant: 2 }, f = goal => planAttack({ seen, army: small, budget: 120, goal }).loot;
  assert.ok(f('loot') >= f('stars')); assert.ok(f('loot') > 0);
});
test('لا مبانٍ أو لا جيش', () => { assert.equal(planAttack({ seen: [{ t: 'x', x: 1, y: 1 }], army }).error, 'base'); assert.equal(planAttack({ seen, army: {} }).error, 'army'); });
test('الحد الزمني يعيد خطة كاملة حتى على هاتف بطيء', () => { const t = Date.now(), r = planAttack({ seen, army, budget: 1e6, maxMs: 200 }); assert.equal(r.orders.length, 46); assert.ok(Date.now() - t < 1500); });
