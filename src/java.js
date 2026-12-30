'use strict'
const mineflayer = require('mineflayer')

// Every edition module exports connect(config, hooks) and returns { close }.
function connect (config, { log, onSpawn, onDown, answerLogin }) {
  const bot = mineflayer.createBot({
    host: config.host,
    port: config.port,
    username: config.username,
    auth: config.auth,
    version: config.version || false,
    profilesFolder: config.profilesFolder,
    viewDistance: 'tiny'
  })
  let afkTimer = null

  bot.once('spawn', () => {
    onSpawn()
    afkTimer = setInterval(() => antiAfk(bot), config.antiAfkSeconds * 1000)
  })

  bot.on('messagestr', (message, position, _json, sender) => {
    // Only answer the server itself, never another player's chat.
    if (position === 'chat' || (sender && !/^[0-]+$/.test(String(sender)))) return
    const command = answerLogin(message)
    if (command) bot.chat(command)
  })

  bot.on('death', () => log('Bot died, respawning'))
  bot.on('kicked', (reason) => {
    log('Kicked:', typeof reason === 'string' ? reason : JSON.stringify(reason))
  })
  bot.on('error', (err) => {
    onDown(err.message || err.code || 'unknown error')
    bot.end()
  })
  bot.on('end', (reason) => {
    clearInterval(afkTimer)
    onDown(reason || 'connection closed')
  })

  return { close: () => bot.end() }
}

function antiAfk (bot) {
  if (!bot.entity) return
  // Stays on the same block, so it cannot walk off an edge.
  bot.look(Math.random() * Math.PI * 2 - Math.PI, Math.random() - 0.5).catch(() => {})
  bot.swingArm()
  bot.setControlState('jump', true)
  setTimeout(() => bot.setControlState('jump', false), 300)
}

module.exports = { connect }
