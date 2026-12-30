package com.qaseda.scheduler;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** يعرض الواجهة المرفقة داخل التطبيق. */
public class MainActivity extends Activity {
    // نطاق محجوز من أندرويد للملفات المحلية؛ https ضروري لتشفير المتصفح
    private static final String HOST = "appassets.androidplatform.net";

    private WebView web;
    private FrameLayout root;
    private KeysView keys;
    private SiteView telegram; // Telegram Web، يبقى خلف واجهتنا بعد الدخول
    private ProxyManager proxy;
    private final MtSockets sockets = new MtSockets(this::sendSocketEvent);
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile String shared = "";
    private boolean askedNotifications;
    private boolean restarting;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new BackgroundWebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new Client());
        // آمن: هذا الـ WebView لا يعرض إلا ملفات التطبيق
        web.addJavascriptInterface(new Bridge(), "QasedaNative");

        root = new FrameLayout(this);
        root.addView(web);
        applyColors();
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets i = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()
                                | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        setContentView(root);

        // إعادة إنشاء النشاط تعيد نفس الـ Intent، فلا نعرض المشاركة مرتين
        if (state == null) readShared(getIntent());
        proxy = new ProxyManager(this);
        worker.execute(() -> proxy.restore(() -> runOnUiThread(() -> {
            if (!isDestroyed()) web.loadUrl("https://" + HOST + "/index.html");
        })));
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        applyColors();
    }

    /** ألوان الوضع الفاتح أو الداكن حول الواجهة. */
    private void applyColors() {
        int color = getColor(R.color.bg);
        web.setBackgroundColor(color);
        root.setBackgroundColor(color);
        getWindow().setStatusBarColor(color);
        if (Build.VERSION.SDK_INT < 30) return;
        getWindow().setNavigationBarColor(color);
        int bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        WindowInsetsController controller = getWindow().getDecorView().getWindowInsetsController();
        if (controller != null)
            controller.setSystemBarsAppearance(getResources().getBoolean(R.bool.light) ? bars : 0, bars);
    }

    private boolean readShared(Intent intent) {
        String text = Intent.ACTION_SEND.equals(intent.getAction())
                ? intent.getStringExtra(Intent.EXTRA_TEXT) : null;
        if (text == null) return false;
        shared = text;
        return true;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (!readShared(intent)) return;
        closeKeys();
        if (telegramShown()) cancelTelegram();
        web.evaluateJavascript("window.onShared && onShared()", null);
    }

    private void sendSocketEvent(int id, String type, String base64) {
        runOnUiThread(() -> {
            if (!isDestroyed()) web.evaluateJavascript(
                    "window.onSocket && onSocket(" + id + ",'" + type + "','" + base64 + "')", null);
        });
    }

    private void sendProxyResult(String result) {
        runOnUiThread(() -> {
            if (!isDestroyed()) web.evaluateJavascript("onProxy(" + JSONObject.quote(result) + ")", null);
        });
    }

    /** يعيد فتح الواجهة، والجدول المحفوظ يكمل من مكانه. */
    void restart() {
        if (restarting || isDestroyed()) return;
        restarting = true;
        root.post(this::recreate);
    }

    @Override
    protected void onDestroy() {
        BackgroundService.onTick = null;
        if (!restarting) setBackground(""); // نخلي الخدمة حتى يكمل الجدول بعد الإعادة
        closeKeys();
        if (telegram != null) telegram.close();
        sockets.closeAll();
        worker.execute(proxy::close);
        worker.shutdown();
        web.destroy();
        super.onDestroy();
    }

    @Override
    @SuppressWarnings({"deprecation", "MissingSuperCall"})
    public void onBackPressed() {
        if (keys != null) closeKeys();
        else if (telegramShown()) cancelTelegram();
        else web.evaluateJavascript("Boolean(window.onBack && onBack())", closed -> {
            // لا نغلق التطبيق، حتى لا تتوقف الجدولة
            if (!"true".equals(closed) && !isDestroyed()) moveTaskToBack(true);
        });
    }

    private void closeKeys() {
        if (keys == null) return;
        root.removeView(keys);
        keys.close();
        keys = null;
    }

    void openVpnSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_VPN_SETTINGS));
        } catch (ActivityNotFoundException e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    private boolean telegramShown() {
        return telegram != null && root.indexOfChild(telegram) > root.indexOfChild(web);
    }

    private void hideTelegram() {
        // خلف الواجهة لا مخفي، حتى يستمر الموقع بالعمل
        if (telegramShown()) web.bringToFront();
    }

    private void cancelTelegram() {
        hideTelegram();
        web.evaluateJavascript("onSiteCancel()", null);
    }

    /** نص فارغ يوقف العمل بالخلفية. */
    private void setBackground(String text) {
        Intent service = new Intent(this, BackgroundService.class);
        BackgroundWebView.keepRunning = !text.isEmpty();
        if (text.isEmpty()) {
            stopService(service);
            return;
        }
        BackgroundService.onTick = () -> web.evaluateJavascript("window.onTick && onTick()", null);
        if (Build.VERSION.SDK_INT >= 33 && !askedNotifications
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            askedNotifications = true;
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 0);
        }
        try {
            startForegroundService(service.putExtra(BackgroundService.EXTRA_TEXT, text));
        } catch (IllegalStateException e) {
            // أندرويد يمنع البدء من الخلفية؛ يبدأ عند الرجوع للتطبيق
        }
    }

    private class Bridge {
        @JavascriptInterface
        public void background(String text) {
            runOnUiThread(() -> {
                if (!isDestroyed()) setBackground(text);
            });
        }

        /** يحمّل Telegram Web خلف الواجهة، أو يعيد تحميله إذا فشل. */
        @JavascriptInterface
        public void siteOpen() {
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (telegram == null) {
                    telegram = new SiteView(MainActivity.this, "https://web.telegram.org/k/",
                            R.string.web_login, proxy.mtProto() != null
                                    ? R.string.site_offline_mtproto : R.string.site_offline,
                            MainActivity.this::cancelTelegram);
                    root.addView(telegram, 0);
                } else if (telegram.failed()) {
                    telegram.open();
                }
            });
        }

        @JavascriptInterface
        public void siteReload() {
            runOnUiThread(() -> {
                if (telegram != null) telegram.open();
            });
        }

        @JavascriptInterface
        public void siteShow() {
            runOnUiThread(() -> {
                if (telegram != null) telegram.bringToFront();
            });
        }

        @JavascriptInterface
        public void siteHide() {
            runOnUiThread(MainActivity.this::hideTelegram);
        }

        /** ينفّذ كوداً من تطبيقنا داخل Telegram Web ويرجع النتيجة إلى onSite. */
        @JavascriptInterface
        public void siteEval(int id, String code) {
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (telegram == null || !telegram.ready()) {
                    web.evaluateJavascript("onSite(" + id + ",null)", null);
                    return;
                }
                telegram.site.evaluateJavascript(code, result -> {
                    if (!isDestroyed()) web.evaluateJavascript("onSite(" + id + "," + result + ")", null);
                });
            });
        }

        @JavascriptInterface
        public boolean usesMtProxy() {
            return proxy.mtProto() != null;
        }

        @JavascriptInterface
        public void socketOpen(int id, int dc) {
            ProxyConfig c = proxy.mtProto();
            if (c == null) sendSocketEvent(id, "close", "");
            else sockets.open(id, dc, c);
        }

        @JavascriptInterface
        public void socketSend(int id, String base64) {
            sockets.send(id, base64);
        }

        @JavascriptInterface
        public void socketClose(int id) {
            sockets.close(id);
        }

        @JavascriptInterface
        public String proxyLabel() {
            return proxy.label();
        }

        @JavascriptInterface
        public void setProxy(String text, boolean http) {
            worker.execute(() -> proxy.set(text, http, MainActivity.this::sendProxyResult));
        }

        @JavascriptInterface
        public void clearProxy() {
            worker.execute(() -> proxy.clear(() -> sendProxyResult("off")));
        }

        /** النص المشارَك من تطبيق آخر؛ يُعرض للمستخدم ولا يُطبّق وحده. */
        @JavascriptInterface
        public String takeShared() {
            String text = shared;
            shared = "";
            return text;
        }

        @JavascriptInterface
        public void openVpnSettings() {
            runOnUiThread(MainActivity.this::openVpnSettings);
        }

        @JavascriptInterface
        public void fetchKeys() {
            runOnUiThread(() -> {
                if (keys != null || isDestroyed()) return;
                keys = new KeysView(MainActivity.this, proxy.mtProto() != null,
                        MainActivity.this::closeKeys, (apiId, apiHash) -> {
                    closeKeys();
                    web.evaluateJavascript(
                            "onKeys(" + apiId + "," + JSONObject.quote(apiHash) + ")", null);
                });
                root.addView(keys);
            });
        }
    }

    private class Client extends WebViewClient {
        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            return BackgroundWebView.onGone(view);
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            sockets.closeAll(); // اتصالات الصفحة السابقة
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri url = request.getUrl();
            if (!HOST.equals(url.getHost())) return null;
            String name = url.getLastPathSegment();
            if (name == null) name = "";
            String type = name.endsWith(".js") ? "text/javascript"
                    : name.endsWith(".css") ? "text/css" : "text/html";
            try {
                return new WebResourceResponse(type, "utf-8", getAssets().open(name));
            } catch (IOException e) {
                return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, null);
            }
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (HOST.equals(request.getUrl().getHost())) return false;
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, request.getUrl()));
            } catch (ActivityNotFoundException ignored) {
                // لا يوجد متصفح
            }
            return true;
        }
    }
}
