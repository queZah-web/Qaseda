export const MIN_MINUTES = 1;
export const MAX_MINUTES = 60;
export const MAX_SCHEDULED = 100; // حد التليجرام في كل محادثة
export const MAX_TOTAL = 500; // حد التطبيق لكل جدول؛ ما زاد عن 100 يُضاف تدريجياً

export const BATCH = 5; // رسائل تُجدول بنفس الوقت

/** جدول جديد: القائمة تتكرر `repeats` مرة، وبين كل رسالة والتي بعدها `minutes` دقيقة. */
export function newJob(group, messages, minutes, repeats, now) {
  if (!Number.isInteger(minutes) || minutes < MIN_MINUTES || minutes > MAX_MINUTES)
    throw new Error("الفاصل لازم يكون من 1 إلى 60 دقيقة");
  return { group, messages, minutes, total: messages.length * repeats, done: 0, last: now, trying: [] };
}

/** وقت الرسالة التالية. إذا توقف التطبيق وفات وقتها، نكمل من الآن بنفس الفاصل. */
function nextTime(job, now) {
  job.last = Math.max(job.last, now) + job.minutes * 60;
  return job.last;
}

/**
 * يحجز الدفعة التالية في job.trying: أولاً ما فشل سابقاً، ثم رسائل جديدة.
 * job.done يعدّ الرسائل المحجوزة، وjob.trying ما لم يتأكد منها.
 */
export function takeBatch(job, free, now) {
  const batch = (job.trying || []).slice(0, free)
    .map((m) => (m.when > now + 30 ? m : { ...m, when: nextTime(job, now) }));
  const later = (job.trying || []).slice(free);
  while (batch.length < Math.min(BATCH, free) && job.done < job.total) {
    batch.push({ text: job.messages[job.done % job.messages.length], when: nextTime(job, now) });
    job.done++;
  }
  job.trying = [...batch, ...later];
  return batch;
}

export const remaining = (job) => job.total - job.done + (job.trying?.length || 0);

/** التليجرام يحذف الفراغ من بداية الرسالة ونهايتها. */
export const sameMessage = (a, b) => a.when === b.when && a.text.trim() === b.text.trim();
