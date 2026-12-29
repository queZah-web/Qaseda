/* يحول ما رآه التطبيق على الشاشة إلى قاعدة على الشبكة، ثم يطلب الخطة من المحرك.
   seen: [{t, x, y}] مركز كل مبنى بإحداثيات الشبكة (كسور مقبولة). */
(function (root) {
  const E = root.Engine || require('./engine.js');
  function snap(seen) {
    const out = [];
    for (const b of seen) {
      const d = E.DEFAULTS.buildings[b.t];
      if (!d || !isFinite(b.x) || !isFinite(b.y) || (b.t === 'castle' && out.some(o => o.t === 'castle'))) continue;
      const wx = b.x - d.size / 2, wy = b.y - d.size / 2;
      let best = null, bd = 3.01; // لا نبعد المبنى أكثر من 3 مربعات عن مكانه
      for (let y = Math.floor(wy) - 3; y <= wy + 4; y++) for (let x = Math.floor(wx) - 3; x <= wx + 4; x++) {
        const m = Math.hypot(x - wx, y - wy);
        if (m < bd && E.fits(out, b.t, x, y)) { bd = m; best = { t: b.t, x, y }; }
      }
      if (best) out.push(best);
    }
    return out;
  }
  function planAttack(input) {
    const cfg = E.makeConfig(), all = input.seen || [], armed = all.some(b => (E.DEFAULTS.buildings[b.t] || {}).dps);
    // لا نعرف أي مبنى هو الدفاع: نفترض الأسوأ، وإلا خرجت خطة تتجاهل النيران كلها
    const base = snap(armed ? all : all.map(b => b.t === 'house' ? { ...b, t: 'tower' } : b));
    if (!base.some(b => b.t !== 'wall')) return { error: 'base' };
    const best = E.bestPlan(base, input.army || {}, cfg, { budget: input.budget || 160, maxMs: input.maxMs || Infinity, goal: input.goal });
    if (!best) return { error: 'army' };
    return { percent: best.result.percent, stars: best.result.stars, loot: best.result.loot, placed: base.length, orders: E.toOrders(best.plan, cfg) };
  }
  const api = { snap, planAttack };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.Bridge = api;
})(typeof self !== 'undefined' ? self : this);
