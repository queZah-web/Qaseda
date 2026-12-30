'use strict'
const fs = require('fs')
const path = require('path')
const readline = require('readline/promises')
const mineflayer = require('mineflayer')

const CONFIG_PATH = process.env.BOT_CONFIG || path.join(__dirname, 'config.json')
const MIN_RETRY_MS = 10_000
const MAX_RETRY_MS = 5 * 60_000
const STABLE_MS = 60_000
const CONNECT_TIMEOUT_MS = 60_000

const log = (...args) => console.log(`[${new Date().toLocaleTimeString('en-GB')}]`, ...args)

async function loadConfig () {
  const defaults = JSON.parse(fs.readFileSync(path.join(__dirname, 'config.example.json'), 'utf8'))
  if (fs.existsSync(CONFIG_PATH)) {
    return { ...defaults, ...JSON.parse(fs.readFileSync(CONFIG_PATH, 'utf8')) }
  }
  if (!process.stdin.isTTY) {
    throw new Error('config.json not found. Copy config.example.json to config.json and edit it.')
  }

  // First run: ask for the basics and save them.
  const rl = readline.createInterface({ input: process.stdin, output: process.stdout })
  const ask = async (question, fallback) =>
    (await rl.question(`${question} [${fallback}]: `)).trim() || fallback
  const config = { ...defaults }
  config.host = await ask('Server address (IP)', defaults.host)
  config.port = Number(await ask('Server port', defaults.port))
  config.username = await ask('Bot name', defaults.username)
  rl.close()
  fs.writeFileSync(CONFIG_PATH, JSON.stringify(config, null, 2) + '\n')
  log('Saved settings to config.json')
  return config
}

function validate (config) {
  if (!config.host) throw new Error('config: "host" is required')
  if (!Number.isInteger(config.port) || config.port < 1 || config.port > 65535) {
    throw new Error('config: "port" must be a number from 1 to 65535')
  }
  if (!['offline', 'microsoft'].includes(config.auth)) {
    throw new Error('config: "auth" must be "offline" or "microsoft"')
  }
  if (config.auth === 'offline' && !/^\w{3,16}$/.test(config.username)) {
    throw new Error('config: "username" must be 3-16 English letters, digits or _')
  }
  if (!(config.antiAfkSeconds >= 5)) throw new Error('config: "antiAfkSeconds" must be 5 or more')
}

function reasonText (reason) {
  return typeof reason === 'string' ? reason : JSON.stringify(reason)
}

function run (config) {
  let retryMs = MIN_RETRY_MS
  let bot = null
  let retryTimer = null
  let stopping = false

  function connect () {
    log(`Connecting to ${config.host}:${config.port} as ${config.username} ...`)
    const timers = []
    let ended = false

    // Runs once per connection, however it failed.
    const onDown = (why) => {
      if (ended) return
      ended = true
      timers.forEach(clearInterval)
      if (stopping) return
      log(`Disconnected (${why}). Retrying in ${Math.round(retryMs / 1000)}s`)
      retryTimer = setTimeout(connect, retryMs)
      retryMs = Math.min(retryMs * 2, MAX_RETRY_MS)
    }

    let current
    try {
      current = mineflayer.createBot({
        host: config.host,
        port: config.port,
        username: config.username,
        auth: config.auth,
        version: config.version || false,
        profilesFolder: path.join(__dirname, 'auth-cache'),
        viewDistance: 'tiny'
      })
    } catch (err) {
      onDown(err.message)
      return
    }
    bot = current

    // Microsoft sign-in waits for a person, so it gets no connect timeout.
    if (config.auth === 'offline') {
      const timeout = setTimeout(() => {
        onDown('connection timed out')
        current.end()
      }, CONNECT_TIMEOUT_MS)
      timers.push(timeout)
      current.once('spawn', () => clearTimeout(timeout))
    }

    current.once('spawn', () => {
      log('Bot is in the server and will stay there.')
      timers.push(setTimeout(() => { retryMs = MIN_RETRY_MS }, STABLE_MS))
      timers.push(setInterval(() => antiAfk(current), config.antiAfkSeconds * 1000))
    })

    // Servers with a login plugin (AuthMe and similar).
    if (config.loginPassword) {
      const sent = new Set()
      current.on('messagestr', (message, position, _json, sender) => {
        // Only answer the server itself, never another player's chat.
        if (position === 'chat' || (sender && !/^[0-]+$/.test(String(sender)))) return
        const command = message.match(/\/(register|login)\b/i)?.[1].toLowerCase()
        if (!command || sent.has(command)) return
        sent.add(command)
        const pw = config.loginPassword
        current.chat(command === 'register' ? `/register ${pw} ${pw}` : `/login ${pw}`)
        log(`Sent /${command}`)
      })
    }

    current.on('death', () => log('Bot died, respawning'))
    current.on('kicked', (reason) => log('Kicked:', reasonText(reason)))
    current.on('error', (err) => {
      onDown(err.message || err.code || 'unknown error')
      current.end()
    })
    current.on('end', (reason) => onDown(reason || 'connection closed'))
  }

  function antiAfk (current) {
    if (!current.entity) return
    // Stays on the same block, so it cannot walk off an edge.
    current.look(Math.random() * Math.PI * 2 - Math.PI, Math.random() - 0.5).catch(() => {})
    current.swingArm()
    current.setControlState('jump', true)
    setTimeout(() => current.setControlState('jump', false), 300)
  }

  const stop = () => {
    stopping = true
    clearTimeout(retryTimer)
    log('Stopping bot')
    if (bot) bot.end()
    setTimeout(() => process.exit(0), 500)
  }
  process.on('SIGINT', stop)
  process.on('SIGTERM', stop)

  connect()
}

async function main () {
  const config = await loadConfig()
  validate(config)
  run(config)
}

main().catch((err) => {
  console.error('Error:', err.message)
  process.exit(1)
})
