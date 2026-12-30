'use strict'
const editions = {
  java: () => require('./java'),
  bedrock: () => require('./bedrock')
}
const MIN_RETRY_MS = 10_000
const MAX_RETRY_MS = 5 * 60_000
const STABLE_MS = 60_000
const CONNECT_TIMEOUT_MS = 60_000

// Keeps one bot connected until stop() is called. Everything that happens is
// reported through emit({ type, ... }):
//   connecting | version | online | signin | login | died | kicked | note |
//   offline { reason, retryMs } | stopped
function start (config, emit) {
  let retryMs = MIN_RETRY_MS
  let connection = null
  let currentDown = null
  let retryTimer = null
  let waiting = false
  let stopping = false

  function connect () {
    waiting = false
    emit({ type: 'connecting' })
    let ended = false
    let connectTimer = null
    let stableTimer = null

    // Runs once per connection, however it failed.
    const onDown = (reason) => {
      if (ended) return
      ended = true
      clearTimeout(connectTimer)
      clearTimeout(stableTimer)
      if (stopping) return
      emit({ type: 'offline', reason: String(reason), retryMs })
      waiting = true
      retryTimer = setTimeout(connect, retryMs)
      retryMs = Math.min(retryMs * 2, MAX_RETRY_MS)
    }
    currentDown = onDown

    const onSpawn = () => {
      if (ended) return
      clearTimeout(connectTimer)
      emit({ type: 'online' })
      stableTimer = setTimeout(() => { retryMs = MIN_RETRY_MS }, STABLE_MS)
    }

    let current
    try {
      current = editions[config.edition]().connect(config, {
        emit: (event) => { if (!ended && !stopping) emit(event) },
        onSpawn,
        onDown,
        answerLogin: loginAnswerer(config.loginPassword, emit)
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

  connect()

  return {
    stop () {
      if (stopping) return
      stopping = true
      waiting = false
      clearTimeout(retryTimer)
      currentDown('stopped')
      closeQuietly()
      emit({ type: 'stopped' })
    },
    // Skips the rest of the wait, e.g. when the network has just come back.
    retryNow () {
      if (!waiting) return
      clearTimeout(retryTimer)
      retryMs = MIN_RETRY_MS
      connect()
    },
    // For errors nothing else caught: drop this connection and try again.
    recover (err) {
      if (stopping) return
      currentDown(err?.message || 'unexpected error')
      closeQuietly()
    }
  }

  function closeQuietly () {
    try { connection?.close() } catch { /* already gone */ }
  }
}

// Answers servers with a login plugin, each command once per connection.
function loginAnswerer (password, emit) {
  const sent = new Set()
  return (message) => {
    const command = password && message.match(/\/(register|login)\b/i)?.[1].toLowerCase()
    if (!command || sent.has(command)) return null
    sent.add(command)
    emit({ type: 'login', command })
    return command === 'register' ? `/register ${password} ${password}` : `/login ${password}`
  }
}

module.exports = { start }
