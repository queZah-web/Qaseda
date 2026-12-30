let items = [];
let next = 1;
export const connect = async ({ session }) => {
  if (localStorage.getItem("offline")) throw new Error("CONNECTION_FAILED");
  return Boolean(session);
};
export async function login(ask) {
  await ask.phone();
  while ((await ask.code()) !== "12345") ask.error({ errorMessage: "PHONE_CODE_INVALID" });
  await ask.password();
  return "fake-session";
}
export const logout = async () => {};
export const groups = async () => [{ id: "2", name: "مجموعة ثانية", admin: false }, { id: "1", name: "مجموعتي", admin: true }];
export const scheduled = async (g) => items.filter((m) => m.g === g.id);
export const schedule = async (g, m) => { items.push({ ...m, id: next++, g: g.id }); };
export const remove = async (g, ids) => { items = items.filter((m) => !ids.includes(m.id)); };
