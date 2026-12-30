'use strict'
const dns = require('dns')
const os = require('os')
const { randomUUID } = require('crypto')
const { setTimeout: sleep } = require('timers/promises')
const nethernet = require('./nethernet')
const { plainText } = require('./text')

const TICK_MS = 50
const PING_TRIES = 3
const LAN_TIMEOUT_MS = 3000
const HTTP_GRACE_MS = 2000
const STEP = 0.1 // blocks moved per tick while nudging
const STEP_TICKS = 3 // this many ticks forward, then the same back

const bedrock = loadBedrock()
const { Versions } = require('bedrock-protocol/src/options')
const nethernetVersions = Object.keys(Versions)
  .filter((version) => Versions[version] >= Versions['1.26.51'])
  .sort((a, b) => Versions[b] - Versions[a])
let wrongGuesses = 0
let tryRaknet = false // NetherNet answered last time, but its connection did not open

// raknet-native looks up its prebuilt file by OS major version and only ships
// one per platform, so report the version it was built for while it loads.
// Where it has none at all, our own RakNet client takes its place.
function loadBedrock () {
  const builtFor = { linux: '5.0.0', win32: '10.0.0', darwin: '21.0.0' }[process.platform]
  const realRelease = os.release
  if (builtFor) os.release = () => builtFor
  try {
    require('raknet-native')
  } catch {
    const id = require.resolve('raknet-native')
    require.cache[id] = { id, filename: id, loaded: true, exports: require('./raknet') }
  } finally {
    os.release = realRelease
  }
  nethernet.useHttpServers()
  return require('bedrock-protocol')
}

// Finds out how the server is reached and which version it runs. Asks in every
// way at once; NetherNet over HTTP wins, as it does in the game itself.
async function findServer (config) {
  // Asking an unknown name only times out; this says what is really wrong.
  await dns.promises.lookup(config.host)
  const viaHttp = nethernet.probe(config.host, config.port)
    .then((found) => ({ ...found, transport: 'nethernet', networkId: { url: found.url } }))
  const viaRaknet = pingRaknet(config)
    .then((ad) => ({ transport: 'raknet', version: ad.version, protocol: ad.protocol }))
  const viaLan = bedrock.ping({ transport: 'nethernet', host: config.host, timeout: LAN_TIMEOUT_MS })
    .then((ad) => ({ transport: 'nethernet', networkId: ad.networkId, version: ad.gameVersion, protocol: ad.version === 4 ? undefined : ad.protocol }))
  viaRaknet.catch(() => {})
  viaLan.catch(() => {})
  // A server that already answered elsewhere gets only a moment to answer here.
  const giveUp = Promise.any([viaRaknet, viaLan]).then(() => sleep(HTTP_GRACE_MS), () => new Promise(() => {}))
  const http = await Promise.race([viaHttp.catch(() => null), giveUp])
  if (http) {
    const raknet = tryRaknet && await viaRaknet.catch(() => null)
    if (raknet) return raknet
    // Some servers leave their version out of the HTTP reply but not elsewhere.
    if (http.protocol || http.version) return http
    const other = await Promise.any([viaLan, viaRaknet]).catch(() => ({}))
    return { ...http, version: other.version, protocol: other.protocol }
  }
  try {
    return await viaRaknet
  } catch (err) {
    return viaLan.catch(() => { throw new Error(`server is not answering (${err.message})`) })
  }
}

async function pingRaknet (config) {
  let lastError
  for (let i = 0; i < PING_TRIES; i++) {
    try {
      return await bedrock.ping({ transport: 'raknet', host: config.host, port: config.port })
    } catch (err) {
      lastError = err
    }
  }
  throw lastError
}

function pickVersion (config, { version, protocol }, emit) {
  if (config.version) return config.version
  const short = String(version).split('.').slice(0, 3).join('.')
  if (Versions[short]) return short
  const match = Object.keys(Versions).find((v) => Versions[v] === Number(protocol))
  if (match) return match
  // Not told, or newer than we know. NetherNet servers may never say, so go
  // through the versions that can use it, newest first, one per attempt.
  const guess = nethernetVersions[wrongGuesses % nethernetVersions.length]
  emit({ type: 'note', text: `Server version ${version || protocol || ''} is not known, trying ${guess}`.replace('  ', ' ') })
  return guess
}

function connect (config, hooks) {
  const { emit } = hooks
  let client = null
  let closed = false
  let joined = false
  const onSpawn = () => {
    joined = true
    hooks.onSpawn()
  }
  let down = false
  const onDown = (reason, code) => {
    if (down) return
    down = true
    tryRaknet = code === 'NETHERNET_OPEN'
    if (client && !joined && !closed && !tryRaknet) wrongGuesses++
    hooks.onDown(reason)
  }

  const close = () => {
    closed = true
    if (!client) return
    try { client.disconnect() } catch { client.close() }
    // close() drops every listener; a late 'error' would otherwise crash us.
    client.on('error', () => {})
  }

  findServer(config).then((server) => {
    if (closed) return
    const version = pickVersion(config, server, emit)
    emit({ type: 'version', version })
    if (server.networkId?.url) server.networkId.identity = () => nethernet.identityOf(client)
    client = bedrock.createClient({
      host: config.host,
      port: config.port,
      username: config.username,
      offline: config.auth === 'offline',
      profilesFolder: config.profilesFolder,
      version,
      transport: server.transport,
      nethernet: { networkId: server.networkId },
      connectTimeout: server.transport === 'nethernet' ? 30_000 : 9000, // NetherNet has its own, shorter limit
      skipPing: true, // already done above
      viewDistance: 4,
      conLog: null,
      onMsaCode: (data) => emit({ type: 'signin', url: data.verification_uri, code: data.user_code })
    })
    patchClient(client, emit)
    // The library stays silent when the connection never opens.
    client.connection.raknet?.on('disconnect', ({ reason } = {}) => onDown(reason || 'connection closed'))
    play(client, config, { ...hooks, onSpawn, onDown }, version, close)
  }).catch((err) => {
    onDown(err.message)
    close()
  })

  return { close }
}

// Works around problems in bedrock-protocol.
function patchClient (client, emit) {
  // Before 1.20.60 every batch must be compressed, but the library sends small
  // ones raw and the server silently ignores them, so joining never finishes.
  if (!client.features.compressorInHeader) {
    client.compressionThreshold = 0
    client.on('network_settings', () => { client.compressionThreshold = 0 })
  }
  // Some packets, such as recipes, are beyond what the library can read. They do
  // not matter to us, so mark their errors apart from real connection errors.
  const parse = client.deserializer.parsePacketBuffer.bind(client.deserializer)
  client.deserializer.parsePacketBuffer = (buffer) => {
    try {
      return parse(buffer)
    } catch (err) {
      err.unreadable = true
      throw err
    }
  }
  // A malformed packet throws outside any handler and would end the process.
  const handle = client.handle.bind(client)
  client.handle = (buffer) => {
    try {
      handle(buffer)
    } catch (err) {
      emit({ type: 'note', text: `Ignored a bad packet: ${err.message}` })
    }
  }
}

function play (client, config, { emit, onSpawn, onDown, answerLogin }, version, close) {
  const timers = []
  let spawned = false
  let dead = false
  let tick = 0n
  let position = { x: 0, y: 0, z: 0 }
  let pitch = 0
  let yaw = 0
  let nudge = 0 // ticks left in the current anti-AFK movement
  const usesInputList = Versions[version] >= Versions['1.26.40']
  const commandVersion = Versions[version] >= Versions['1.21.130'] ? 'latest' : 52

  const send = (name, params) => {
    try {
      client.queue(name, params)
    } catch (err) {
      emit({ type: 'note', text: `Could not send ${name}: ${err.message}` })
    }
  }

  client.on('start_game', (packet) => {
    position = { ...packet.player_position }
  })
  client.on('move_player', (packet) => {
    if (BigInt(packet.runtime_id) === BigInt(client.entityId ?? -1)) position = { ...packet.position }
  })
  client.on('correct_player_move_prediction', (packet) => {
    position = { ...packet.position }
  })

  client.on('spawn', () => {
    spawned = true
    onSpawn()
    timers.push(setInterval(sendInput, TICK_MS))
    timers.push(setInterval(startNudge, config.antiAfkSeconds * 1000))
  })

  function startNudge () {
    if (dead) return
    yaw = Math.random() * 360 - 180
    pitch = Math.random() * 40 - 20
    nudge = STEP_TICKS * 2
    send('animate', {
      action_id: 'swing_arm',
      runtime_entity_id: client.entityId,
      data: 0,
      has_swing_source: false,
      hand: 'main_hand'
    })
  }

  // Real clients report their input every tick. Unused fields are ignored by
  // the serializer, so one object covers every protocol version.
  function sendInput () {
    if (dead) return
    let direction = 0
    if (nudge > 0) {
      direction = nudge > STEP_TICKS ? 1 : -1
      nudge--
    }
    const rad = yaw * Math.PI / 180
    const delta = {
      x: -Math.sin(rad) * STEP * direction,
      y: 0,
      z: Math.cos(rad) * STEP * direction
    }
    position = { x: position.x + delta.x, y: position.y, z: position.z + delta.z }
    const pressed = direction === 1 ? ['up'] : direction === -1 ? ['down'] : []
    const move = { x: 0, z: direction }
    send('player_auth_input', {
      pitch,
      yaw,
      position,
      move_vector: move,
      head_yaw: yaw,
      input_data: usesInputList
        ? pressed
        : Object.fromEntries([['_value', 0n], ...pressed.map((key) => [key, true])]),
      input_mode: 'mouse',
      play_mode: 'screen',
      interaction_model: 'crosshair',
      interact_rotation: { x: pitch, z: yaw },
      tick: tick++,
      delta,
      transaction_presence: false,
      item_stack_request_presence: false,
      block_action_presence: false,
      vehicle_rotation_presence: false,
      predicted_vehicle_presence: false,
      analogue_move_vector: move,
      camera_orientation: { x: -Math.sin(rad), y: 0, z: Math.cos(rad) },
      raw_move_vector: move
    })
  }

  const die = () => {
    if (dead || !spawned) return
    dead = true
    emit({ type: 'died' })
    timers.push(setTimeout(() => {
      send('respawn', { position, state: 2, runtime_entity_id: client.entityId })
    }, 1000))
  }
  client.on('set_health', (packet) => { if (packet.health <= 0) die() })
  client.on('respawn', (packet) => {
    if (packet.state === 0) die()
    if (packet.state !== 1 || !dead) return
    position = { ...packet.position }
    const origin = { x: 0, y: 0, z: 0 }
    send('player_action', {
      runtime_entity_id: client.entityId,
      action: 'respawn',
      position: origin,
      result_position: origin,
      face: -1
    })
    dead = false
  })

  client.on('text', (packet) => {
    // Only answer the server itself, never another player's chat.
    if (['chat', 'whisper', 'announcement'].includes(packet.type)) return
    const command = answerLogin(packet.message || '')
    if (!command) return
    send('command_request', {
      command,
      origin: { type: 'player', uuid: randomUUID(), request_id: '', player_entity_id: 0n },
      internal: false,
      version: commandVersion
    })
  })

  client.on('disconnect', (packet) => {
    emit({ type: 'kicked', reason: plainText(packet.message || packet.reason || 'unknown') })
  })
  client.on('error', (err) => {
    if (spawned || err.unreadable) return
    onDown(err.message || 'unknown error', err.code)
    close()
  })
  client.on('close', () => {
    timers.forEach(clearInterval)
    onDown('connection closed')
    setImmediate(() => client.on('error', () => {}))
  })
}

module.exports = { connect }
