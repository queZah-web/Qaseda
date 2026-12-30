'use strict'
const fs = require('fs')
const path = require('path')
const readline = require('readline/promises')
const { DEFAULTS, DEFAULT_PORTS, findProblem } = require('./src/config')
const supervisor = require('./src/supervisor')

const CONFIG_PATH = process.env.BOT_CONFIG || path.join(__dirname, 'config.json')

const log = (...args) => console.log(`[${new Date().toLocaleTimeString('en-GB')}]`, ...args)

async function loadConfig () {
  if (fs.existsSync(CONFIG_PATH)) {
    const saved = JSON.parse(fs.readFileSync(CONFIG_PATH, 'utf8'))
    const config = { ...DEFAULTS, port: DEFAULT_PORTS[saved.edition] || DEFAULTS.port, ...saved }
    validate(config)
    return config
  }
  if (!process.stdin.isTTY) {
    throw new Error('config.json not found. Copy config.example.json to config.json and edit it.')
  }

  // First run: ask for the basics and save them.
  const rl = readline.createInterface({ input: process.stdin, output: process.stdout })
  const ask = async (question, fallback) =>
    (await rl.question(`${question} [${fallback}]: `)).trim() || fallback
  const config = { ...DEFAULTS }
  console.log('1) Java\n2) Bedrock')
  config.edition = /^(2|b)/i.test(await ask('Choose edition', '1')) ? 'bedrock' : 'java'
  config.host = await ask('Server address (IP)', DEFAULTS.host)
  config.port = Number(await ask('Server port', DEFAULT_PORTS[config.edition]))
  config.auth = /^y/i.test(await ask('Sign in with a Microsoft account? (y/n)', 'n')) ? 'microsoft' : 'offline'
  config.username = await ask(config.auth === 'microsoft' ? 'Microsoft account email' : 'Bot name', DEFAULTS.username)
  rl.close()
  validate(config)
  fs.writeFileSync(CONFIG_PATH, JSON.stringify(config, null, 2) + '\n')
  log('Saved settings to config.json')
  return config
}

function validate (config) {
  const problem = findProblem(config)
  if (problem) throw new Error(`config: "${problem[0]}" ${problem[1]}`)
}

async function main () {
  const config = await loadConfig()

  const describe = {
    connecting: () => `Connecting to ${config.host}:${config.port} (${config.edition}) as ${config.username} ...`,
    version: (e) => `Server version ${e.version}`,
    online: () => 'Bot is in the server and will stay there.',
    signin: (e) => `Microsoft sign-in: open ${e.url} and enter code ${e.code}`,
    login: (e) => `Sent /${e.command}`,
    died: () => 'Bot died, respawning',
    kicked: (e) => `Kicked: ${e.reason}`,
    note: (e) => e.text,
    offline: (e) => `Disconnected (${e.reason}). Retrying in ${Math.round(e.retryMs / 1000)}s`,
    stopped: () => 'Bot stopped'
  }
  const bot = supervisor.start(
    { ...config, profilesFolder: path.join(__dirname, 'auth-cache') },
    (event) => log(describe[event.type](event))
  )

  process.on('uncaughtException', (err) => bot.recover(err))
  const stop = () => {
    bot.stop()
    setTimeout(() => process.exit(0), 500)
  }
  process.on('SIGINT', stop)
  process.on('SIGTERM', stop)
}

main().catch((err) => {
  console.error('Error:', err.message)
  process.exit(1)
})
