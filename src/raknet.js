'use strict'
// Client side of RakNet in plain JavaScript, exposing the same interface as
// the raknet-native package. Used where that package has no prebuilt binary
// (Android, Apple Silicon).
const dgram = require('dgram')
const dns = require('dns')
const { randomBytes } = require('crypto')
const { EventEmitter } = require('events')

const MAGIC = Buffer.from('00ffff00fefefefefdfdfdfd12345678', 'hex')
const UDP_OVERHEAD = 28
const DATAGRAM_HEADER = 4
const FRAME_HEADER = 23 // largest possible: reliable, ordered and split
const MTU_SIZES = [1492, 1492, 1200, 1200, 576, 576]
const HANDSHAKE_RETRY_MS = 700
const TICK_MS = 10
const RESEND_MS = 600
const MAX_IN_FLIGHT = 256
const PING_EVERY_MS = 2000
const TIMEOUT_MS = 15_000

const PacketPriority = { IMMEDIATE_PRIORITY: 0, HIGH_PRIORITY: 1, MEDIUM_PRIORITY: 2, LOW_PRIORITY: 3 }
const PacketReliability = { UNRELIABLE: 0, UNRELIABLE_SEQUENCED: 1, RELIABLE: 2, RELIABLE_ORDERED: 3, RELIABLE_SEQUENCED: 4 }

const isReliable = (r) => r === 2 || r === 3 || r === 4 || r === 6 || r === 7
const isSequenced = (r) => r === 1 || r === 4
const isOrdered = (r) => r === 3 || r === 7

const u8 = (n) => Buffer.from([n])
const u16 = (n) => { const b = Buffer.alloc(2); b.writeUInt16BE(n); return b }
const u24 = (n) => { const b = Buffer.alloc(3); b.writeUIntLE(n & 0xffffff, 0, 3); return b }
const u32 = (n) => { const b = Buffer.alloc(4); b.writeUInt32BE(n); return b }
const i64 = (n) => { const b = Buffer.alloc(8); b.writeBigInt64BE(BigInt(n)); return b }

function encodeAddress (ip, port) {
  if (!ip.includes(':')) {
    return Buffer.concat([u8(4), Buffer.from(ip.split('.').map((x) => ~Number(x) & 0xff)), u16(port)])
  }
  const [head, tail = ''] = ip.split('%')[0].split('::')
  const left = head ? head.split(':') : []
  const right = tail ? tail.split(':') : []
  const groups = [...left, ...Array(8 - left.length - right.length).fill('0'), ...right]
  const family = Buffer.alloc(2)
  family.writeUInt16LE(23)
  return Buffer.concat([u8(6), family, u16(port), u32(0), ...groups.map((g) => u16(parseInt(g, 16))), u32(0)])
}
const addressSize = (buf, at) => (buf[at] === 6 ? 29 : 7)

class Client extends EventEmitter {
  constructor (host, port, options = {}) {
    super()
    this.host = host
    this.port = port
    this.protocol = options.protocolVersion || 11
    this.guid = randomBytes(8).readBigInt64BE()
    this.started = Date.now()
    this.state = 'idle' // idle, request1, request2, login, connected, closed
    this.socket = null
    this.opening = null
    this.mtu = MTU_SIZES[0]
    this.lastReceived = Date.now()
    this.lastPing = 0

    this.outQueue = [] // frames waiting to be sent
    this.inFlight = new Map() // datagram number -> { frames, at }
    this.datagramOut = 0
    this.reliableOut = 0
    this.orderOut = new Map()
    this.splitOut = 0

    this.nextDatagramIn = 0
    this.acks = []
    this.nacks = []
    this.reliableSeen = new Set()
    this.reliableFloor = 0 // every index below this has been received
    this.orderIn = new Map() // channel -> { next, waiting }
    this.splitsIn = new Map()
  }

  // --- public interface -------------------------------------------------

  ping () {
    this._open().then(() => {
      this._raw(Buffer.concat([u8(0x01), i64(Date.now()), MAGIC, i64(this.guid)]))
    }).catch(() => {}) // the caller has its own ping timeout
  }

  connect () {
    this._open().then(() => {
      if (this.state !== 'idle') return
      this.state = 'request1'
      this.attempt = 0
      this._handshake()
    }).catch((err) => this._fail(err.code || err.message))
  }

  send (buffer, _priority, reliability = PacketReliability.RELIABLE_ORDERED, channel = 0) {
    if (this.state === 'closed') return
    this._queue(Buffer.from(buffer), reliability, channel)
    this._flush()
  }

  close () {
    if (this.state === 'closed') return
    if (this.state === 'connected') {
      this._queue(u8(0x15), PacketReliability.RELIABLE_ORDERED, 0)
      this._flush()
    }
    this._shutdown()
  }

  // --- socket and handshake ---------------------------------------------

  _open () {
    this.opening ??= dns.promises.lookup(this.host, { all: true }).then((found) => {
      if (this.state === 'closed') return
      const target = found.find((a) => a.family === 4) || found[0]
      this.ip = target.address
      this.socket = dgram.createSocket(target.family === 6 ? 'udp6' : 'udp4')
      this.socket.on('error', (err) => this._fail(err.code || err.message))
      this.socket.on('message', (msg) => {
        try {
          this._receive(msg)
        } catch { /* truncated or foreign datagram */ }
      })
    })
    return this.opening
  }

  _raw (buffer) {
    this.socket?.send(buffer, this.port, this.ip, () => {})
  }

  _handshake () {
    if (this.state !== 'request1' && this.state !== 'request2') return
    if (this.attempt >= MTU_SIZES.length) return this._fail('no answer')
    if (this.state === 'request1') {
      this.mtu = MTU_SIZES[this.attempt]
      const head = Buffer.concat([u8(0x05), MAGIC, u8(this.protocol)])
      this._raw(Buffer.concat([head, Buffer.alloc(this.mtu - UDP_OVERHEAD - head.length)]))
    } else {
      this._raw(this.request2)
    }
    this.attempt++
    clearTimeout(this.handshakeTimer)
    this.handshakeTimer = setTimeout(() => this._handshake(), HANDSHAKE_RETRY_MS)
  }

  _receive (msg) {
    if (this.state === 'closed') return
    this.lastReceived = Date.now()
    const id = msg[0]
    if (id & 0x80) {
      if (this.state !== 'login' && this.state !== 'connected') return
      if (id & 0x40) return this._onAck(msg)
      if (id & 0x20) return this._onNack(msg)
      return this._onDatagram(msg)
    }
    switch (id) {
      case 0x1c: { // pong
        const length = msg.readUInt16BE(33)
        // raknet-native includes the length prefix, which callers split away.
        this.emit('pong', { extra: msg.subarray(33, 35 + length) })
        break
      }
      case 0x06: this._onReply1(msg); break
      case 0x08: this._onReply2(msg); break
      case 0x19: // incompatible protocol: retry with the server's own
        if (this.state !== 'request1') break
        if (msg[1] === this.protocol || (msg[1] !== 10 && msg[1] !== 11)) return this._fail('incompatible RakNet version')
        this.protocol = msg[1]
        this.attempt = 0
        this._handshake()
        break
      case 0x11: case 0x12: case 0x14: case 0x17:
        if (this.state !== 'connected') this._fail(id === 0x14 ? 'server is full' : 'connection refused')
    }
  }

  _onReply1 (msg) {
    if (this.state !== 'request1') return
    const secure = msg[25] === 1
    // Servers with the security option want their cookie echoed back.
    const cookie = secure ? Buffer.concat([msg.subarray(26, 30), u8(0)]) : Buffer.alloc(0)
    this.mtu = Math.min(this.mtu, msg.readUInt16BE(secure ? 30 : 26))
    this.request2 = Buffer.concat([
      u8(0x07), MAGIC, cookie, encodeAddress(this.ip, this.port), u16(this.mtu), i64(this.guid)
    ])
    this.state = 'request2'
    this.attempt = 0
    this._handshake()
  }

  _onReply2 (msg) {
    if (this.state !== 'request2') return
    this.mtu = Math.min(this.mtu, msg.readUInt16BE(25 + addressSize(msg, 25)))
    clearTimeout(this.handshakeTimer)
    this.state = 'login'
    this.ticker = setInterval(() => this._tick(), TICK_MS)
    this._queue(Buffer.concat([u8(0x09), i64(this.guid), i64(this._time()), u8(0)]), PacketReliability.RELIABLE_ORDERED, 0)
  }

  _time () { return Date.now() - this.started }

  // --- sending ----------------------------------------------------------

  _queue (body, reliability, channel) {
    const frame = { reliability, channel }
    if (isOrdered(reliability)) {
      frame.order = this.orderOut.get(channel) || 0
      this.orderOut.set(channel, frame.order + 1)
    }
    const max = this.mtu - UDP_OVERHEAD - DATAGRAM_HEADER - FRAME_HEADER
    if (body.length <= max) {
      this.outQueue.push(this._encodeFrame(frame, body))
      return
    }
    const id = this.splitOut++ & 0xffff
    const count = Math.ceil(body.length / max)
    for (let index = 0; index < count; index++) {
      const part = body.subarray(index * max, (index + 1) * max)
      this.outQueue.push(this._encodeFrame({ ...frame, split: { count, id, index } }, part))
    }
  }

  _encodeFrame ({ reliability, channel, order, split }, body) {
    const parts = [u8((reliability << 5) | (split ? 0x10 : 0)), u16(body.length * 8)]
    if (isReliable(reliability)) parts.push(u24(this.reliableOut++))
    if (isOrdered(reliability)) parts.push(u24(order), u8(channel))
    if (split) parts.push(u32(split.count), u16(split.id), u32(split.index))
    parts.push(body)
    return { data: Buffer.concat(parts), reliable: isReliable(reliability) }
  }

  _flush () {
    const max = this.mtu - UDP_OVERHEAD - DATAGRAM_HEADER
    while (this.outQueue.length && this.inFlight.size < MAX_IN_FLIGHT) {
      const frames = []
      let size = 0
      while (this.outQueue.length && size + this.outQueue[0].data.length <= max) {
        size += this.outQueue[0].data.length
        frames.push(this.outQueue.shift())
      }
      const number = this.datagramOut++
      this._raw(Buffer.concat([u8(0x84), u24(number), ...frames.map((f) => f.data)]))
      const reliable = frames.filter((f) => f.reliable)
      if (reliable.length) this.inFlight.set(number, { frames: reliable, at: Date.now() })
    }
  }

  _tick () {
    const now = Date.now()
    if (now - this.lastReceived > TIMEOUT_MS) return this._fail('timed out')
    if (this.acks.length) this._sendRecords(0xc0, this.acks)
    if (this.nacks.length) this._sendRecords(0xa0, this.nacks)
    this.acks = []
    this.nacks = []
    const lost = []
    for (const [number, sent] of this.inFlight) {
      if (now - sent.at < RESEND_MS) break // insertion order is send order
      lost.push(number)
    }
    this._resend(lost)
    if (this.state === 'connected' && now - this.lastPing > PING_EVERY_MS) {
      this.lastPing = now
      this._queue(Buffer.concat([u8(0x00), i64(this._time())]), PacketReliability.UNRELIABLE, 0)
    }
    this._flush()
  }

  _resend (numbers) {
    const frames = []
    for (const number of numbers) {
      const sent = this.inFlight.get(number)
      if (!sent) continue
      this.inFlight.delete(number)
      frames.push(...sent.frames)
    }
    if (frames.length) this.outQueue = frames.concat(this.outQueue)
  }

  _sendRecords (id, numbers) {
    const sorted = [...new Set(numbers)].sort((a, b) => a - b)
    const ranges = []
    for (const n of sorted) {
      const last = ranges[ranges.length - 1]
      if (last && last[1] === n - 1) last[1] = n
      else ranges.push([n, n])
    }
    for (let i = 0; i < ranges.length; i += 100) {
      const chunk = ranges.slice(i, i + 100)
      this._raw(Buffer.concat([u8(id), u16(chunk.length), ...chunk.map(([start, end]) =>
        start === end ? Buffer.concat([u8(1), u24(start)]) : Buffer.concat([u8(0), u24(start), u24(end)]))]))
    }
  }

  // --- receiving --------------------------------------------------------

  _readRecords (msg) {
    const numbers = []
    const count = msg.readUInt16BE(1)
    let at = 3
    for (let i = 0; i < count; i++) {
      const single = msg[at++] === 1
      const start = msg.readUIntLE(at, 3)
      at += 3
      let end = start
      if (!single) { end = msg.readUIntLE(at, 3); at += 3 }
      for (let n = start; n <= end && n < this.datagramOut; n++) numbers.push(n)
    }
    return numbers
  }

  _onAck (msg) {
    for (const n of this._readRecords(msg)) this.inFlight.delete(n)
    this._flush()
  }

  _onNack (msg) {
    this._resend(this._readRecords(msg))
    this._flush()
  }

  _onDatagram (msg) {
    const number = msg.readUIntLE(1, 3)
    this.acks.push(number)
    if (number >= this.nextDatagramIn) {
      // Bounded, so a bogus number cannot make us list millions of gaps.
      for (let n = Math.max(this.nextDatagramIn, number - 512); n < number; n++) this.nacks.push(n)
      this.nextDatagramIn = number + 1
    }
    let at = DATAGRAM_HEADER
    while (at < msg.length && this.state !== 'closed') at = this._readFrame(msg, at)
  }

  _readFrame (msg, at) {
    const flags = msg[at]
    const reliability = flags >> 5
    const length = Math.ceil(msg.readUInt16BE(at + 1) / 8)
    at += 3
    let reliableIndex = null
    let order = null
    let split = null
    if (isReliable(reliability)) { reliableIndex = msg.readUIntLE(at, 3); at += 3 }
    if (isSequenced(reliability)) at += 3
    if (isSequenced(reliability) || isOrdered(reliability)) {
      order = { index: msg.readUIntLE(at, 3), channel: msg[at + 3] }
      at += 4
    }
    if (flags & 0x10) {
      split = { count: msg.readUInt32BE(at), id: msg.readUInt16BE(at + 4), index: msg.readUInt32BE(at + 6) }
      at += 10
    }
    const end = at + length
    if (end > msg.length) throw new Error('truncated frame')
    if (reliableIndex === null || this._isNew(reliableIndex)) {
      let body = msg.subarray(at, end)
      if (split) body = this._join(split, body)
      if (body) this._inOrder(body, isOrdered(reliability) ? order : null)
    }
    return end
  }

  _isNew (index) {
    if (index < this.reliableFloor || this.reliableSeen.has(index)) return false
    this.reliableSeen.add(index)
    while (this.reliableSeen.delete(this.reliableFloor)) this.reliableFloor++
    return true
  }

  _join ({ count, id, index }, body) {
    let split = this.splitsIn.get(id)
    if (!split) this.splitsIn.set(id, split = { parts: new Map(), count })
    split.parts.set(index, body)
    if (split.parts.size < split.count) return null
    this.splitsIn.delete(id)
    return Buffer.concat(Array.from({ length: count }, (_, i) => split.parts.get(i)))
  }

  _inOrder (body, order) {
    if (!order) return this._onPacket(body)
    let channel = this.orderIn.get(order.channel)
    if (!channel) this.orderIn.set(order.channel, channel = { next: 0, waiting: new Map() })
    if (order.index < channel.next) return
    channel.waiting.set(order.index, body)
    while (channel.waiting.has(channel.next)) {
      const next = channel.waiting.get(channel.next)
      channel.waiting.delete(channel.next++)
      this._onPacket(next)
    }
  }

  _onPacket (body) {
    switch (body[0]) {
      case 0x00: // connected ping
        this._queue(Buffer.concat([u8(0x03), body.subarray(1, 9), i64(this._time())]), PacketReliability.UNRELIABLE, 0)
        break
      case 0x03: break // connected pong
      case 0x10: { // connection accepted
        if (this.state !== 'login') break
        const serverTime = body.subarray(body.length - 8)
        const blank = encodeAddress('0.0.0.0', 0)
        this._queue(Buffer.concat([
          u8(0x13), encodeAddress(this.ip, this.port), ...Array(20).fill(blank), serverTime, i64(this._time())
        ]), PacketReliability.RELIABLE_ORDERED, 0)
        this._flush()
        this.state = 'connected'
        this.emit('connect')
        break
      }
      case 0x15: this._fail('closed by server'); break
      default:
        if (this.state === 'connected') {
          // bedrock-protocol reads the memory behind this array, so it must
          // hold this packet alone rather than be a view into the datagram.
          this.emit('encapsulated', { buffer: new Uint8Array(body), address: `${this.ip}/${this.port}`, guid: 0 })
        }
    }
  }

  // --- teardown ---------------------------------------------------------

  _shutdown () {
    this.state = 'closed'
    clearTimeout(this.handshakeTimer)
    clearInterval(this.ticker)
    const socket = this.socket
    this.socket = null
    if (socket) setTimeout(() => socket.close(), 50) // let the goodbye leave
  }

  _fail (reason) {
    if (this.state === 'closed') return
    this._shutdown()
    this.emit('disconnect', { reason })
  }
}

class Server {
  constructor () { throw new Error('This RakNet implementation is client only') }
}

module.exports = { Client, Server, PacketPriority, PacketReliability }
