export const MIN_MINUTES = 1;
export const MAX_MINUTES = 60;
export const MAX_SCHEDULED = 100; // حد التليجرام في كل محادثة
export const MAX_TOTAL = 500; // حد التطبيق لكل جدول؛ ما زاد عن 100 يُضاف تدريجياً

export const parseLines = (text) =>
  text.split("\n").map((s) => s.trim()).filter(Boolean);

/** جدول جديد: القائمة تتكرر `repeats` مرة، وبين كل رسالة والتي بعدها `minutes` دقيقة. */
export function newJob(group, messages, minutes, repeats, now) {
  if (!Number.isInteger(minutes) || minutes < MIN_MINUTES || minutes > MAX_MINUTES)
    throw new Error("الفاصل لازم يكون من 1 إلى 60 دقيقة");
  return { group, messages, minutes, total: messages.length * repeats, done: 0, last: now };
}

/** الرسالة التالية. إذا توقف التطبيق وفات وقتها، نكمل من الآن بنفس الفاصل. */
export const nextItem = (job, now) => ({
  when: Math.max(job.last, now) + job.minutes * 60,
  text: job.messages[job.done % job.messages.length],
});
