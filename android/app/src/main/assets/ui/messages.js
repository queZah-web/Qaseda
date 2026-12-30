'use strict'
// Everything the bot reports, in words a player understands.
const REASONS = [
  [/unverified_username|notAuthenticated|not authenticated|online.?mode|xbox/i, 'السيرفر أصلي ويحتاج حساب مايكروسوفت. أوقف البوت وغيّر «حساب البوت».'],
  [/refused the bot's account/i, 'السيرفر رفض حساب البوت. إذا البوت بدون حساب، غيّر «حساب البوت» إلى مايكروسوفت.'],
  [/could not open the NetherNet.*?port ([\d, ]+)/i, 'السيرفر رد، بس ماكو جواب على بورت اللعبة (UDP $1). تأكد إنه مفتوح بالسيرفر.'],
  [/NetherNet connection was opened but not completed/i, 'وصلنا لبورت اللعبة، بس السيرفر ما كمّل الاتصال.'],
  [/refused to connect/i, 'السيرفر رفض الاتصال.'],
  [/duplicate_login|loggedinOtherLocation|logged in from another/i, 'أحد دخل بنفس الاسم أو الحساب.'],
  [/whitelist|white-list|notAllowed/i, 'السيرفر عليه whitelist. ضيف اسم البوت للقائمة.'],
  [/ban(ned)?\b/i, 'البوت محظور من هالسيرفر.'],
  [/server_full|serverfull|server is full/i, 'السيرفر ممتلئ.'],
  [/idling|idle/i, 'انطرد بسبب الخمول. قلّل وقت الحركة من الإعدادات الإضافية.'],
  [/outdated|unsupported|not supported|incompatible|version_mismatch|failed_(client|spawn)/i, 'إصدار السيرفر ما يناسب البوت.'],
  [/ENOTFOUND|EAI_AGAIN|ENODATA/, 'ما لكينا هالعنوان. تأكد من العنوان ومن النت.'],
  [/ECONNREFUSED|connection refused/i, 'السيرفر مطفي، أو البورت غلط.'],
  [/ENETUNREACH|EHOSTUNREACH|ENETDOWN/, 'ماكو اتصال بالنت.'],
  [/not answering|timed out|timeout|ETIMEDOUT|no answer/i, 'السيرفر ما يرد. تأكد إنه شغال وإن العنوان والبورت صحيحين.'],
  [/ECONNRESET|socketClosed|connection closed|closed by server|EPIPE/i, 'السيرفر سد الاتصال.']
]

function explain (reason) {
  const known = REASONS.find(([pattern]) => pattern.test(reason))
  return known ? known[1].replace('$1', reason.match(known[0])[1]) : reason
}

// Each entry: [colour, title, optional detail]
const EVENTS = {
  connecting: () => ['wait', 'يحاول يتصل بالسيرفر'],
  version: (e) => ['', `إصدار السيرفر ${e.version}`],
  online: () => ['good', 'دخل السيرفر'],
  signin: () => ['wait', 'ينتظر تسجيل دخول مايكروسوفت'],
  login: (e) => ['good', e.command === 'register' ? 'سجّل بالسيرفر' : 'سوى تسجيل دخول بالسيرفر'],
  died: () => ['bad', 'البوت مات ورجع عاش'],
  kicked: (e) => ['bad', 'السيرفر طرد البوت', explain(e.reason)],
  offline: (e) => ['bad', 'انقطع الاتصال', explain(e.reason || '')],
  stopped: () => ['', 'توقف البوت'],
  note: () => null,
  invalid: () => ['bad', 'أكو معلومة غلط بالإعدادات']
}
