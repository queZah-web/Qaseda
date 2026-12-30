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
    deviceModel: "Qaseda",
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
