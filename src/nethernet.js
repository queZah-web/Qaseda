'use strict'
// Joins Bedrock servers that use NetherNet, the WebRTC transport which replaced
// RakNet on newer dedicated servers. bedrock-protocol can only find NetherNet
// games on the local network; dedicated servers are asked over HTTP on their
// normal port instead: GET /v1/join says whether they support it, and
// POST /v1/join/{id} swaps our connection offer for their answer.
const dgram = require('dgram')
const http = require('http')
const https = require('https')
const os = require('os')
const library = require('bedrock-protocol/src/nethernet')
const { Client, SignalStructure, SignalType } = require('nethernet')

const HTTP_TIMEOUT_MS = 5000
const MAX_REPLY = 256 * 1024

function request (url, method, body) {
  return new Promise((resolve, reject) => {
    const req = (url.startsWith('https:') ? https : http).request(url, {
      method,
      agent: false,
      headers: body ? { 'content-type': 'application/sdp', 'content-length': Buffer.byteLength(body) } : {}
    }, (res) => {
      let text = ''
      res.setEncoding('utf8')
      res.on('data', (part) => {
        text += part
        if (text.length > MAX_REPLY) req.destroy(new Error('reply is too long'))
      })
      res.on('end', () => resolve({ status: res.statusCode, text }))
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

// Same shape as the library's own transport. `networkId` carries
// { url, identity() } in place of an id, see useHttpServers().
class HttpTransport {
  constructor ({ networkId: { url, identity } }) {
    this.url = url
    this.identity = identity
    this.connected = false
    this.nethernet = new Client(0n, '127.0.0.1')
    clearInterval(this.nethernet.pingInterval) // local network search, not needed
    this.nethernet.signalHandler = (signal) => this.exchange(signal)
    this.nethernet.on('connected', (connection) => {
      this.connected = true
      this.onConnected(connection)
    })
    this.nethernet.on('error', (err) => this.onError(err))
    this.nethernet.on('disconnect', (_, reason) => {
      if (this.connected) this.onCloseConnection(reason)
      else this.onError(new Error(`could not open the NetherNet connection (${reason}), check that the server's UDP port is open`))
    })
    this.nethernet.on('encapsulated', (data, address) => this.onEncapsulated({ buffer: data }, address))
  }

  async connect () {
    await findRoute(new URL(this.url).hostname) // by then identity() has the client it reads
    this.nethernet.identity = this.identity()
    this.nethernet.connect()
  }

  // The offer already lists every address we have, so only it is sent. The
  // server also signs its answer with its own key; a game client asks the
  // player once whether to trust that key, which a bot has no way to judge.
  async exchange (signal) {
    if (signal.type !== SignalType.ConnectRequest) return
    try {
      const { status, text } = await request(`${this.url}/v1/join/${this.nethernet.networkId}`, 'POST', signal.data)
      if (status === 401 || status === 403) throw new Error(`server refused the bot's account (HTTP ${status})`)
      if (status < 200 || status > 299) throw new Error(`server refused to connect (HTTP ${status})`)
      if (!text.startsWith('v=')) throw new Error(`server refused to connect: ${text.slice(0, 100)}`)
      const answer = text.split(/\r?\n/).filter((line) => !line.startsWith('a=identity:')).join('\r\n')
      this.nethernet.handleSignal(new SignalStructure(SignalType.ConnectResponse, signal.connectionId, answer, 0n))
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
