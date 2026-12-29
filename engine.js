/* محرك الهجوم: محاكاة المعركة + البحث عن أفضل خطة إنزال.
   لا يعتمد على المتصفح، فيمكن نقله إلى أي لعبة. */
(function (root) {
  'use strict';
  const G = 24;          // عدد مربعات الخريطة في كل ضلع
  const EDGE = 2;        // هامش الإنزال حول القاعدة
  const DT = 0.1;        // خطوة المحاكاة بالثواني
  const GAP = 0.05;      // بين جندي والذي بعده في الدفعة نفسها
  const LIMIT = 180;     // مدة المعركة بالثواني

  /* hits: g = أرضي، a = جوي، ga = الاثنان */
  const DEFAULTS = {
    buildings: {
      castle:  { name: 'القلعة',      size: 4, hp: 5200 },
      cannon:  { name: 'مدفع',        size: 2, hp: 1500, dps: 85, range: 6.5, every: 0.8, hits: 'g' },
      tower:   { name: 'برج سهام',    size: 2, hp: 1400, dps: 65, range: 7.5, every: 0.5, hits: 'ga' },
      mortar:  { name: 'هاون',        size: 2, hp: 1200, dps: 22, range: 9, min: 3, every: 4, splash: 1.6, hits: 'g' },
      airdef:  { name: 'مضاد جوي',    size: 2, hp: 1500, dps: 240, range: 8, every: 1, hits: 'a' },
      store:   { name: 'مخزن ذهب',    size: 3, hp: 2200, loot: 3 },
      elixir:  { name: 'مخزن إكسير',  size: 3, hp: 2200, loot: 3 },
      dark:    { name: 'دارك إكسير',  size: 2, hp: 1800, loot: 4 },
      house:   { name: 'بيت',         size: 2, hp: 900 },
      wall:    { name: 'سور',         size: 1, hp: 1500 }
    },
    /* goal: any = أقرب مبنى، def = الدفاعات أولاً، wall = الأسوار أولاً، loot = الموارد أولاً */
    troops: {
      warrior: { name: 'محارب',       space: 1, hp: 110, dps: 22, speed: 2.2, range: 0.9, every: 1, goal: 'any' },
      archer:  { name: 'رامية',       space: 1, hp: 48,  dps: 20, speed: 2.6, range: 3.5, every: 1, goal: 'any' },
      giant:   { name: 'عملاق',       space: 5, hp: 900, dps: 30, speed: 1.5, range: 1, every: 2, goal: 'def' },
      bomber:  { name: 'مفجّر أسوار', space: 2, hp: 70,  dps: 30, speed: 3, range: 0.9, every: 1, goal: 'wall', wallDmg: 1700, splash: 1.6 },
      goblin:  { name: 'غوبلن',       space: 1, hp: 60,  dps: 28, speed: 3.6, range: 0.9, every: 1, goal: 'loot' },
      wizard:  { name: 'ساحر',        space: 4, hp: 170, dps: 75, speed: 2, range: 3, every: 1.5, splash: 0.8, goal: 'any' },
      balloon: { name: 'منطاد',       space: 5, hp: 420, dps: 95, speed: 1.3, range: 0.6, every: 3, splash: 1.2, goal: 'def', air: true },
      dragon:  { name: 'تنين',        space: 20, hp: 2600, dps: 150, speed: 1.8, range: 2.5, every: 1.2, splash: 0.8, goal: 'any', air: true }
    }
  };

  const clone = o => JSON.parse(JSON.stringify(o));
  const has = (o, k) => Object.prototype.hasOwnProperty.call(o, k);

  /* يدمج أرقام المستخدم مع الأرقام الافتراضية ويتجاهل ما ليس رقماً موجباً */
  function makeConfig(over) {
    const c = clone(DEFAULTS);
    for (const g of ['buildings', 'troops'])
      for (const k of Object.keys((over && over[g]) || {}))
        if (has(c[g], k)) for (const f of ['hp', 'dps', 'range', 'speed', 'space']) {
          const v = Number(over[g][k][f]);
          if (has(c[g][k], f) && isFinite(v) && v > 0) c[g][k][f] = v;
        }
    return c;
  }

  function rng(seed) {
    let a = (seed * 2654435761) >>> 0;
    return () => {
      a = (a + 0x6D2B79F5) | 0;
      let t = Math.imul(a ^ (a >>> 15), 1 | a);
      t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
  }

  const fits = (base, t, x, y) => {
    const s = DEFAULTS.buildings[t].size;
    if (x < EDGE || y < EDGE || x + s > G - EDGE || y + s > G - EDGE) return false;
    return !base.some(b => {
      const z = DEFAULTS.buildings[b.t].size;
      return x < b.x + z && b.x < x + s && y < b.y + z && b.y < y + s;
    });
  };

  /* ينظف قاعدة قادمة من الخارج: أنواع معروفة، داخل الحدود، بلا تداخل، وقلعة واحدة */
  function cleanBase(raw) {
    const out = [];
    for (const b of Array.isArray(raw) ? raw : []) {
      if (!b || !has(DEFAULTS.buildings, b.t)) continue;
      const x = Number(b.x), y = Number(b.y);
      if (!Number.isInteger(x) || !Number.isInteger(y) || !fits(out, b.t, x, y)) continue;
      if (b.t === 'castle' && out.some(o => o.t === 'castle')) continue;
      out.push({ t: b.t, x, y });
    }
    return out;
  }

  /* نقطة على محيط الخريطة: p من 0 إلى 1 مع عقارب الساعة من أعلى اليسار */
  function edgePoint(p) {
    const m = 0.7, L = G - 2 * m;
    p = (((p % 1) + 1) % 1) * 4;
    const s = Math.floor(p), f = (p - s) * L;
    return s === 0 ? [m + f, m] : s === 1 ? [G - m, m + f] : s === 2 ? [G - m - f, G - m] : [m, G - m - f];
  }

  class Battle {
    constructor(base, plan, cfg, seed) {
      this.cfg = cfg; this.time = 0; this.over = false; this.fx = [];
      const r = rng((seed || 0) + 1);
      this.cells = new Int16Array(G * G).fill(-1);
      this.blds = base.map((b, i) => {
        const d = cfg.buildings[b.t];
        for (let y = b.y; y < b.y + d.size; y++) for (let x = b.x; x < b.x + d.size; x++) this.cells[y * G + x] = i;
        return { i, t: b.t, d, x: b.x, y: b.y, s: d.size, cx: b.x + d.size / 2, cy: b.y + d.size / 2, hp: d.hp, cd: 0, aim: null };
      });
      this.real = this.blds.filter(b => b.t !== 'wall');
      this.castle = this.blds.find(b => b.t === 'castle');
      this.queue = [];
      for (const g of plan) for (let k = 0; k < g.n; k++) {
        const off = g.n > 1 ? (k / (g.n - 1) - 0.5) * g.spread : 0;
        const [x, y] = edgePoint(g.p + off);
        this.queue.push({ u: g.u, at: g.at + k * GAP, x: x + (r() - .5) * .5, y: y + (r() - .5) * .5, jx: (r() - .5) * .6, jy: (r() - .5) * .6 });
      }
      this.queue.sort((a, b) => a.at - b.at);
      this.next = 0; this.units = []; this.alive = 0; this.paths = new Map();
      this.broken = 0;
      if (!this.real.length) this.over = true;
    }
    get percent() { return this.real.length ? Math.floor(100 * this.broken / this.real.length) : 0; }
    get stars() {
      return (this.percent >= 50 ? 1 : 0) + (this.castle && this.castle.hp <= 0 ? 1 : 0) + (this.real.length && this.percent === 100 ? 1 : 0);
    }
    /* نسبة الموارد التي دُمرت مخازنها */
    get loot() {
      let all = 0, got = 0;
      for (const b of this.real) if (b.d.loot) { all += b.d.loot; if (b.hp <= 0) got += b.d.loot; }
      return all ? Math.floor(100 * got / all) : 0;
    }
    gap(u, b) {
      const dx = Math.max(b.x - u.x, 0, u.x - b.x - b.s), dy = Math.max(b.y - u.y, 0, u.y - b.y - b.s);
      return Math.hypot(dx, dy);
    }
    pick(u) {
      const near = ok => {
        let best = null, bd = 1e9;
        for (const b of this.blds) if (b.hp > 0 && ok(b)) { const d = this.gap(u, b); if (d < bd) { bd = d; best = b; } }
        return best;
      };
      return (u.d.goal === 'def' && near(b => b.d.dps)) || (u.d.goal === 'wall' && near(b => b.t === 'wall')) || (u.d.goal === 'loot' && near(b => b.d.loot)) || near(b => b.t !== 'wall');
    }
    /* خريطة أقصر طريق إلى مبنى، مع كلفة إضافية لكسر السور */
    path(b) {
      let f = this.paths.get(b.i);
      if (f) return f;
      const dist = new Int32Array(G * G).fill(1e9), to = new Int16Array(G * G).fill(-1), q = [[]];
      for (let y = b.y; y < b.y + b.s; y++) for (let x = b.x; x < b.x + b.s; x++) { dist[y * G + x] = 0; q[0].push(y * G + x); }
      const cells = this.cells, isWall = c => cells[c] >= 0 && this.blds[cells[c]].t === 'wall';
      for (let d = 0; d < q.length; d++) {
        if (!q[d]) continue;
        for (const c of q[d]) {
          if (dist[c] !== d) continue;
          const cx = c % G, cy = (c / G) | 0, w = d > 0 && isWall(c);
          for (let dy = -1; dy <= 1; dy++) for (let dx = -1; dx <= 1; dx++) {
            if (!dx && !dy) continue;
            const x = cx + dx, y = cy + dy;
            if (x < 0 || y < 0 || x >= G || y >= G) continue;
            const v = y * G + x;
            if (cells[v] >= 0 && !isWall(v)) continue;
            const diag = dx && dy;
            if (diag && (w || isWall(v) || cells[cy * G + x] >= 0 || cells[y * G + cx] >= 0)) continue;
            const nd = d + (diag ? 14 : 10) + (w ? 70 : 0);
            if (nd < dist[v]) { dist[v] = nd; to[v] = c; (q[nd] || (q[nd] = [])).push(v); }
          }
        }
      }
      this.paths.set(b.i, to);
      return to;
    }
    hurt(b, dmg) {
      if (b.hp <= 0) return;
      b.hp -= dmg;
      if (b.hp > 0) return;
      for (let y = b.y; y < b.y + b.s; y++) for (let x = b.x; x < b.x + b.s; x++) this.cells[y * G + x] = -1;
      this.paths.clear();
      if (b.t !== 'wall') this.broken++;
      this.fx.push({ k: 'boom', x: b.cx, y: b.cy, r: b.s * .7, at: this.time });
    }
    strike(u, b) {
      u.moving = false;
      if (u.cd > 0) return;
      const d = u.d;
      u.cd = d.every;
      if (d.wallDmg && b.t === 'wall') {
        for (const w of this.blds) if (w.t === 'wall' && Math.hypot(w.cx - b.cx, w.cy - b.cy) <= d.splash) this.hurt(w, d.wallDmg);
        u.hp = 0; this.alive--;
        return;
      }
      if (d.range > 1.2) this.fx.push({ k: 'shot', x: u.x, y: u.y, z: d.air ? 1 : .3, tx: b.cx, ty: b.cy, by: u.t, at: this.time });
      const dmg = d.dps * d.every;
      if (d.splash) for (const o of this.blds) { if (o !== b && o.hp > 0 && this.gap({ x: b.cx, y: b.cy }, o) <= d.splash) this.hurt(o, dmg * .5); }
      this.hurt(b, dmg);
    }
    step() {
      if (this.over) return;
      this.time += DT;
      const T = this.time;
      while (this.next < this.queue.length && this.queue[this.next].at <= T) {
        const q = this.queue[this.next++], d = this.cfg.troops[q.u];
        this.units.push({ t: q.u, d, x: q.x, y: q.y, jx: q.jx, jy: q.jy, hp: d.hp, cd: 0, aim: null, moving: true, dir: 1 });
        this.alive++;
      }
      for (const u of this.units) {
        if (u.hp <= 0) continue;
        u.cd -= DT;
        if (!u.aim || u.aim.hp <= 0) u.aim = this.pick(u);
        const b = u.aim;
        if (!b) continue;
        if (this.gap(u, b) <= u.d.range) { this.strike(u, b); continue; }
        let gx = b.cx, gy = b.cy;
        if (!u.d.air) {
          const c = Math.floor(u.y) * G + Math.floor(u.x), n = this.path(b)[c];
          if (n >= 0) {
            const o = this.cells[n];
            if (o >= 0 && o !== b.i) { this.strike(u, this.blds[o]); continue; }
            gx = (n % G) + .5 + u.jx; gy = ((n / G) | 0) + .5 + u.jy;
          }
        }
        const dx = gx - u.x, dy = gy - u.y, m = Math.hypot(dx, dy), v = u.d.speed * DT;
        u.moving = true; if (Math.abs(dx) > .1) u.dir = Math.sign(dx);
        if (m > 0) { u.x += dx / m * Math.min(v, m); u.y += dy / m * Math.min(v, m); }
      }
      for (const b of this.blds) {
        const d = b.d;
        if (!d.dps || b.hp <= 0) continue;
        b.cd -= DT;
        const ok = u => { const m = Math.hypot(u.x - b.cx, u.y - b.cy); return m <= d.range + b.s / 2 && m >= (d.min || 0) ? m : -1; };
        if (!b.aim || b.aim.hp <= 0 || ok(b.aim) < 0) {
          b.aim = null; let bd = 1e9;
          for (const u of this.units) if (u.hp > 0 && d.hits.includes(u.d.air ? 'a' : 'g')) { const m = ok(u); if (m >= 0 && m < bd) { bd = m; b.aim = u; } }
        }
        if (!b.aim || b.cd > 0) continue;
        b.cd = d.every;
        const a = b.aim, dmg = d.dps * d.every;
        this.fx.push({ k: 'shot', x: b.cx, y: b.cy, z: 1, tx: a.x, ty: a.y - (a.d.air ? 1 : 0), by: b.t, at: T });
        for (const u of d.splash ? this.units : [a]) {
          if (u.hp <= 0 || (u !== a && (u.d.air || Math.hypot(u.x - a.x, u.y - a.y) > d.splash))) continue;
          u.hp -= dmg;
          if (u.hp <= 0) this.alive--;
        }
      }
      if (this.broken === this.real.length || T >= LIMIT || (!this.alive && this.next >= this.queue.length)) this.over = true;
    }
    run() { while (!this.over) { this.step(); this.fx.length = 0; } return this.result(); }
    result() {
      const s = this.stars, left = this.units.reduce((n, u) => n + (u.hp > 0 ? u.d.space : 0), 0);
      return { stars: s, percent: this.percent, loot: this.loot, time: Math.round(this.time), left, score: s * 100 + this.percent + left * .1 + (LIMIT - this.time) * .05 };
    }
  }

  const simulate = (base, plan, cfg, seed) => new Battle(base, plan, cfg || makeConfig(), seed).run();
  const armyList = (army, cfg) => Object.keys(cfg.troops).map(u => ({ u, n: Math.max(0, Math.floor(Number(army[u]) || 0)) })).filter(a => a.n);

  /* إنزال ساذج للمقارنة: كل الجيش من نقطة واحدة دفعة واحدة */
  const naivePlan = (army, cfg) => armyList(army, cfg).map(a => ({ ...a, p: .125, spread: .04, at: 0 }));

  /* بحث تطوري عن أفضل خطة. مولّد حتى تستطيع الواجهة عرض التقدم دون تجميد. */
  function* search(base, army, cfg, opt) {
    const { seed = 7, budget = 320, maxMs = Infinity, goal = 'stars' } = opt || {}, end = Date.now() + maxMs;
    const r = rng(seed), list = armyList(army, cfg);
    if (!list.length || !base.some(b => b.t !== 'wall')) return null;
    const run = (plan, k) => { const res = simulate(base, plan, cfg, k); if (goal === 'loot') res.score = res.loot * 5 + res.score * .3; return res; };
    const wait = { goblin: 5, wizard: 3, giant: 0, bomber: 1.5, warrior: 2, archer: 3.5, balloon: .5, dragon: 0 };
        const rate = plan => { const res = run(plan, 0); return { plan, res }; };
    const split = n => n > 3 && r() < .5 ? [Math.ceil(n / 2), Math.floor(n / 2)] : [n];
    const seedPlan = p => list.flatMap(({ u, n }) => split(n).map((k, i) => ({ u, n: k, p: p + i * (r() < .4 ? .5 : .08), spread: .02 + r() * .16, at: wait[u] + r() * 1.5 + i * 2 })));
    const mutate = (plan, heat) => {
      const q = plan.map(g => ({ ...g }));
      if (r() < .15) { const s = (r() - .5) * .3; q.forEach(g => { g.p += s; }); }
      for (const g of q) {
        if (r() < .4) g.p += (r() - .5) * .5 * heat;
        if (r() < .3) g.spread = Math.min(.5, Math.max(0, g.spread + (r() - .5) * .3 * heat));
        if (r() < .4) g.at = Math.min(12, Math.max(0, g.at + (r() - .5) * 8 * heat));
      }
      const g = q[Math.floor(r() * q.length)], mate = q.find(o => o !== g && o.u === g.u);
      if (mate && g.n > 1 && r() < .3) { g.n--; mate.n++; }
      return q;
    };
    let top = [];
    const first = Math.min(48, budget >> 2);
    for (let i = 0; i < budget && (i === 0 || Date.now() < end); i++) {
      const plan = i < first ? seedPlan((i % 16) / 16 + r() * .04) : mutate(top[Math.floor(r() * r() * top.length)].plan, 1 - .75 * i / budget);
      top.push(rate(plan)); top.sort((a, b) => b.res.score - a.res.score); top.length = Math.min(top.length, 8);
      yield { done: i + 1, total: budget, best: top[0].res };
    }
    /* نختار الخطة الثابتة: التي تنجح أيضاً عندما تتغير مواضع الجنود قليلاً */
    for (const e of top) { e.mean = Date.now() >= end ? e.res.score : (e.res.score + [1, 2, 3].reduce((s, k) => s + run(e.plan, k).score, 0)) / 4; yield { done: budget, total: budget, best: top[0].res }; }
    top.sort((a, b) => b.mean - a.mean);
    const plan = top[0].plan.map(g => ({ ...g, p: +((((g.p % 1) + 1) % 1).toFixed(4)), spread: +g.spread.toFixed(4), at: +g.at.toFixed(2) })).sort((a, b) => a.at - b.at);
    return { plan, result: run(plan, 0) };
  }
  function bestPlan(base, army, cfg, opt) {
    const s = search(base, army, cfg || makeConfig(), opt);
    for (;;) { const x = s.next(); if (x.done) return x.value; }
  }

  /* يحول الخطة إلى أوامر إنزال: كل جندي ومكانه ووقته. هذا ما تنفذه لعبتك. */
  function toOrders(plan, cfg) {
    return new Battle([{ t: 'house', x: 10, y: 10 }], plan, cfg || makeConfig(), 0).queue.map(q => ({ troop: q.u, x: +q.x.toFixed(2), y: +q.y.toFixed(2), at: +q.at.toFixed(2) }));
  }

  const api = { G, EDGE, DT, LIMIT, DEFAULTS, makeConfig, cleanBase, fits, edgePoint, Battle, simulate, search, bestPlan, naivePlan, toOrders };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.Engine = api;
})(typeof self !== 'undefined' ? self : this);
