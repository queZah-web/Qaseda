// يعمل داخل my.telegram.org بعد دخول المستخدم: يقرأ الرقمين، أو يعبّي نموذج إنشائهما.
(() => {
  // نص الصفحة مع قيم الخانات، بالترتيب
  const pageText = () => {
    const out = [];
    const walk = (node) => {
      if (node.nodeType === Node.TEXT_NODE) out.push(node.data);
      else if (/^(INPUT|TEXTAREA)$/.test(node.nodeName)) out.push(node.value);
      else if (!/^(SCRIPT|STYLE)$/.test(node.nodeName)) node.childNodes.forEach(walk);
    };
    walk(document.body);
    return out.join(" ");
  };
  // الموقع يفعّل زر الإنشاء فقط إذا وصلته أحداث الكتابة
  const type = (el, value) => {
    if (!el || el.value) return;
    Object.getOwnPropertyDescriptor(Object.getPrototypeOf(el), "value").set.call(el, value);
    el.dispatchEvent(new Event("input", { bubbles: true }));
    el.dispatchEvent(new Event("change", { bubbles: true }));
    el.dispatchEvent(new Event("blur"));
  };

  if (location.pathname.startsWith("/apps")) {
    const title = document.querySelector('[name="app_title"]');
    const short = document.querySelector('[name="app_shortname"]');
    const text = pageText();
    const id = /api_id\b[^\d]{0,100}(\d{1,12})\b/i.exec(text);
    const hash = /api_hash\b[\s\S]{0,200}?\b([0-9a-f]{32})\b/i.exec(text);
    if (id && hash) return { state: "done", apiId: Number(id[1]), apiHash: hash[1] };
    if (!title || !short) return { state: "wait" };

    if (!window.qasedaFilled) { // مرة واحدة، حتى يقدر المستخدم يعدّل
      window.qasedaFilled = true;
      type(title, "Qaseda");
      type(short, "qaseda" + Math.floor(1000 + Math.random() * 9000));
      // الموقع يكتب أنه اختياري، لكنه يطلبه أحياناً
      type(document.querySelector('[name="app_url"], input[type="url"]'), "https://example.com");
      type(document.querySelector('[name="app_desc"], textarea'), "Personal message scheduler");
      const android = document.querySelector('[name="app_platform"][value="android"]');
      if (android && !android.checked) android.click();
      const form = title.closest("form") || document;
      form.querySelector('[type="submit"], #app_save_btn')?.scrollIntoView({ block: "center" });
    }
    return { state: "create" }; // المستخدم هو الذي يضغط زر الإنشاء
  }
  // دخل، لكن الموقع عرض الصفحة الرئيسية
  if (document.querySelector('a[href="/apps"], a[href$="my.telegram.org/apps"]'))
    location.href = "/apps";
  return { state: "login" };
})();
