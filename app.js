'use strict';
{
const $ = s => document.querySelector(s);
const esc = v => String(v ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const uid = () => Date.now().toString(36) + Math.random().toString(36).slice(2, 8);
const H = 3600e3;
const S = {members: {}, wars: {}, tasks: {}};
const loaded = {members: false, wars: false, tasks: false};
const sizes = [5, 10, 15, 20, 25, 30, 40, 50];
const roles = ['قائد', 'مساعد قائد', 'شيخ', 'عضو'];
let canEdit = true;

/* ---------- Storage: shared database when hosted as an artifact, otherwise this device ---------- */
const remote = {};          // collection name -> db collection reference
const queue = {};           // one write at a time per document
const lsKey = c => 'rafiq.' + c;
const saveLocal = c => { try { localStorage.setItem(lsKey(c), JSON.stringify(S[c])); return true; } catch { return false; } };
const readLocal = c => { try { return JSON.parse(localStorage.getItem(lsKey(c))) || {}; } catch { return {}; } };

function write(c, id, doc) {
  if (!loaded[c]) { toast('لحظة، البيانات بعدها تتحمل'); return false; }
  if (c !== 'tasks' && !canEdit) { toast('التعديل للقائد فقط'); return false; }
  if (doc) S[c][id] = doc; else delete S[c][id];
  render();
  if (!remote[c]) { if (!saveLocal(c)) toast('ما گدرت أحفظ على هذا الجهاز'); return true; }
  const k = c + '/' + id, ref = remote[c].doc(id), copy = doc && JSON.parse(JSON.stringify(doc));
  queue[k] = (queue[k] || Promise.resolve()).then(() => copy ? ref.set(copy) : ref.delete())
    .catch(() => toast('ما انحفظ آخر تعديل. تأكد من الاتصال وحاول مرة ثانية'));
  return true;
}
function useLocal(c) { S[c] = readLocal(c); loaded[c] = true; }
function useRemote(c, ref) {
  remote[c] = ref;
  const late = setTimeout(() => note('البيانات تأخرت بالتحميل، بعدني أحاول.'), 10000);
  ref.onSnapshot(q => {
    if (q.metadata.fromCache && !loaded[c] && q.empty) return;
    S[c] = Object.fromEntries(q.docs.map(d => [d.id, JSON.parse(JSON.stringify(d.data()))]));
    if (!q.metadata.fromCache) { loaded[c] = true; clearTimeout(late); note(viewNote()); }
    render();
  }, () => { clearTimeout(late); loaded[c] = false; note('انقطع الاتصال بالبيانات. حدّث الصفحة حتى ترجع.'); });
}
const viewNote = () => canEdit ? '' : 'أنت بوضع المشاهدة: تشوف خطة الحرب والأعضاء، والتعديل للقائد.';
function note(t) { $('#note').textContent = t; $('#note').hidden = !t; }

async function boot() {
  const claude = window.claude;
  if (!claude?.use) { ['members', 'wars', 'tasks'].forEach(useLocal); render(); return; }
  render();
  const [db, user] = await Promise.all([claude.use('db'), claude.use('user')]);
  if (!db) {
    ['members', 'wars', 'tasks'].forEach(useLocal);
    note('البيانات محفوظة على هذا الجهاز فقط.'); render(); return;
  }
  const [edit, me] = user ? await Promise.all([user.canEdit(), user.id()]) : [false, null];
  canEdit = !!edit;
  note(viewNote());
  useRemote('members', db.collection('members'));
  useRemote('wars', db.collection('wars'));
  if (canEdit && me) useRemote('tasks', db.collection('data/users/' + me));
  else useLocal('tasks');
  render();
}

/* ---------- War maths ---------- */
const war = () => Object.values(S.wars).filter(w => !w.done).sort((a, b) => b.at - a.at)[0];
function bases(w) {         // best attack on each enemy base
  const best = Array.from({length: w.size}, () => ({s: 0, p: 0, hit: false}));
  for (const r of w.rows) for (const a of r.att) {
    const b = a && best[a.t - 1];
    if (b && (!b.hit || a.s > b.s || (a.s === b.s && a.p > b.p))) Object.assign(b, {s: a.s, p: a.p, hit: true});
  }
  return best;
}
function total(w) {
  const b = bases(w);
  return {s: b.reduce((n, x) => n + x.s, 0), p: b.reduce((n, x) => n + x.p, 0) / w.size};
}
const pct = n => (Math.round(n * 100) / 100) + '%';
const left = r => r.att.filter(a => !a).length;
const battle = w => Date.now() >= w.end - 24 * H;
const count = (n, one, two, few) => n === 1 ? one : n === 2 ? two : n > 2 && n < 11 ? n + ' ' + few : n + ' ' + one;
const nStars = n => count(n, 'نجمة', 'نجمتين', 'نجوم');
function span(ms) {
  const m = Math.max(0, Math.ceil(ms / 60000)), d = Math.floor(m / 1440), h = Math.floor(m % 1440 / 60);
  return [d && count(d, 'يوم', 'يومين', 'أيام'), h && count(h, 'ساعة', 'ساعتين', 'ساعات'), (m % 60 || !m) && count(m % 60, 'دقيقة', 'دقيقتين', 'دقايق')].filter(Boolean).join(' و');
}
function clock(w) {
  if (Date.now() >= w.end) return 'خلص وقت الحرب';
  return battle(w) ? 'المعركة تنتهي بعد ' + span(w.end - Date.now()) : 'المعركة تبدي بعد ' + span(w.end - 24 * H - Date.now());
}
const compare = (s, p, fs, fp) => s - fs || Math.round((p - fp) * 100);
function standing(w) {
  const t = total(w), c = compare(t.s, t.p, w.fs, w.fp);
  if (c > 0) return t.s > w.fs ? `متقدمين بفارق ${nStars(t.s - w.fs)}` : 'متقدمين بنسبة التدمير';
  if (!c) return 'متعادلين';
  const need = w.fs - t.s + 1, max = w.size * 3 - t.s;
  return need <= max ? `نحتاج ${nStars(need)} حتى نتقدم بالنجوم` : 'النجوم وحدها ما تكفي، ركزوا على نسبة التدمير';
}
const stars = n => `<span class="st" aria-label="${n} نجوم">${'★'.repeat(n)}<i>${'★'.repeat(3 - n)}</i></span>`;

/* ---------- Views ---------- */
const hidden = () => canEdit ? '' : ' hidden';
function renderWar() {
  const w = war(), el = $('#v-war');
  if (!loaded.wars) { el.innerHTML = '<div class="panel empty"><h2>جاري تحميل الحرب…</h2></div>'; return; }
  if (!w) {
    const n = Object.keys(S.members).length;
    el.innerHTML = `<div class="panel empty"><h2>ماكو حرب حالياً</h2><p>${!canEdit ? 'من يجهز القائد حرب جديدة، تطلع هنا الأهداف والنتيجة.' : n ? 'ابدأ حرب جديدة، والأعضاء الجاهزين يتوزعون على الأهداف تلقائياً حسب التاون هول.' : 'أول خطوة: ضيف أعضاء الكلان، وبعدها ابدأ الحرب وتتوزع الأهداف تلقائياً.'}</p>${canEdit ? n ? '<button class="go" data-a="newWar">ابدأ حرب جديدة</button>' : '<button class="go" data-a="member">إضافة أول عضو</button>' : ''}</div>` + history();
    return;
  }
  const t = total(w), b = bases(w), rem = w.rows.reduce((n, r) => n + left(r), 0);
  el.innerHTML = `<div class="panel"><div class="score"><div><span>كلاننا</span><span class="big">${t.s}</span><span><bdi>${pct(t.p)}</bdi></span></div><span class="big vs">ضد</span><div><span>${esc(w.foe)}</span><span class="big">${w.fs}</span><span><bdi>${pct(w.fp)}</bdi></span></div></div>
  <p class="say">${standing(w)}، ${rem ? 'وباقي ' + count(rem, 'هجوم', 'هجومين', 'هجمات') : 'والهجمات كلها خلصت'}</p>
  <div class="bar" style="justify-content:center;margin:14px 0 0"><button data-a="copyPlan">نسخ الخطة</button><button data-a="copyLate">نسخ تذكير للمتأخرين</button><button data-a="foe"${hidden()}>تعديل النتيجة والوقت</button><button class="no" data-a="endWar"${hidden()}>إنهاء الحرب</button></div></div>
  <div class="panel"><h3>قواعد العدو</h3><div class="map">${b.map((x, i) => `<div class="base${x.s === 3 ? ' done' : ''}"><b>${i + 1}</b>${stars(x.s)}<br><small${x.s === 3 ? ' style="color:#fff"' : ''}><bdi>${x.hit ? x.p + '%' : 'بعدها'}</bdi></small></div>`).join('')}</div></div>
  <div class="panel"><h3>المهاجمين والأهداف</h3>${w.rows.length < w.size ? `<p style="color:var(--mute)">الموجود ${w.rows.length} من ${w.size} لاعب.</p>` : ''}
  ${w.rows.map((r, i) => `<div class="row"><div><b>${i + 1}. ${esc(r.name)}</b><small>تاون هول ${r.th}، ${left(r) ? 'باقي ' + left(r) : 'خلص هجماته'}</small></div>
  <select id="tg-${i}" data-target="${i}" aria-label="هدف ${esc(r.name)}"${canEdit ? '' : ' disabled'}>${b.map((_, k) => `<option value="${k + 1}"${r.target === k + 1 ? ' selected' : ''}>هدف ${k + 1}</option>`).join('')}</select>
  <div class="acts">${r.att.map((a, k) => `<button data-a="att" data-i="${i}" data-k="${k}"${canEdit ? '' : ' disabled'}>${a ? `ضد ${a.t} ${stars(a.s)} <bdi>${a.p}%</bdi>` : r.att.length > 1 ? 'سجل الهجوم ' + (k + 1) : 'سجل الهجوم'}</button>`).join('')}</div></div>`).join('')}
  <button data-a="joinWar" style="margin-top:10px"${canEdit && w.rows.length < w.size ? '' : ' hidden'}>إضافة لاعب للحرب</button></div>` + history();
}
function history() {
  const old = Object.values(S.wars).filter(w => w.done).sort((a, b) => b.done - a.done);
  if (!old.length) return '';
  return `<div class="panel"><h3>الحروب السابقة</h3>${old.map(w => {
    const t = total(w), c = compare(t.s, t.p, w.fs, w.fp);
    return `<div class="msg"><p><b>${c > 0 ? 'فوز' : c < 0 ? 'خسارة' : 'تعادل'} ضد ${esc(w.foe)}</b><small>${new Date(w.done).toLocaleDateString('ar-IQ-u-nu-latn')}، ${w.size} ضد ${w.size}</small></p><b><bdi dir="rtl">${t.s} مقابل ${w.fs}</bdi></b><button class="no" data-a="delWar" data-id="${esc(w.id)}"${hidden()}>حذف</button></div>`;
  }).join('')}</div>`;
}
const byTh = (a, b) => b.th - a.th || a.name.localeCompare(b.name, 'ar');
const byDon = (a, b) => b.don - a.don || byTh(a, b);
function renderMembers() {
  const all = Object.values(S.members), q = $('#q').value.trim().toLowerCase();
  const list = all.filter(m => (m.name + ' ' + m.tag).toLowerCase().includes(q))
    .sort({th: byTh, don: byDon, name: (a, b) => a.name.localeCompare(b.name, 'ar')}[$('#sort').value]);
  $('#mlist').innerHTML = !loaded.members ? '<p>جاري التحميل…</p>' : list.map(m => `<div class="panel"><div class="top"><div class="th"><small>TH</small>${m.th}</div><div><b>${esc(m.name)}</b><small>${esc(m.role)}${m.tag ? ` <bdi>${esc(m.tag)}</bdi>` : ''}</small></div></div>
  <div class="kv"><span>تبرع <b>${m.don}</b></span><span>استلم <b>${m.rec}</b></span><span>${m.ready ? 'جاهز للحرب' : 'خارج الحرب'}</span></div>${m.note ? `<p style="overflow-wrap:anywhere;margin-bottom:10px">${esc(m.note)}</p>` : ''}
  <div class="acts"${hidden()}><button data-a="ready" data-id="${esc(m.id)}">${m.ready ? 'طلّعه من الحرب' : 'خليه جاهز'}</button><button data-a="member" data-id="${esc(m.id)}">تعديل</button></div></div>`).join('')
    || `<div class="panel empty" style="grid-column:1/-1"><h3>${all.length ? 'ماكو نتيجة لهذا البحث' : 'القائمة فارغة'}</h3><p>${all.length ? 'جرب اسم أو تاك ثاني.' : 'ضيف أعضاء الكلان حتى تگدر توزعهم على أهداف الحرب.'}</p></div>`;
}
function renderTasks() {
  $('#tnote').textContent = remote.tasks ? 'ترقياتك خاصة بيك، ما يشوفها غيرك.' : 'ترقياتك محفوظة على هذا الجهاز فقط.';
  $('#tlist').innerHTML = !loaded.tasks ? '<p>جاري التحميل…</p>' : Object.values(S.tasks).sort((a, b) => a.end - b.end).map(t => {
    const l = t.end - Date.now(), done = l <= 0, p = Math.min(100, Math.max(0, 100 - l / (t.end - t.start) * 100));
    return `<div class="panel"><b style="font-size:18px;overflow-wrap:anywhere">${esc(t.name)}</b><p>${done ? 'خلصت، البنّاء فاضي' : 'باقي ' + span(l)}</p><div class="prog"><i style="width:${p}%"></i></div><small>${new Date(t.end).toLocaleString('ar-IQ-u-nu-latn', {weekday: 'long', day: 'numeric', month: 'long', hour: 'numeric', minute: '2-digit'})}</small><div class="acts" style="margin-top:10px"><button data-a="task" data-id="${esc(t.id)}">تعديل</button><button class="no" data-a="delTask" data-id="${esc(t.id)}">حذف</button></div></div>`;
  }).join('') || '<div class="panel empty" style="grid-column:1/-1"><h3>ماكو ترقيات شغالة</h3><p>اكتب اسم المبنى والوقت الباقي مثل ما يطلع باللعبة، وتشوف كل البنّائين بمكان واحد.</p></div>';
}
function tick() {
  const w = war();
  $('#status').textContent = !loaded.wars ? 'جاري التحميل…' : w ? `ضد ${w.foe}: ${clock(w)}` : 'خطة الحرب والأعضاء والترقيات بمكان واحد';
}
function render() {
  document.querySelectorAll('.ed').forEach(b => b.hidden = !canEdit);
  renderWar(); renderMembers(); renderTasks(); tick();
}
function route() {
  const v = ['war', 'members', 'upgrades', 'guide'].find(x => '#' + x === location.hash) || 'war';
  document.querySelectorAll('main>section').forEach(s => s.hidden = s.id !== 'v-' + v);
  document.querySelectorAll('nav a').forEach(a => a.hash === '#' + v ? a.setAttribute('aria-current', 'page') : a.removeAttribute('aria-current'));
}

/* ---------- Dialogs ---------- */
const dlg = $('#dlg');
let toastTimer;
function toast(t, undo) {
  const el = $('#toast');
  el.textContent = t; el.hidden = false;
  if (undo) { const b = document.createElement('button'); b.textContent = 'تراجع'; b.onclick = () => { el.hidden = true; undo(); }; el.append(b); }
  clearTimeout(toastTimer); toastTimer = setTimeout(() => el.hidden = true, undo ? 8000 : 3500);
}
// submit(values) returns an error message to keep the dialog open
function form(title, body, submit, ok = 'حفظ', extra = '') {
  dlg.innerHTML = `<form><h2>${title}</h2>${body}<p class="err" role="alert"></p><div class="acts"><button class="go">${ok}</button>${extra}<button type="button" data-a="close">إلغاء</button></div></form>`;
  const f = dlg.firstChild;
  f.onsubmit = e => {
    e.preventDefault();
    const err = submit(Object.fromEntries(new FormData(f)));
    if (err) f.querySelector('.err').textContent = err; else dlg.close();
  };
  if (!dlg.open) dlg.showModal();
}
const field = (l, id, v = '', a = '') => `<label>${l}<input id="f-${id}" name="${id}" value="${esc(v)}" ${a}></label>`;
const num = (l, id, v, min, max, step = 1) => field(l, id, v, `type="number" inputmode="decimal" min="${min}" max="${max}" step="${step}" required`);
const pick = (l, id, opts, v) => `<label>${l}<select id="f-${id}" name="${id}">${opts.map(o => { const [k, t] = Array.isArray(o) ? o : [o, o]; return `<option value="${esc(k)}"${String(k) === String(v) ? ' selected' : ''}>${esc(t)}</option>`; }).join('')}</select></label>`;
async function copy(t) {
  try { await navigator.clipboard.writeText(t); toast('انتسخ، الصقه بواتساب أو تلگرام'); }
  catch {
    form('انسخ النص', '<label>حدد النص وانسخه<textarea id="f-copy" rows="9" readonly></textarea></label>', () => '', 'تم');
    $('#f-copy').value = t; $('#f-copy').select();
  }
}
function timing(w) {
  const inBattle = w && battle(w), ms = w ? Math.max(0, w.end - (inBattle ? 0 : 24 * H) - Date.now()) : 24 * H - 60000, m = Math.round(ms / 60000);
  return pick('مرحلة الحرب', 'phase', [['prep', 'يوم التحضير'], ['battle', 'يوم المعركة']], inBattle ? 'battle' : 'prep') +
    `<div class="two">${num('ساعات باقية', 'h', Math.floor(m / 60), 0, 24)}${num('دقائق باقية', 'm', m % 60, 0, 59)}</div>`;
}
const endOf = v => Date.now() + v.h * H + v.m * 60000 + (v.phase === 'prep' ? 24 * H : 0);
const change = fn => { const w = JSON.parse(JSON.stringify(war())); fn(w); return write('wars', w.id, w); };
const row = (m, per, target) => ({mid: m.id, name: m.name, th: m.th, target, att: Array(per).fill(null)});

const msgs = [
  'يا شباب، الحرب بدت. كل واحد يشوف هدفه بالخطة ويهاجم بوقته، وإذا ما تگدر تهاجم گول من هسه.',
  'رجاءً عبّوا قلاع الكلان قبل بداية المعركة، واطلبوا القوات اللي يحتاجها هجومكم.',
  'تذكير: لا تخلون الهجمات لآخر ساعة. اللي عنده هجمة باقية ينظف القواعد اللي ما كملت 3 نجوم.',
  'أهلاً بالعضو الجديد. تبرع گد ما تگدر، والتزم بهدفك بالحرب، واحترم الكل.',
];
const removed = (c, doc, t) => { if (write(c, doc.id, null)) toast(t, () => write(c, doc.id, doc)); };

const actions = {
  close: () => dlg.close(),
  member(d) {
    const m = S.members[d.id];
    form(m ? 'تعديل العضو' : 'عضو جديد', field('الاسم باللعبة', 'name', m?.name, 'required maxlength="40"') +
      field('التاك (اختياري)', 'tag', m?.tag, 'dir="ltr" maxlength="16" placeholder="#ABC123"') +
      `<div class="two">${num('التاون هول', 'th', m?.th ?? '', 1, 30)}${pick('الرتبة', 'role', roles, m?.role || 'عضو')}${num('تبرع', 'don', m?.don ?? 0, 0, 999999)}${num('استلم', 'rec', m?.rec ?? 0, 0, 999999)}</div>` +
      field('ملاحظة', 'note', m?.note, 'maxlength="200"') +
      `<label class="check"><input type="checkbox" id="f-ready" name="ready"${!m || m.ready ? ' checked' : ''}>جاهز للحرب</label>`, v => {
      const name = v.name.trim(), tag = v.tag.trim().toUpperCase().replace(/^#?(?=.)/, '#');
      if (!name) return 'اكتب اسم العضو';
      if (tag && Object.values(S.members).some(x => x.tag === tag && x.id !== m?.id)) return 'هذا التاك مسجل لعضو ثاني';
      const id = m?.id || uid();
      write('members', id, {id, name, tag, th: +v.th, role: v.role, don: +v.don, rec: +v.rec, note: v.note.trim(), ready: !!v.ready});
    }, 'حفظ', m ? `<button type="button" class="no" data-a="delMember" data-id="${esc(m.id)}">حذف</button>` : '');
  },
  delMember(d) { dlg.close(); removed('members', S.members[d.id], 'انحذف العضو'); },
  ready(d) { const m = S.members[d.id]; write('members', m.id, {...m, ready: !m.ready}); },
  newWar() {
    const n = Object.values(S.members).filter(m => m.ready).length;
    if (!n) { toast('ماكو أعضاء جاهزين. فعّل الجاهزية من قسم الأعضاء'); return; }
    form('حرب جديدة', field('اسم الكلان الخصم', 'foe', '', 'required maxlength="40"') +
      `<div class="two">${pick('حجم الحرب', 'size', sizes.map(s => [s, s + ' ضد ' + s]), sizes.filter(s => s <= n).pop() || 5)}${pick('هجمات كل لاعب', 'per', [[2, '2 (حرب عادية)'], [1, '1 (دوري الحروب)']], 2)}</div>` + timing() +
      `<p style="color:var(--mute)">الجاهزين: ${n}. يدخلون الأعلى تاون هول أولاً.</p>`, v => {
      if (!v.foe.trim()) return 'اكتب اسم الخصم';
      const size = +v.size, id = uid();
      write('wars', id, {id, foe: v.foe.trim(), size, per: +v.per, end: endOf(v), fs: 0, fp: 0, at: Date.now(), done: 0,
        rows: Object.values(S.members).filter(m => m.ready).sort(byTh).slice(0, size).map((m, i) => row(m, +v.per, i + 1))});
    }, 'ابدأ ووزع الأهداف');
  },
  joinWar() {
    const w = war(), free = Object.values(S.members).filter(m => !w.rows.some(r => r.mid === m.id)).sort(byTh);
    if (!free.length) { toast('كل الأعضاء داخلين بالحرب'); return; }
    form('إضافة لاعب للحرب', pick('العضو', 'mid', free.map(m => [m.id, `${m.name}، تاون هول ${m.th}`])), v => {
      change(x => x.rows.push(row(S.members[v.mid], x.per, x.rows.length + 1)));
    }, 'إضافة');
  },
  foe() {
    const w = war();
    form('النتيجة والوقت', field('اسم الخصم', 'foe', w.foe, 'required maxlength="40"') + `<div class="two">${num('نجوم الخصم', 'fs', w.fs, 0, w.size * 3)}${num('نسبة تدميره', 'fp', w.fp, 0, 100, 0.01)}</div>` + timing(w), v => {
      change(x => Object.assign(x, {foe: v.foe.trim() || w.foe, fs: +v.fs, fp: +v.fp, end: endOf(v)}));
    });
  },
  att(d) {
    const w = war(), r = w.rows[d.i], a = r.att[d.k];
    form('هجوم ' + esc(r.name), pick('القاعدة', 't', Array.from({length: w.size}, (_, i) => i + 1), a?.t || r.target) +
      `<div class="two">${pick('النجوم', 's', [0, 1, 2, 3], a?.s ?? 3)}${num('نسبة التدمير', 'p', a?.p ?? 100, 0, 100)}</div>`, v => {
      const n = {t: +v.t, s: +v.s, p: +v.p};
      if ((n.s === 3) !== (n.p === 100)) return '3 نجوم تعني تدمير 100%، والعكس صحيح';
      if (n.s === 2 && n.p < 50) return 'نجمتين تحتاج تدمير 50% على الأقل';
      if (!n.s && n.p >= 50) return 'تدمير 50% أو أكثر يعطي نجمة على الأقل';
      if (r.att.some((x, k) => x && k !== +d.k && x.t === n.t)) return 'هذا اللاعب هاجم نفس القاعدة بهجومه الثاني';
      change(x => { x.rows[d.i].att[d.k] = n; });
    }, 'حفظ', a ? `<button type="button" class="no" data-a="delAtt" data-i="${d.i}" data-k="${d.k}">حذف الهجوم</button>` : '');
  },
  delAtt(d) { dlg.close(); const old = war(); if (change(x => { x.rows[d.i].att[d.k] = null; })) toast('انحذف الهجوم', () => write('wars', old.id, old)); },
  endWar() {
    const w = war();
    form('إنهاء الحرب؟', '<p>تنتقل للحروب السابقة بالنتيجة الحالية. تأكد أن نجوم الخصم ونسبته صحيحة.</p>', () => {
      if (change(x => { x.done = Date.now(); })) toast('انتهت الحرب وانحفظت', () => write('wars', w.id, w));
    }, 'إنهاء الحرب');
  },
  delWar(d) { removed('wars', S.wars[d.id], 'انحذفت الحرب'); },
  copyPlan() { const w = war(); copy(`خطة الحرب ضد ${w.foe}\n${clock(w)}\n\n` + w.rows.map((r, i) => `${i + 1}. ${r.name}: هدف ${r.target}`).join('\n')); },
  copyLate() {
    const w = war(), l = w.rows.filter(left);
    if (!l.length) { toast('الكل كمل هجماته'); return; }
    copy(`تذكير حرب ${w.foe}\n${clock(w)}\nباقي هجوم عند:\n` + l.map(r => `${r.name}: باقي ${left(r)}، هدف ${r.target}`).join('\n'));
  },
  copyDon() {
    const l = Object.values(S.members).sort(byDon);
    if (!l.length) { toast('ضيف أعضاء أول'); return; }
    copy('ترتيب التبرعات\n' + l.map((m, i) => `${i + 1}. ${m.name}: ${m.don}`).join('\n'));
  },
  copyMsg(d) { copy(msgs[d.i]); },
  task(d) {
    const t = S.tasks[d.id], m = t ? Math.max(0, Math.ceil((t.end - Date.now()) / 60000)) : 0;
    form(t ? 'تعديل الترقية' : 'ترقية جديدة', field('شنو دتطور؟', 'name', t?.name, 'required maxlength="60" placeholder="مثلاً: برج الرماة"') +
      `<div class="two">${num('أيام', 'd', Math.floor(m / 1440), 0, 60)}${num('ساعات', 'h', Math.floor(m % 1440 / 60), 0, 23)}${num('دقائق', 'm', m % 60, 0, 59)}</div>`, v => {
      const ms = v.d * 24 * H + v.h * H + v.m * 60000;
      if (!v.name.trim()) return 'اكتب اسم الترقية';
      if (!ms) return 'اكتب الوقت الباقي';
      const id = t?.id || uid(), end = Date.now() + ms;
      write('tasks', id, {id, name: v.name.trim(), start: t && t.start < end ? t.start : Date.now(), end});
    });
  },
  delTask(d) { removed('tasks', S.tasks[d.id], 'انحذفت الترقية'); },
  backup() {
    form('نسخة احتياطية', `<button type="button" data-a="copyBackup">نسخ بيانات الكلان</button>${canEdit ? '<label>استرجاع: الصق النسخة هنا<textarea id="f-json" name="json" rows="5" dir="ltr"></textarea></label><p style="color:var(--mute)">الاسترجاع يضيف ويحدّث، وما يحذف الموجود.</p>' : ''}`, v => {
      if (!canEdit) return;
      let o; try { o = JSON.parse(v.json); } catch { return 'النص مو نسخة صحيحة'; }
      const str = x => typeof x === 'string', int = (x, a, b) => Number.isFinite(x) && x >= a && x <= b, id = x => str(x) && /^[a-z0-9]{1,40}$/.test(x);
      const okM = m => m && id(m.id) && str(m.name) && str(m.tag) && str(m.role) && str(m.note) && int(m.th, 1, 30) && int(m.don, 0, 1e6) && int(m.rec, 0, 1e6);
      const okA = (a, w) => a === null || (a && int(a.t, 1, w.size) && [0, 1, 2, 3].includes(a.s) && int(a.p, 0, 100));
      const okW = w => w && id(w.id) && str(w.foe) && sizes.includes(w.size) && [1, 2].includes(w.per) && [w.end, w.at, w.done, w.fs, w.fp].every(Number.isFinite) && Array.isArray(w.rows) && w.rows.length <= w.size &&
        w.rows.every(r => r && str(r.mid) && str(r.name) && int(r.th, 1, 30) && int(r.target, 1, w.size) && Array.isArray(r.att) && r.att.length === w.per && r.att.every(a => okA(a, w)));
      if (!Array.isArray(o?.members) || !Array.isArray(o.wars) || !o.members.every(okM) || !o.wars.every(okW)) return 'النص مو نسخة صحيحة';
      if (!loaded.members || !loaded.wars) return 'لحظة، البيانات بعدها تتحمل';
      o.members.forEach(m => write('members', m.id, m)); o.wars.forEach(w => write('wars', w.id, w));
      toast('رجعت البيانات');
    }, canEdit ? 'استرجاع' : 'تم');
  },
  copyBackup() { copy(JSON.stringify({members: Object.values(S.members), wars: Object.values(S.wars)})); },
};

document.addEventListener('click', e => { const b = e.target.closest('[data-a]'); if (b) actions[b.dataset.a](b.dataset); });
document.addEventListener('change', e => {
  const i = e.target.dataset.target;
  if (i !== undefined) { change(w => { w.rows[i].target = +e.target.value; }); $('#tg-' + i)?.focus(); }
});
$('#q').addEventListener('input', renderMembers);
$('#sort').addEventListener('change', renderMembers);
$('#msgs').innerHTML = msgs.map((m, i) => `<div class="msg"><p>${m}</p><button data-a="copyMsg" data-i="${i}">نسخ</button></div>`).join('');
addEventListener('hashchange', () => { route(); scrollTo(0, 0); });
setInterval(() => { tick(); if (!$('#v-upgrades').hidden && !$('#tlist').contains(document.activeElement)) renderTasks(); }, 30000);
route();
boot();
if (!window.claude && location.protocol.startsWith('http')) navigator.serviceWorker?.register('sw.js').catch(() => {});
}
