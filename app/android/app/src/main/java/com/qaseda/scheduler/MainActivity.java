package com.qaseda.scheduler;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONObject;

import java.io.IOException;

/** يعرض الواجهة المرفقة داخل التطبيق. */
public class MainActivity extends Activity {
    // نطاق محجوز من أندرويد للملفات المحلية؛ https ضروري لتشفير المتصفح
    private static final String HOST = "appassets.androidplatform.net";

    private WebView web;
    private FrameLayout root;
    private KeysView keys;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // الجدولة تتوقف إذا انطفت الشاشة في منتصفها
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new Client());
        // آمن: هذا الـ WebView لا يعرض إلا ملفات التطبيق
        web.addJavascriptInterface(new Bridge(), "QasedaNative");

        root = new FrameLayout(this);
        root.addView(web);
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
        web.loadUrl("https://" + HOST + "/index.html");
    }

    @Override
    protected void onDestroy() {
        closeKeys();
        web.destroy();
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (keys != null) closeKeys();
        else super.onBackPressed();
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

    private class Bridge {
        @JavascriptInterface
        public void openVpnSettings() {
            runOnUiThread(MainActivity.this::openVpnSettings);
        }

        @JavascriptInterface
        public void fetchKeys() {
            runOnUiThread(() -> {
                if (keys != null || isDestroyed()) return;
                keys = new KeysView(MainActivity.this, new KeysView.Listener() {
                    @Override
                    public void onKeys(long apiId, String apiHash) {
                        closeKeys();
                        web.evaluateJavascript(
                                "onKeys(" + apiId + "," + JSONObject.quote(apiHash) + ")", null);
                    }

                    @Override
                    public void onCancel() {
                        closeKeys();
                    }
                });
                root.addView(keys);
            });
        }
    }

    private class Client extends WebViewClient {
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
