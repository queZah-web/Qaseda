'use strict'
const fs = require('fs')
const path = require('path')
const readline = require('readline/promises')

const CONFIG_PATH = process.env.BOT_CONFIG || path.join(__dirname, 'config.json')
const DEFAULT_PORTS = { java: 25565, bedrock: 19132 }
const MIN_RETRY_MS = 10_000
const MAX_RETRY_MS = 5 * 60_000
const STABLE_MS = 60_000
const CONNECT_TIMEOUT_MS = 60_000

const log = (...args) => console.log(`[${new Date().toLocaleTimeString('en-GB')}]`, ...args)

async function loadConfig () {
  const defaults = JSON.parse(fs.readFileSync(path.join(__dirname, 'config.example.json'), 'utf8'))
  if (fs.existsSync(CONFIG_PATH)) {
    const saved = JSON.parse(fs.readFileSync(CONFIG_PATH, 'utf8'))
    return { ...defaults, port: DEFAULT_PORTS[saved.edition] || defaults.port, ...saved }
  }
  if (!process.stdin.isTTY) {
    throw new Error('config.json not found. Copy config.example.json to config.json and edit it.')
  }

  // First run: ask for the basics and save them.
  const rl = readline.createInterface({ input: process.stdin, output: process.stdout })
  const ask = async (question, fallback) =>
    (await rl.question(`${question} [${fallback}]: `)).trim() || fallback
  const config = { ...defaults }
  console.log('1) Java\n2) Bedrock')
  config.edition = /^(2|b)/i.test(await ask('Choose edition', '1')) ? 'bedrock' : 'java'
  config.host = await ask('Server address (IP)', defaults.host)
  config.port = Number(await ask('Server port', DEFAULT_PORTS[config.edition]))
  config.auth = /^y/i.test(await ask('Sign in with a Microsoft account? (y/n)', 'n')) ? 'microsoft' : 'offline'
  config.username = await ask(config.auth === 'microsoft' ? 'Microsoft account email' : 'Bot name', defaults.username)
  rl.close()
  validate(config)
  fs.writeFileSync(CONFIG_PATH, JSON.stringify(config, null, 2) + '\n')
  log('Saved settings to config.json')
  return config
}

function validate (config) {
  if (!DEFAULT_PORTS[config.edition]) throw new Error('config: "edition" must be "java" or "bedrock"')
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

// Answers servers with a login plugin, each command once per connection.
function loginAnswerer (password) {
  const sent = new Set()
  return (message) => {
    const command = password && message.match(/\/(register|login)\b/i)?.[1].toLowerCase()
    if (!command || sent.has(command)) return null
    sent.add(command)
    log(`Sent /${command}`)
    return command === 'register' ? `/register ${password} ${password}` : `/login ${password}`
  }
}

function run (config) {
  const edition = require(`./src/${config.edition}`)
  let retryMs = MIN_RETRY_MS
  let connection = null
  let retryTimer = null
  let stopping = false

  function connect () {
    log(`Connecting to ${config.host}:${config.port} (${config.edition}) as ${config.username} ...`)
    let ended = false
    let connectTimer = null
    let stableTimer = null

    // Runs once per connection, however it failed.
    const onDown = (why) => {
      if (ended) return
      ended = true
      clearTimeout(connectTimer)
      clearTimeout(stableTimer)
      if (stopping) return
      log(`Disconnected (${why}). Retrying in ${Math.round(retryMs / 1000)}s`)
      retryTimer = setTimeout(connect, retryMs)
      retryMs = Math.min(retryMs * 2, MAX_RETRY_MS)
    }

    const onSpawn = () => {
      clearTimeout(connectTimer)
      log('Bot is in the server and will stay there.')
      stableTimer = setTimeout(() => { retryMs = MIN_RETRY_MS }, STABLE_MS)
    }

    let current
    try {
      current = edition.connect(config, {
        log,
        onSpawn,
        onDown,
        answerLogin: loginAnswerer(config.loginPassword)
      })
    } catch (err) {
      onDown(err.message)
      return
    }
    connection = current

    // Microsoft sign-in waits for a person, so it gets no connect timeout.
    if (config.auth === 'offline' && !ended) {
      connectTimer = setTimeout(() => {
        onDown('connection timed out')
        current.close()
      }, CONNECT_TIMEOUT_MS)
    }
  }

  const stop = () => {
    stopping = true
    clearTimeout(retryTimer)
    log('Stopping bot')
    if (connection) connection.close()
    setTimeout(() => process.exit(0), 500)
  }
  process.on('SIGINT', stop)
  process.on('SIGTERM', stop)

  connect()
}

async function main () {
  const config = await loadConfig()
  validate(config)
  run({ ...config, profilesFolder: path.join(__dirname, 'auth-cache') })
}

main().catch((err) => {
  console.error('Error:', err.message)
  process.exit(1)
})
