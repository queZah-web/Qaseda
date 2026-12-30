// اتصال المكتبة عن طريق بروكسي MTProto الذي يفتحه غلاف أندرويد.
// الغلاف يتولى التشفير والتمويه؛ هنا فقط تقطيع الرسائل (padded intermediate).
import { Connection, PacketCodec } from "telegram/network/connection/Connection";

const sockets = new Map();
// بداية عشوائية حتى لا تختلط بأحداث اتصالات الصفحة قبل إعادة التحميل
let nextId = Math.floor(Math.random() * 1e9);

/** يستدعيها الغلاف: type هو open أو data أو close. */
export function onSocket(id, type, base64) {
  sockets.get(id)?.event(type, base64);
}

export class NativeSocket {
  constructor() {
    this.buffer = Buffer.alloc(0);
    this.closed = true;
  }

  connect() {
    this.id = nextId++;
    this.closed = false;
    sockets.set(this.id, this);
    return new Promise((resolve, reject) => {
      this.opened = resolve;
      this.failed = reject;
      window.QasedaNative.socketOpen(this.id, this.dcId);
    });
  }

  event(type, base64) {
    if (type === "open") this.opened();
    else if (type === "data")
      this.buffer = Buffer.concat([this.buffer, Buffer.from(base64, "base64")]);
    else {
      this.closed = true;
      sockets.delete(this.id);
      this.failed(new Error("CONNECTION_FAILED"));
    }
    this.wake?.();
  }

  async readExactly(n) {
    while (this.buffer.length < n) {
      if (this.closed) throw new Error("Socket was closed");
      await new Promise((resolve) => { this.wake = resolve; });
    }
    const out = this.buffer.subarray(0, n);
    this.buffer = this.buffer.subarray(n);
    return out;
  }

  write(data) {
    if (this.closed) throw new Error("Socket was closed");
    window.QasedaNative.socketSend(this.id, Buffer.from(data).toString("base64"));
  }

  async close() {
    if (this.closed) return;
    window.QasedaNative.socketClose(this.id);
    this.event("close");
  }
}

/** يحذف الحشو العشوائي (0-15 بايت) من نهاية الرسالة. */
export function unpad(packet) {
  if (packet.length < 20) return packet.subarray(0, 4); // رمز خطأ
  if (packet.readUInt32LE(0) === 0 && packet.readUInt32LE(4) === 0)
    return packet.subarray(0, 20 + packet.readUInt32LE(16)); // غير مشفّرة
  return packet.subarray(0, 24 + ((packet.length - 24) & ~15));
}

class PaddedCodec extends PacketCodec {
  encodePacket(data) {
    const pad = crypto.getRandomValues(new Uint8Array(Math.floor(Math.random() * 16)));
    const head = Buffer.alloc(4);
    head.writeUInt32LE(data.length + pad.length, 0);
    return Buffer.concat([head, data, pad]);
  }

  async readPacket(reader) {
    // البت الأعلى علامة quick ack وليس جزءاً من الطول
    const length = (await reader.readExactly(4)).readUInt32LE(0) & 0x7fffffff;
    return unpad(await reader.readExactly(length));
  }
}

export class NativeConnection extends Connection {
  constructor(params) {
    super(params);
    this.PacketCodecClass = PaddedCodec;
    this.socket.dcId = params.dcId;
  }
}
