export const MIN_MINUTES = 1;
export const MAX_MINUTES = 60;
export const MAX_SCHEDULED = 100; // حد التليجرام في كل محادثة
export const MAX_TOTAL = 500; // حد التطبيق لكل جدول؛ ما زاد عن 100 يُضاف تدريجياً

export const REFILL_AT = 90; // نعبّي من جديد لما ينزل العدد إلى هذا
export const BATCH = 5; // رسائل تُجدول بنفس الوقت

/** جدول جديد: القائمة تتكرر `repeats` مرة، وبين كل رسالة والتي بعدها `minutes` دقيقة. */
export function newJob(group, messages, minutes, repeats, now) {
  if (!Number.isInteger(minutes) || minutes < MIN_MINUTES || minutes > MAX_MINUTES)
    throw new Error("الفاصل لازم يكون من 1 إلى 60 دقيقة");
  return { group, messages, minutes, total: messages.length * repeats, done: 0, last: now, trying: [], filling: true };
}

/** وقت الرسالة التالية. إذا توقف التطبيق وفات وقتها، نكمل من الآن بنفس الفاصل. */
function nextTime(job, now) {
  job.last = Math.max(job.last, now) + job.minutes * 60;
  return job.last;
}

/** رقم عشوائي ثابت لكل رسالة، حتى يرفض التليجرام تكرارها إذا أعدنا المحاولة. */
const randomId = () =>
  (crypto.getRandomValues(new BigUint64Array(1))[0] >> 1n).toString();

/**
 * يحجز الدفعة التالية في job.trying: أولاً ما فشل سابقاً، ثم رسائل جديدة.
 * job.done يعدّ الرسائل المحجوزة، وjob.trying ما لم يتأكد منها.
 */
export function takeBatch(job, free, now, size = BATCH) {
  const room = Math.min(size, free);
  const batch = (job.trying || []).slice(0, room)
    .map((m) => (m.when > now + 30 ? m : { ...m, when: nextTime(job, now) }));
  const later = (job.trying || []).slice(room);
  while (batch.length < room && job.done < job.total) {
    batch.push({ text: job.messages[job.done % job.messages.length], when: nextTime(job, now), id: randomId() });
    job.done++;
  }
  job.trying = [...batch, ...later];
  return batch;
}

export const remaining = (job) => job.total - job.done + (job.trying?.length || 0);

/** التليجرام يحذف الفراغ من بداية الرسالة ونهايتها. */
export const sameMessage = (a, b) => a.when === b.when && a.text.trim() === b.text.trim();
