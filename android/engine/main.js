'use strict'
// Entry point inside the Android app. Commands arrive and events leave as one
// JSON object per line over two pipes opened by the app.
require('./node18')
const fs = require('fs')
const { StringDecoder } = require('string_decoder')
const { DEFAULTS, findProblem } = require('../../src/config')
const supervisor = require('../../src/supervisor')

const commandFd = Number(process.argv[2])
const eventFd = Number(process.argv[3])
const profilesFolder = process.argv[4]
let bot = null

const emit = (event) => {
  try { fs.writeSync(eventFd, JSON.stringify(event) + '\n') } catch { /* app is gone */ }
}

const commands = {
  start (settings) {
    if (bot) return
    const config = { ...DEFAULTS, ...settings, profilesFolder }
    const problem = findProblem(config)
    if (problem) return emit({ type: 'invalid', field: problem[0] })
    bot = supervisor.start(config, emit)
  },
  stop () {
    if (bot) bot.stop()
    else emit({ type: 'stopped' })
    bot = null
  },
  retry () {
    if (bot) bot.retryNow()
  }
}

process.on('uncaughtException', (err) => {
  if (bot) bot.recover(err)
})
process.on('unhandledRejection', () => {}) // the connection reports its own failures

const decoder = new StringDecoder('utf8')
const chunk = Buffer.alloc(4096)
let pending = ''
function read () {
  fs.read(commandFd, chunk, 0, chunk.length, null, (err, size) => {
    if (err || size === 0) return
    pending += decoder.write(chunk.subarray(0, size))
    const lines = pending.split('\n')
    pending = lines.pop()
    for (const line of lines) {
      const { command, settings } = JSON.parse(line)
      commands[command]?.(settings)
    }
    read()
  })
}
read()
