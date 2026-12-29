{
  const E = Engine, A = Art, $ = id => document.getElementById(id), KEY = 'qaseda-v1';
  const START = { army: { warrior: 20, archer: 20, giant: 6, bomber: 4, balloon: 3, dragon: 0 }, base: Presets.citadel.base, stats: {}, speed: 2 };
  let S, cfg, battle = null, best = null, job = 0, paused = false, editing = false, tool = 'wall', history = [], last = 0, debt = 0;
  const num = n => Math.max(0, Math.min(200, Math.floor(Number(n) || 0)));

  const boot = data => {
    let d = data;
    if (!d || !d.army) try { d = JSON.parse(localStorage.getItem(KEY)); } catch { d = null; }
    d = d && d.army ? d : START;
    S = { army: {}, base: E.cleanBase(d.base), stats: d.stats || {}, speed: [1, 2, 4].includes(d.speed) ? d.speed : 2 };
    for (const k in E.DEFAULTS.troops) S.army[k] = num(d.army[k]);
    cfg = E.makeConfig(S.stats);
    window.claude?.hot?.snapshot?.(() => S);
    drawArmy(); drawStats(); drawPresets(); drawPalette(); speedLabel(); reset(); requestAnimationFrame(loop);
  };
  const save = () => { try { localStorage.setItem(KEY, JSON.stringify(S)); } catch { /* التخزين غير متاح */ } };
  const changed = () => { save(); reset(); };
  function reset() {
    job++; battle = null; best = null; paused = false;
    $('planbox').hidden = $('pause').hidden = $('msg').hidden = true; $('go').disabled = false; $('go').textContent = 'هاجم'; $('copyplan').disabled = true;
    hud(0, 0, 0);
  }
  const STAR = ['بلا نجوم', 'نجمة', 'نجمتان', '3 نجوم'];
  function hud(s, p, t) {
    const r = Math.max(0, Math.ceil(E.LIMIT - t));
    $('stars').textContent = STAR[s]; $('pct').textContent = p + '%'; $('clock').textContent = Math.floor(r / 60) + ':' + String(r % 60).padStart(2, '0');
  }
  const say = (t, f) => { $('msg').hidden = false; $('msgt').textContent = t; $('bar').hidden = f == null; if (f != null) $('bar').firstChild.style.width = f * 100 + '%'; };

  /* ---- الجيش ---- */
  function drawArmy() {
    $('army').innerHTML = Object.entries(cfg.troops).map(([k, d]) => `<div class="unit"><canvas width="88" height="88" data-t="${k}"></canvas><span><b>${d.name}</b><small>${d.air ? 'جوي' : 'أرضي'}، المساحة ${d.space}</small></span><button data-k="${k}" data-d="1" aria-label="زد ${d.name}">+</button><input id="n-${k}" data-k="${k}" type="number" inputmode="numeric" min="0" max="200" value="${S.army[k]}" aria-label="عدد ${d.name}"><button data-k="${k}" data-d="-1" aria-label="أنقص ${d.name}">−</button></div>`).join('');
    for (const v of $('army').querySelectorAll('canvas')) {
      const c = v.getContext('2d'), k = v.dataset.t, z = { giant: 40, balloon: 32, dragon: 26 }[k] || 62;
      c.translate(k === 'dragon' ? 48 : 42, 80); c.scale(z, z); A.T[k](c, 0);
    }
    readArmy();
  }
  function readArmy() {
    const L = Object.entries(S.army).filter(([, n]) => n), sum = f => L.reduce((s, [k, n]) => s + n * f(cfg.troops[k]), 0), sp = sum(d => d.space);
    if (!sp) { $('read').textContent = 'الجيش فارغ. أضف جنوداً لتبدأ.'; return; }
    const air = sum(d => d.air ? d.space : 0) / sp, tank = S.army.giant > 0, walls = S.base.some(b => b.t === 'wall'), ad = S.base.filter(b => b.t === 'airdef').length;
    const kind = air > .6 ? 'جيش جوي' : air < .15 ? 'جيش أرضي' : 'جيش مختلط';
    const tip = air > .3 && ad ? `انتبه: في القاعدة مضاد جوي (${ad}).` : air < .6 && walls && !S.army.bomber ? 'لا يوجد مفجّر أسوار، وسيضيع وقت على السور.' : air < .6 && !tank ? 'لا يوجد عمالقة لحماية الجنود من الدفاعات.' : 'التشكيلة متوازنة لهذه القاعدة.';
    $('read').textContent = `${kind}، المساحة ${sp}. ${tip}`;
  }
  const setArmy = (k, n) => { S.army[k] = num(n); readArmy(); changed(); };
  $('army').addEventListener('click', e => { const b = e.target.closest('button'); if (b) { const k = b.dataset.k; setArmy(k, S.army[k] + +b.dataset.d); $('n-' + k).value = S.army[k]; } });
  $('army').addEventListener('input', e => setArmy(e.target.dataset.k, e.target.value));
  $('army').addEventListener('change', e => { e.target.value = S.army[e.target.dataset.k]; });

  /* ---- القاعدة ---- */
  const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);
  function drawPresets() { $('presets').innerHTML = Object.entries(Presets).map(([k, p]) => `<button data-p="${k}" aria-pressed="${same(p.base, S.base)}">${p.name}</button>`).join(''); }
  const push = () => { history.push(S.base); if (history.length > 60) history.shift(); };
  const setBase = b => { S.base = b; drawPresets(); readArmy(); changed(); };
  $('presets').addEventListener('click', e => { const b = e.target.closest('button'); if (b) { push(); setBase(Presets[b.dataset.p].base); } });
  function drawPalette() { $('palette').innerHTML = [...Object.entries(cfg.buildings).map(([k, d]) => [k, d.name]), ['erase', 'ممحاة']].map(([k, n]) => `<button data-t="${k}" aria-pressed="${k === tool}">${n}</button>`).join(''); }
  $('palette').addEventListener('click', e => { const b = e.target.closest('button'); if (b) { tool = b.dataset.t; drawPalette(); } });
  $('edit').onclick = () => { editing = !editing; if (editing) reset(); $('edit').setAttribute('aria-pressed', editing); $('edit').textContent = editing ? 'تم' : 'عدّل القاعدة'; $('editor').hidden = !editing; $('map').classList.toggle('edit', editing); };
  $('undo').onclick = () => { if (history.length) setBase(history.pop()); };
  $('clear').onclick = () => { if (S.base.length) { push(); setBase([]); } };
  let stroke = false;
  function paint(e) {
    const r = $('map').getBoundingClientRect(), fx = (e.clientX - r.left) / r.width * E.G, fy = (e.clientY - r.top) / r.height * E.G;
    let next;
    if (tool === 'erase') next = S.base.filter(b => { const s = cfg.buildings[b.t].size; return !(fx >= b.x && fx < b.x + s && fy >= b.y && fy < b.y + s); });
    else {
      const s = cfg.buildings[tool].size, lim = v => Math.max(E.EDGE, Math.min(E.G - E.EDGE - s, Math.floor(v - (s - 1) / 2)));
      const rest = tool === 'castle' ? S.base.filter(b => b.t !== 'castle') : S.base, x = lim(fx), y = lim(fy);
      if (!E.fits(rest, tool, x, y)) return;
      next = [...rest, { t: tool, x, y }];
    }
    if (next.length === S.base.length && tool === 'erase') return;
    if (!stroke) { push(); stroke = true; }
    setBase(next);
  }
  let down = false;
  $('map').addEventListener('pointerdown', e => { if (editing) { down = true; stroke = false; $('map').setPointerCapture(e.pointerId); paint(e); } });
  $('map').addEventListener('pointermove', e => { if (down && (tool === 'wall' || tool === 'erase')) paint(e); });
  for (const t of ['pointerup', 'pointercancel']) $('map').addEventListener(t, () => { down = false; });

  /* ---- أرقام اللعبة ---- */
  function drawStats() {
    const T = (g, title, cols) => `<table><thead><tr><th>${title}</th>${cols.map(c => `<th>${c[1]}</th>`).join('')}</tr></thead><tbody>${Object.entries(cfg[g]).map(([k, d]) => `<tr><td>${d.name}</td>${cols.map(([f, n]) => `<td>${d[f] == null ? '' : `<input id="s-${k}-${f}" data-g="${g}" data-k="${k}" data-f="${f}" type="number" inputmode="decimal" min="0" step="any" value="${d[f]}" aria-label="${n} ${d.name}">`}</td>`).join('')}</tr>`).join('')}</tbody></table>`;
    $('stats').innerHTML = T('troops', 'الجندي', [['hp', 'الصحة'], ['dps', 'الضرر'], ['speed', 'السرعة']]) + T('buildings', 'المبنى', [['hp', 'الصحة'], ['dps', 'الضرر'], ['range', 'المدى']]);
  }
  $('stats').addEventListener('change', e => {
    const { g, k, f } = e.target.dataset, v = Number(e.target.value);
    if (v > 0) { ((S.stats[g] ||= {})[k] ||= {})[f] = v; cfg = E.makeConfig(S.stats); changed(); }
    e.target.value = cfg[g][k][f];
  });
  $('reset').onclick = () => { S.stats = {}; cfg = E.makeConfig(); drawStats(); changed(); };

  /* ---- الهجوم التلقائي ---- */
  $('go').onclick = () => {
    if (best) return start();
    if (!Object.values(S.army).some(Boolean)) return say('أضف جنوداً إلى جيشك أولاً.');
    if (!S.base.some(b => b.t !== 'wall')) return say('القاعدة فارغة. اختر قاعدة جاهزة أو ارسم واحدة.');
    if (editing) $('edit').onclick();
    const id = ++job, it = E.search(S.base, S.army, cfg);
    $('go').disabled = true;
    const work = () => {
      if (id !== job) return;
      const t = performance.now(); let r;
      do { r = it.next(); } while (!r.done && performance.now() - t < 24);
      if (r.done) { best = r.value; showPlan(); start(); return; }
      say(`أجرّب الخطة ${r.value.done} من ${r.value.total}. أفضل نتيجة: ${r.value.best.percent}%`, r.value.done / r.value.total);
      setTimeout(work, 0);
    };
    work();
  };
  function start() { battle = new E.Battle(S.base, best.plan, cfg, 0); battle.show = []; paused = false; debt = 0; $('msg').hidden = true; $('pause').hidden = false; $('pause').textContent = 'إيقاف'; $('go').disabled = false; $('go').textContent = 'أعد الهجوم'; $('copyplan').disabled = false; }
  $('pause').onclick = () => { paused = !paused; $('pause').textContent = paused ? 'تابع' : 'إيقاف'; };
  const speedLabel = () => { $('speed').textContent = 'سرعة ×' + S.speed; };
  $('speed').onclick = () => { S.speed = { 1: 2, 2: 4, 4: 1 }[S.speed]; speedLabel(); save(); };
  const SIDE = ['من الأعلى', 'من اليمين', 'من الأسفل', 'من اليسار'];
  const place = p => { const q = p * 4, s = Math.floor(q) % 4, f = q % 1, end = [['يساراً', 'يميناً'], ['قرب الأعلى', 'قرب الأسفل'], ['يميناً', 'يساراً'], ['قرب الأسفل', 'قرب الأعلى']][s]; return SIDE[s] + (f < .33 ? ' ' + end[0] : f > .67 ? ' ' + end[1] : '، في الوسط'); };
  function showPlan() {
    const n = E.simulate(S.base, E.naivePlan(S.army, cfg), cfg, 0).percent, p = best.result.percent;
    $('cmp').innerHTML = [['هذه الخطة', p], ['إنزال دفعة واحدة', n]].map(([t, v]) => `<div><span>${t}</span><u><i style="width:${v}%"></i></u><b>${v}%</b></div>`).join('');
    $('steps').innerHTML = best.plan.map(g => `<li><time>ثانية ${Math.round(g.at)}</time><span><b>${cfg.troops[g.u].name} × ${g.n}</b> ${place(g.p)}${g.n > 3 ? (g.spread > .12 ? '، موزعين على خط واسع' : '، متقاربين') : ''}</span></li>`).join('');
    $('planbox').hidden = false;
  }
  function finish() {
    const r = battle.result(); battle.told = true; $('pause').hidden = true;
    say(r.stars === 3 ? `انتصار كامل خلال ${r.time} ثانية.` : r.stars ? `${STAR[r.stars]} وتدمير ${r.percent}%. زد الجيش أو غيّر تشكيلته لنتيجة أعلى.` : `تدمير ${r.percent}% فقط. هذا الجيش أضعف من القاعدة، فزد الجنود.`);
  }

  /* ---- الربط ---- */
  const note = t => { $('note').textContent = t; };
  const copy = async (o, ok) => { const s = JSON.stringify(o); try { await navigator.clipboard.writeText(s); note(ok); } catch { $('json').value = s; $('json').select(); note('النص في المربع، انسخه يدوياً.'); } };
  $('copyplan').onclick = () => best && copy(E.toOrders(best.plan, cfg), 'نُسخت أوامر الهجوم.');
  $('copybase').onclick = () => copy(S.base, 'نُسخت القاعدة.');
  $('load').onclick = () => {
    let raw; try { raw = JSON.parse($('json').value); } catch { return note('النص ليس JSON صحيحاً.'); }
    const b = E.cleanBase(raw); if (!b.length) return note('لم أجد مباني صالحة.');
    push(); setBase(b); note(b.length === raw.length ? `حُمّل ${b.length} مبنى.` : `حُمّل ${b.length} من ${raw.length}. الباقي خارج الحدود أو متداخل أو غير معروف.`);
  };

  /* ---- الرسم ---- */
  const map = $('map'), c = map.getContext('2d'); let bg = null, W = 0;
  const size = () => { W = Math.round(map.clientWidth * Math.min(2, devicePixelRatio || 1)); if (!W) return; map.width = map.height = W; bg = document.createElement('canvas'); bg.width = bg.height = W; const g = bg.getContext('2d'); g.scale(W / E.G, W / E.G); A.ground(g, E.G); };
  const ro = new ResizeObserver(size); ro.observe(map);
  function health(x, y, w, f, col) { A.box(c, '#0009', x - w / 2, y, w, .2); A.box(c, col, x - w / 2, y, w * Math.max(0, f), .2); }
  function draw(now) {
    if (!bg) return;
    c.setTransform(1, 0, 0, 1, 0, 0); c.drawImage(bg, 0, 0); c.scale(W / E.G, W / E.G);
    const T = battle ? battle.time : 0, blds = battle ? battle.blds : S.base.map(b => { const d = cfg.buildings[b.t]; return { ...b, d, s: d.size, hp: d.hp, cx: b.x + d.size / 2, cy: b.y + d.size / 2 }; });
    const list = [];
    for (const b of blds) {
      if (b.hp <= 0) { if (b.t !== 'wall') { A.dot(c, '#5b4a2c88', b.cx, b.cy, b.s * .45, b.s * .35); A.box(c, '#6d6a64', b.cx - .4, b.cy, .4, .25); A.box(c, '#8b877f', b.cx + .1, b.cy - .2, .3, .25); } continue; }
      list.push([b.y + b.s, () => {
        A.dot(c, '#2a4d1455', b.cx + .15, b.cy + b.s * .3, b.s * .5, b.s * .28);
        c.save(); c.translate(b.x, b.y); A.B[b.t](c, b.aim ? Math.atan2(b.aim.y - b.cy, b.aim.x - b.cx) : 1); c.restore();
        if (b.hp < b.d.hp) health(b.cx, b.y - .35, Math.max(.9, b.s * .7), b.hp / b.d.hp, '#ffd23f');
      }]);
    }
    if (battle) for (const u of battle.units) if (u.hp > 0) list.push([u.y + (u.d.air ? 50 : 0), () => {
      A.dot(c, '#1d380e66', u.x, u.y, u.d.space > 4 ? .5 : .28, u.d.space > 4 ? .22 : .13);
      c.save(); c.translate(u.x, u.y); c.scale(u.dir, 1); A.T[u.t](c, u.moving ? T + u.jx * 9 : 0); c.restore();
      if (u.hp < u.d.hp) health(u.x, u.y - (u.d.air ? 2.6 : u.t === 'giant' ? 2.1 : 1.3), .9, u.hp / u.d.hp, '#5df07a');
    }]);
    list.sort((a, b) => a[0] - b[0]).forEach(l => l[1]());
    if (!battle) return;
    battle.show = battle.show.filter(f => T - f.at < (f.k === 'boom' ? .7 : .25));
    for (const f of battle.show) {
      const q = (T - f.at) / (f.k === 'boom' ? .7 : .25);
      if (f.k === 'boom') { c.globalAlpha = 1 - q; A.dot(c, '#fff3b0', f.x, f.y, f.r * (.4 + q)); A.dot(c, '#ff8a1f', f.x, f.y, f.r * (.2 + q * .6)); c.globalAlpha = 1; continue; }
      const x = f.x + (f.tx - f.x) * q, y0 = f.y - f.z, y = y0 + (f.ty - .4 - y0) * q - (f.by === 'mortar' ? Math.sin(q * 3.14) * 3 : 0);
      if (f.by === 'dragon') { A.dot(c, '#ff7a1a', x, y, .4); A.dot(c, '#ffe066', x, y, .2); }
      else if (f.by === 'archer' || f.by === 'tower') { const m = Math.hypot(f.tx - f.x, f.ty - y0) || 1; A.line(c, '#fff', .1, [x, y], [x - (f.tx - f.x) / m * .5, y - (f.ty - y0) / m * .5]); }
      else A.dot(c, f.by === 'airdef' ? '#ffb020' : '#22282e', x, y, f.by === 'mortar' ? .3 : .2);
    }
  }
  function loop(now) {
    const dt = Math.min(.1, (now - last) / 1000); last = now;
    if (battle && !paused) {
      if (!battle.over) { debt += dt * S.speed; while (debt >= E.DT && !battle.over) { battle.step(); debt -= E.DT; } battle.show.push(...battle.fx); battle.fx.length = 0; }
      else if (!battle.told) finish();
      hud(battle.stars, battle.percent, battle.time);
    }
    draw(now); requestAnimationFrame(loop);
  }
  if (window.claude?.hot?.ready) window.claude.hot.ready(boot); else boot(window.claude?.hot?.data);
}
