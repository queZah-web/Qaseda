export const MIN_MINUTES = 1;
export const MAX_MINUTES = 60;
export const MAX_SCHEDULED = 100; // حد التليجرام في كل محادثة

export const parseLines = (text) =>
  text.split("\n").map((s) => s.trim()).filter(Boolean);

/** قائمة {when: ثواني يونكس, text}، وبين كل رسالة والتي بعدها `minutes` دقيقة. */
export function buildPlan(messages, minutes, repeats, now) {
  if (!Number.isInteger(minutes) || minutes < MIN_MINUTES || minutes > MAX_MINUTES)
    throw new Error("الفاصل لازم يكون من 1 إلى 60 دقيقة");
  return Array.from({ length: messages.length * repeats }, (_, i) => ({
    when: now + minutes * 60 * (i + 1),
    text: messages[i % messages.length],
  }));
}
