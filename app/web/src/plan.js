export const MIN_MINUTES = 1;
export const MAX_MINUTES = 60;
export const MAX_SCHEDULED = 100; // حد التليجرام في كل محادثة
export const MAX_TOTAL = 500; // حد التطبيق لكل جدول؛ ما زاد عن 100 يُضاف تدريجياً

export const REFILL_AT = 90; // نعبّي من جديد لما ينزل العدد إلى هذا
/** سرعة الجدولة: كم رسالة تُجدول سوا، والراحة بعدها بالملّي ثانية. */
export const PACES = {
  fast: { batch: 5, rest: 0, hint: "الـ 100 بحوالي دقيقة" },
  medium: { batch: 2, rest: 1500, hint: "الـ 100 بحوالي 2 إلى 3 دقايق" },
  calm: { batch: 1, rest: 2500, hint: "الـ 100 بحوالي 5 إلى 6 دقايق، والأأمن لحسابك" },
};
/** الجداول من نسخة 4.0 بدون pace. */
export const paceOf = (job) => PACES[job.pace] || (job.safe ? PACES.medium : PACES.fast);
// تقليل خطر التقييد: إرسال أهدأ
export const SAFE_MINUTES = 5; // أقل فاصل
export const SAFE_GAP = 60; // ثواني بين مجموعة والثانية

/** الفاصل الفعلي مع الحماية: 5 دقايق على الأقل، ويكبر مع عدد المجموعات. */
export const safeMinutes = (minutes, groups) =>
  Math.min(MAX_MINUTES, Math.max(minutes, SAFE_MINUTES, groups));

/**
 * جدول جديد: القائمة تتكرر `repeats` مرة، وبين كل رسالة والتي بعدها `minutes` دقيقة.
 * أول رسالة وقت `start` إذا موجود، وإلا بعد فاصل واحد من `now`.
 */
export function newJob(group, messages, minutes, repeats, now, { start, safe = false, pace = "fast" } = {}) {
  if (!Number.isInteger(minutes) || minutes < MIN_MINUTES || minutes > MAX_MINUTES)
    throw new Error("الفاصل لازم يكون من 1 إلى 60 دقيقة");
  return { group, messages, minutes, total: messages.length * repeats, done: 0,
    last: start ? start - minutes * 60 : now, trying: [], filling: true, safe, pace };
}

/** وقت الرسالة التالية. إذا توقف التطبيق وفات وقتها، نكمل من الآن بنفس الفاصل. */
function nextTime(job, now) {
  const next = job.last + job.minutes * 60;
  job.last = next > now + 30 ? next : now + job.minutes * 60;
  return job.last;
}

/** رقم عشوائي ثابت لكل رسالة، حتى يرفض التليجرام تكرارها إذا أعدنا المحاولة. */
const randomId = () =>
  (crypto.getRandomValues(new BigUint64Array(1))[0] >> 1n).toString();

/**
 * يحجز الدفعة التالية في job.trying: أولاً ما فشل سابقاً، ثم رسائل جديدة.
 * job.done يعدّ الرسائل المحجوزة، وjob.trying ما لم يتأكد منها.
 */
export function takeBatch(job, free, now, size = PACES.fast.batch) {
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
