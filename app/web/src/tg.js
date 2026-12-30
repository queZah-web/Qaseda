// كل التعامل مع التليجرام هنا
import { TelegramClient, Api } from "telegram";
import { StringSession } from "telegram/sessions";
import bigInt from "big-integer";

let client;

export async function connect({ apiId, apiHash, session }) {
  client = new TelegramClient(new StringSession(session || ""), apiId, apiHash, {
    connectionRetries: 5,
    useWSS: true,
    deviceModel: "Qaseda",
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

/** المجموعات التي المستخدم مالكها أو مشرف فيها. */
export async function groups() {
  const dialogs = await client.getDialogs({});
  return dialogs
    .filter((d) => d.isGroup && !d.entity.migratedTo && (d.entity.creator || d.entity.adminRights))
    .map((d) => ({ id: String(d.id), name: d.title, peer: d.inputEntity }));
}

export async function scheduled(group) {
  const r = await client.invoke(
    new Api.messages.GetScheduledHistory({ peer: group.peer, hash: bigInt(0) })
  );
  return r.messages
    .map((m) => ({ id: m.id, when: m.date, text: m.message || "[وسائط]" }))
    .sort((a, b) => a.when - b.when);
}

export const schedule = (group, { when, text }) =>
  // parseMode: false حتى تبقى الأوامر كما هي (مثل /my_command_)
  client.sendMessage(group.peer, { message: text, schedule: when, parseMode: false });

export const remove = (group, ids) =>
  client.invoke(new Api.messages.DeleteScheduledMessages({ peer: group.peer, id: ids }));
