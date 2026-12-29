const test = require('node:test'), assert = require('node:assert');
const E = require('../engine.js'), P = require('../presets.js');
const cfg = E.makeConfig();
const army = { warrior: 20, archer: 20, giant: 6, bomber: 4, balloon: 3 };

test('القواعد الجاهزة سليمة بلا تداخل', () => {
  for (const k in P) assert.equal(E.cleanBase(P[k].base).length, P[k].base.length, k);
});
test('المحاكاة ثابتة: نفس الخطة تعطي نفس النتيجة', () => {
  const p = E.naivePlan(army, cfg);
  assert.deepEqual(E.simulate(P.fort.base, p, cfg, 0), E.simulate(P.fort.base, p, cfg, 0));
});
test('الخطة المختارة تتفوق على الإنزال الساذج وتستخدم الجيش كما هو', () => {
  for (const k in P) {
    const t = Date.now(), best = E.bestPlan(P[k].base, army, cfg), naive = E.simulate(P[k].base, E.naivePlan(army, cfg), cfg, 0);
    console.log(k, 'naive', naive, 'best', best.result, Date.now() - t, 'ms');
    assert.ok(best.result.score >= naive.score, k);
    const n = {}; best.plan.forEach(g => { n[g.u] = (n[g.u] || 0) + g.n; });
    assert.deepEqual(n, army);
    assert.equal(E.toOrders(best.plan, cfg).length, 53);
  }
});
test('السور المغلق يوقف الأرضي ولا يوقف الجوي', () => {
  const base = [{ t: 'castle', x: 10, y: 10 }];
  for (let i = 8; i <= 15; i++) for (const [x, y] of [[i, 8], [i, 15], [8, i], [15, i]]) base.push({ t: 'wall', x, y });
  const b = E.cleanBase(base), broke = u => { const s = new E.Battle(b, [{ u, n: 3, p: .1, spread: 0, at: 0 }], cfg, 0); s.run(); return s.blds.filter(w => w.t === 'wall' && w.hp <= 0).length; };
  assert.ok(broke('warrior') > 0);
  const s = new E.Battle(b, [{ u: 'dragon', n: 1, p: .1, spread: 0, at: 0 }], cfg, 0); s.run();
  assert.ok(s.castle.hp <= 0);
});
test('المدفع لا يصيب الجو والمضاد لا يصيب الأرض', () => {
  const run = (t, u) => { const s = new E.Battle([{ t, x: 11, y: 11 }], [{ u, n: 1, p: .1, spread: 0, at: 0 }], cfg, 0); s.run(); return s.units[0].hp; };
  assert.equal(run('cannon', 'balloon'), cfg.troops.balloon.hp);
  assert.equal(run('airdef', 'warrior'), cfg.troops.warrior.hp);
  assert.ok(run('tower', 'balloon') < cfg.troops.balloon.hp);
});
test('المدخلات الخاطئة لا تكسر شيئاً', () => {
  assert.deepEqual(E.cleanBase([{ t: '__proto__', x: 5, y: 5 }, { t: 'house', x: 99, y: 1 }, null, { t: 'house', x: 5, y: 5 }, { t: 'house', x: 6, y: 5 }]), [{ t: 'house', x: 5, y: 5 }]);
  assert.equal(E.bestPlan([], army, cfg), null);
  assert.equal(E.bestPlan(P.fort.base, {}, cfg), null);
  assert.equal(E.makeConfig({ troops: { giant: { hp: -5, dps: 'x' } } }).troops.giant.hp, cfg.troops.giant.hp);
});
