// كل التعامل مع التليجرام هنا
import { TelegramClient, Api } from "telegram";
import { StringSession } from "telegram/sessions";
import bigInt from "big-integer";
import { NativeConnection, NativeSocket, onSocket } from "./mtproxy.js";

window.onSocket = onSocket;

let client;

export async function connect({ apiId, apiHash, session }) {
  client = new TelegramClient(new StringSession(session || ""), apiId, apiHash, {
    connectionRetries: 5,
    useWSS: true,
    floodSleepThreshold: 0, // نحن نعرض الانتظار للمستخدم
    deviceModel: "Miaad",
    ...(window.QasedaNative?.usesMtProxy()
      ? { connection: NativeConnection, networkSocket: NativeSocket }
      : {}),
  });
  client.setLogLevel("error");
  if (!(await client.connect())) throw new Error("CONNECTION_FAILED");
  return client.checkAuthorization();
}

export async function login(ask) {
  await client.start({
    phoneNumber: ask.phone,
    phoneCode: ask.code,
    password: ask.password,
    onError: ask.error,
  });
  return client.session.save();
}

export async function logout() {
  await client.invoke(new Api.auth.LogOut());
  await client.disconnect();
}

const isAdmin = (e) => Boolean(e.creator || e.adminRights);
const canWrite = (e) =>
  isAdmin(e) || !(e.left || e.bannedRights?.sendMessages || e.defaultBannedRights?.sendMessages);

/** المجموعات التي يقدر المستخدم يكتب فيها، سواء كان مشرفاً أو عضواً. */
export async function groups() {
  const dialogs = await client.getDialogs({});
  return dialogs
    .filter((d) => d.isGroup && !d.entity.migratedTo && canWrite(d.entity))
    .map((d) => ({ id: String(d.id), name: d.title, admin: isAdmin(d.entity), peer: d.inputEntity }));
}

export async function scheduled(group) {
  const r = await client.invoke(
    new Api.messages.GetScheduledHistory({ peer: group.peer, hash: bigInt(0) })
  );
  return r.messages
    .map((m) => ({ id: m.id, when: m.date, text: m.message || "[وسائط]" }))
    .sort((a, b) => a.when - b.when);
}

// نص خام بدون تنسيق، حتى تبقى الرسالة كما هي (مثل /my_command_)
export const schedule = (group, { when, text, id }) =>
  client.invoke(new Api.messages.SendMessage({
    peer: group.peer, message: text, scheduleDate: when, randomId: bigInt(id),
  }));

export const remove = (group, ids) =>
  client.invoke(new Api.messages.DeleteScheduledMessages({ peer: group.peer, id: ids }));

/** آخر المحادثات الخاصة، بدون البوتات وحساب التليجرام الرسمي. */
export async function chats() {
  const dialogs = await client.getDialogs({ limit: 100, folder: 0 });
  return dialogs.flatMap((d) => {
    const u = d.entity;
    if (!d.isUser || !u || u.bot || u.self || u.deleted || u.support || String(u.id) === "777000") return [];
    return [{
      id: String(u.id), name: d.title || "بدون اسم", unread: d.unreadCount || 0, last: d.message?.id || 0,
      date: d.message?.date || 0, out: Boolean(d.message?.out), peer: d.inputEntity,
    }];
  });
}

export async function history(chat) {
  const list = await client.getMessages(chat.peer, { limit: 12 });
  return list.map((m) => ({
    id: m.id, out: Boolean(m.out),
    text: m.message || (m.media ? "[أرسل صورة أو صوت أو ملف، ما نكدر نشوفه]" : ""),
  })).filter((m) => m.text).sort((a, b) => a.id - b.id);
}

export const say = (chat, text, id) =>
  client.invoke(new Api.messages.SendMessage({ peer: chat.peer, message: text, randomId: bigInt(id) }));
