'use strict'
const $ = (id) => document.getElementById(id)
const PORTS = { java: '25565', bedrock: '19132' }
const EDITIONS = { java: 'Java', bedrock: 'Bedrock' }
let state = { status: 'stopped', since: Date.now(), detail: {}, log: [], form: {}, unrestricted: true }
let formLoaded = false

const choice = (name) => document.querySelector(`input[name=${name}]:checked`).value
const choose = (name, value) => {
  const input = document.querySelector(`input[name=${name}][value="${value}"]`)
  if (input) input.checked = true
}

// Form -----------------------------------------------------------------

function loadForm (form) {
  choose('edition', form.edition || 'java')
  choose('auth', form.auth || 'offline')
  choose('afk', form.afk || '30')
  $('host').value = form.host || ''
  $('port').value = form.port || PORTS[choice('edition')]
  $('name').value = form.name || 'QasedaBot'
  $('email').value = form.email || ''
  $('password').value = form.password || ''
  $('version').value = form.version || ''
  showAccount()
}

function readForm () {
  const text = (id) => $(id).value.trim()
  const form = {
    edition: choice('edition'), auth: choice('auth'), afk: choice('afk'),
    host: text('host'), port: text('port'), name: text('name'), email: text('email'),
    password: text('password'), version: text('version')
  }
  form.engine = {
    edition: form.edition,
    host: form.host,
    port: Number(form.port),
    auth: form.auth,
    username: form.auth === 'offline' ? form.name : form.email,
    version: form.version || false,
    loginPassword: form.password,
    antiAfkSeconds: Number(form.afk)
  }
  return form
}

const CHECKS = {
  host: (f) => !f.host ? 'اكتب عنوان السيرفر.' : /[\s/]/.test(f.host) ? 'اكتب العنوان بس، بدون فراغات أو ‎http://‎.' : '',
  port: (f) => /^\d+$/.test(f.port) && f.port >= 1 && f.port <= 65535 ? '' : 'رقم من 1 إلى 65535.',
  name: (f) => f.auth !== 'offline' || /^\w{3,16}$/.test(f.name) ? '' : 'من 3 إلى 16 حرف: إنكليزي وأرقام و _ بس.',
  email: (f) => f.auth !== 'microsoft' || /^\S+@\S+\.\S+$/.test(f.email) ? '' : 'اكتب إيميل الحساب كامل.',
  password: (f) => /\s/.test(f.password) ? 'الباسورد ما يصير بيه فراغ.' : '',
  version: (f) => !f.version || /^\d+(\.\d+){1,3}$/.test(f.version) ? '' : 'اكتبه مثل 1.20.4 أو اتركه فارغ.'
}

function check (form, only) {
  let first = null
  for (const id of only || Object.keys(CHECKS)) {
    const problem = CHECKS[id](form)
    $(id + '-error').textContent = problem
    $(id).closest('.field').classList.toggle('bad', !!problem)
    if (problem && !first) first = $(id)
  }
  return first
}

function showAccount () {
  const microsoft = choice('auth') === 'microsoft'
  $('name-field').hidden = microsoft
  $('email-field').hidden = !microsoft
}

$('form').addEventListener('input', (event) => {
  const { id, name } = event.target
  if (name === 'edition' && Object.values(PORTS).includes($('port').value)) $('port').value = PORTS[choice('edition')]
  if (name === 'auth') showAccount()
  // Hosting sites show "address:port" as one piece of text.
  const pasted = id === 'host' && $('host').value.trim().match(/^([^\s:/]+):(\d{1,5})$/)
  if (pasted && event.inputType === 'insertFromPaste') {
    $('host').value = pasted[1]
    $('port').value = pasted[2]
  }
  if (CHECKS[id] && event.target.closest('.bad')) check(readForm(), [id])
  App.save(JSON.stringify(readForm()))
})
$('form').addEventListener('submit', (event) => { event.preventDefault(); $('toggle').click() })
$('host').addEventListener('change', () => {
  const typed = $('host').value.trim().match(/^([^\s:/]+):(\d{1,5})$/)
  if (!typed) return
  $('host').value = typed[1]
  $('port').value = typed[2]
  App.save(JSON.stringify(readForm()))
})

// Buttons --------------------------------------------------------------

$('toggle').addEventListener('click', () => {
  if (state.status !== 'stopped') return App.stop()
  document.activeElement.blur()
  const form = readForm()
  const problem = check(form)
  if (problem) {
    const box = problem.closest('details')
    if (box) box.open = true
    problem.focus()
    problem.scrollIntoView({ block: 'center' })
    return
  }
  App.save(JSON.stringify(form))
  App.start()
})
$('allow').addEventListener('click', () => App.allowBackground())
$('open-signin').addEventListener('click', () => App.signIn(state.detail.url, state.detail.code))

// Status ---------------------------------------------------------------

const HEADLINES = {
  stopped: 'البوت متوقف',
  connecting: 'جاري الاتصال…',
  signin: 'باقي تسجيل الدخول',
  online: 'البوت داخل السيرفر',
  waiting: 'انقطع الاتصال'
}

function duration (ms) {
  const seconds = Math.max(0, Math.floor(ms / 1000))
  const pad = (n) => String(n).padStart(2, '0')
  const days = Math.floor(seconds / 86400)
  const clock = `${pad(Math.floor(seconds / 3600) % 24)}:${pad(Math.floor(seconds / 60) % 60)}:${pad(seconds % 60)}`
  return (days ? `${days} يوم و ` : '') + `\u2066${clock}\u2069`
}

function subline () {
  switch (state.status) {
    case 'online': return `شغال من ${duration(Date.now() - state.since)}`
    case 'connecting': return 'هذا ياخذ شوية ثواني'
    case 'signin': return 'البوت ينتظرك تسجل بالحساب'
    case 'waiting': {
      const left = Math.ceil((state.since + (state.detail.retryMs || 0) - Date.now()) / 1000)
      return left > 0 ? `يرجع يحاول بعد ${left} ثانية` : 'يرجع يحاول هسه'
    }
    default: return 'اكتب معلومات سيرفرك وشغّله'
  }
}
const tick = () => { $('subline').textContent = subline() }
setInterval(tick, 1000)

function drawLog () {
  const items = []
  for (const event of state.log) {
    const message = EVENTS[event.type] && EVENTS[event.type](event)
    if (!message) continue
    const [tone, title, detail] = message
    const item = document.createElement('li')
    if (tone) item.className = tone
    const text = document.createElement('div')
    text.textContent = title
    if (detail) {
      const small = document.createElement('small')
      small.dir = 'auto'
      small.textContent = detail
      text.append(small)
    }
    const time = document.createElement('time')
    time.textContent = new Date(event.at).toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' })
    item.append(text, time)
    items.push(item)
  }
  $('events').textContent = ''
  $('events').append(...items)
  $('log').hidden = !items.length
}

// Called by the app with a full snapshot whenever anything changes.
window.render = (next) => {
  const before = state.status
  state = next
  if (!formLoaded) {
    formLoaded = true
    loadForm(state.form)
  }
  const running = state.status !== 'stopped'
  document.body.dataset.status = state.status
  $('headline').textContent = HEADLINES[state.status]
  $('toggle').textContent = running ? 'أوقف البوت' : 'شغّل البوت'
  $('form').hidden = running
  $('summary').hidden = !running
  $('battery').hidden = !running || state.unrestricted
  $('signin').hidden = state.status !== 'signin'
  $('code').textContent = state.detail.code || ''
  if (running) {
    const form = readForm()
    $('sum-edition').textContent = EDITIONS[form.edition]
    $('sum-host').textContent = form.host
    $('sum-host').append(document.createElement('wbr'), `:${form.port}`)
    $('sum-name').textContent = form.engine.username
  }
  if (running !== (before !== 'stopped')) window.scrollTo(0, 0)
  drawLog()
  tick()
}

App.ready()
