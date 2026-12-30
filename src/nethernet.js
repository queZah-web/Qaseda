'use strict'
// Joins Bedrock servers that use NetherNet, the WebRTC transport which replaced
// RakNet on newer dedicated servers. bedrock-protocol can only find NetherNet
// games on the local network; dedicated servers are asked over HTTP on their
// normal port instead: GET /v1/join says whether they support it, and
// POST /v1/join/{id} swaps our connection offer for their answer.
const dgram = require('dgram')
const dns = require('dns')
const http = require('http')
const https = require('https')
const net = require('net')
const os = require('os')
const library = require('bedrock-protocol/src/nethernet')
const { Client, SignalStructure, SignalType } = require('nethernet')

const HTTP_TIMEOUT_MS = 5000
const MAX_REPLY = 256 * 1024
const OPEN_TIMEOUT_MS = 20_000
const CHECK_TRIES = 8 // spread over about 13 seconds, the library gives up after 1.5
const MAX_CANDIDATES = 20

function request (url, method, body) {
  return new Promise((resolve, reject) => {
    const req = (url.startsWith('https:') ? https : http).request(url, {
      method,
      agent: false,
      headers: body ? { 'content-type': 'application/sdp', 'content-length': Buffer.byteLength(body) } : {}
    }, (res) => {
      const address = res.socket.remoteAddress.replace(/^::ffff:/, '')
      let text = ''
      res.setEncoding('utf8')
      res.on('data', (part) => {
        text += part
        if (text.length > MAX_REPLY) req.destroy(new Error('reply is too long'))
      })
      res.on('end', () => resolve({ status: res.statusCode, text, address }))
      res.on('error', reject)
    })
    const timer = setTimeout(() => req.destroy(new Error('no answer')), HTTP_TIMEOUT_MS)
    req.on('close', () => clearTimeout(timer))
    req.on('error', reject)
    req.end(body)
  })
}

// Resolves to { url, protocol, version } when the server takes NetherNet joins,
// and rejects otherwise. Servers may leave out their version.
async function probe (host, port) {
  const address = `${host.includes(':') ? `[${host}]` : host}:${port}`
  let lastError
  for (const url of [`https://${address}`, `http://${address}`]) {
    try {
      const { status, text } = await request(`${url}/v1/join`, 'GET')
      if (status < 200 || status > 299) throw new Error(`HTTP ${status}`)
      let info = {}
      try { info = JSON.parse(text) || {} } catch {}
      return { url, protocol: info.protocol, version: info.version }
    } catch (err) {
      lastError = err
      if (err.code === 'ECONNREFUSED') break
    }
  }
  throw lastError
}

// The WebRTC library offers the server every address it finds on this machine,
// but skips VPNs, and Android may refuse to list addresses at all. Make sure the
// one that leads to the server is always there.
const listInterfaces = os.networkInterfaces
let routeAddress = null
os.networkInterfaces = () => {
  let found = {}
  try { found = listInterfaces() } catch {}
  if (!routeAddress) return found
  const all = { route: [{ address: routeAddress, family: 'IPv4', internal: false }] }
  for (const [name, list] of Object.entries(found)) all[name] = list.filter(({ address }) => address !== routeAddress)
  return all
}

function findRoute (host) {
  return new Promise((resolve) => {
    const socket = dgram.createSocket('udp4')
    const done = (address) => {
      routeAddress = address && !address.startsWith('127.') ? address : null
      try { socket.close() } catch {}
      resolve()
    }
    socket.on('error', () => done(null))
    // Connecting a UDP socket sends nothing, it only picks the way out.
    socket.connect(9, host, () => done(socket.address().address))
  })
}

// The answer lists where the game connection may be opened. Hosted servers often
// run in a container and list only its private address, and some list a name,
// which the WebRTC library ignores. So names are looked up, and every port is
// also tried at the address that just answered us, as is the server's own port.
async function reachable (answer, address, port) {
  const lines = answer.split(/\r?\n/).filter((line) => line && !line.startsWith('a=identity:'))
  const rest = lines.filter((line) => !/^a=(candidate:|end-of-candidates)/.test(line))
  const found = new Map()
  const add = (host, port, priority) => {
    const key = `${host} ${port}`
    if (net.isIP(host) && port > 0 && !found.has(key) && found.size < MAX_CANDIDATES) found.set(key, priority)
  }
  const ports = new Set()
  for (const line of lines) {
    const [, , transport, priority, host, port] = line.startsWith('a=candidate:') ? line.split(' ') : []
    if (transport?.toLowerCase() !== 'udp') continue
    ports.add(Number(port))
    if (net.isIP(host)) add(host, Number(port), Number(priority))
    else for (const { address } of await dns.promises.lookup(host, { all: true }).catch(() => [])) add(address, Number(port), Number(priority))
  }
  ports.add(port)
  let priority = 1000
  for (const port of ports) add(address, port, priority--)
  const candidates = [...found].map(([key, priority], i) => `a=candidate:${i + 1} 1 udp ${priority} ${key} typ host`)
  return { sdp: [...rest, ...candidates, 'a=end-of-candidates', ''].join('\r\n'), ports: [...ports] }
}

// Keeps knocking for longer than the library does by itself. Only the opening
// checks pass a number of tries; the later checks that keep the connection alive
// pass an object, and must go through untouched.
function keepChecking (rtc) {
  for (const { connection } of rtc.iceTransports) {
    for (const protocol of connection.protocols) {
      const request = protocol.request.bind(protocol)
      protocol.request = (message, address, key, tries, ...more) => request(message, address, key, typeof tries === 'number' ? Math.max(tries, CHECK_TRIES) : tries, ...more)
    }
  }
}

// Same shape as the library's own transport. `networkId` carries
// { url, identity() } in place of an id, see useHttpServers().
class HttpTransport {
  constructor ({ networkId: { url, identity } }) {
    this.url = url
    this.identity = identity
    this.connected = false
    this.nethernet = new Client(0n, '127.0.0.1', { inactivityTimeoutMs: OPEN_TIMEOUT_MS })
    clearInterval(this.nethernet.pingInterval) // local network search, not needed
    this.nethernet.signalHandler = (signal) => this.exchange(signal)
    this.nethernet.on('connected', (connection) => {
      this.connected = true
      this.onConnected(connection)
    })
    this.nethernet.on('error', (err) => this.onError(err))
    this.nethernet.on('disconnect', (_, reason) => {
      if (this.connected) this.onCloseConnection(reason)
      else this.onError(this.openError(reason))
    })
    this.nethernet.on('encapsulated', (data, address) => this.onEncapsulated({ buffer: data }, address))
  }

  async connect () {
    await findRoute(new URL(this.url).hostname) // by then identity() has the client it reads
    this.nethernet.identity = this.identity()
    this.nethernet.connect()
  }

  openError (reason) {
    const message = this.reached
      ? `the NetherNet connection was opened but not completed (${reason})`
      : `could not open the NetherNet connection, no reply on UDP port ${(this.ports || []).join(', ')}`
    return Object.assign(new Error(message), { code: 'NETHERNET_OPEN' })
  }

  // The offer already lists every address we have, so only it is sent. The
  // server also signs its answer with its own key; a game client asks the
  // player once whether to trust that key, which a bot has no way to judge.
  async exchange (signal) {
    if (signal.type !== SignalType.ConnectRequest) return
    try {
      const { status, text, address } = await request(`${this.url}/v1/join/${this.nethernet.networkId}`, 'POST', signal.data)
      if (status === 401 || status === 403) throw new Error(`server refused the bot's account (HTTP ${status})`)
      if (status < 200 || status > 299) throw new Error(`server refused to connect (HTTP ${status})`)
      if (!text.startsWith('v=')) throw new Error(`server refused to connect: ${text.slice(0, 100)}`)
      const { hostname, port, protocol } = new URL(this.url)
      const { sdp, ports } = await reachable(text, address || hostname, Number(port) || (protocol === 'https:' ? 443 : 80))
      const rtc = this.nethernet.rtcConnection
      if (!rtc) return // closed meanwhile
      this.ports = ports
      rtc.iceConnectionStateChange.subscribe((state) => { if (state === 'connected' || state === 'completed') this.reached = true })
      keepChecking(rtc)
      this.nethernet.handleSignal(new SignalStructure(SignalType.ConnectResponse, signal.connectionId, sdp, 0n))
    } catch (err) {
      this.onError(err)
    }
  }

  sendReliable (data) {
    this.nethernet.send(data)
  }

  close () {
    this.nethernet.close()
  }
}

// Must run before bedrock-protocol loads: teaches it to accept an HTTP server
// where it expects the id of a game on the local network.
function useHttpServers () {
  const LanTransport = library.NethernetClient
  library.NethernetClient = function (options) {
    return new (options.networkId?.url ? HttpTransport : LanTransport)(options)
  }
}

// Proves who is joining. Without an account the bot signs its own token, which
// servers accept when online-mode is off.
function identityOf (client) {
  if (!client.multiplayerToken) client.createClientChain(null, true)
  return { privateKey: client.ecdhKeyPair.privateKey, token: client.multiplayerToken }
}

module.exports = { probe, useHttpServers, identityOf }
