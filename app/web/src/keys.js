// يعمل داخل my.telegram.org بعد دخول المستخدم: يقرأ الرقمين، أو يعبّي نموذج إنشائهما.
(() => {
  if (location.pathname === "/apps") {
    const text = document.body.innerText;
    const id = /api_id:?\s*(\d+)/.exec(text);
    const hash = /api_hash:?\s*([0-9a-f]{32})\b/i.exec(text);
    if (id && hash) return { state: "done", apiId: Number(id[1]), apiHash: hash[1] };

    const title = document.querySelector('[name="app_title"]');
    const short = document.querySelector('[name="app_shortname"]');
    if (!title || !short) return { state: "wait" };
    if (!title.value && !short.value) {
      title.value = "Qaseda";
      short.value = "qaseda" + Math.floor(1000 + Math.random() * 9000);
      const android = document.querySelector('[name="app_platform"][value="android"]');
      if (android) android.checked = true;
      document.querySelector('#app_create_form [type="submit"], #app_save_btn')
        ?.scrollIntoView({ block: "center" });
    }
    return { state: "create" }; // المستخدم هو الذي يضغط زر الإنشاء
  }
  // دخل، لكن الموقع عرض الصفحة الرئيسية
  if (document.querySelector('a[href="/apps"], a[href$="my.telegram.org/apps"]'))
    location.href = "/apps";
  return { state: "login" };
})();
