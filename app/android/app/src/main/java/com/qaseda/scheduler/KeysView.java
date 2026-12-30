package com.qaseda.scheduler;

import android.app.Activity;
import android.net.Uri;
import android.view.Gravity;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;

/** يفتح my.telegram.org الرسمي، وبعد دخول المستخدم يقرأ api_id و api_hash. */
class KeysView extends LinearLayout {
    interface Listener {
        void onKeys(long apiId, String apiHash);

        void onCancel();
    }

    private static final String HOST = "my.telegram.org";
    private static final long POLL_MS = 1000;

    private final WebView site;
    private final TextView hint;
    private final Listener listener;
    private final String script;
    private final Runnable poll = this::check;
    private boolean closed;

    KeysView(Activity activity, Listener listener) {
        super(activity);
        this.listener = listener;
        script = readScript(activity);
        setOrientation(VERTICAL);
        setClickable(true);
        setBackgroundColor(0xFF0B6B4F);

        int pad = Math.round(12 * getResources().getDisplayMetrics().density);
        LinearLayout bar = new LinearLayout(activity);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(pad, pad / 2, pad, pad / 2);
        hint = new TextView(activity);
        hint.setTextColor(0xFFFFFFFF);
        hint.setTextSize(15);
        hint.setText(R.string.keys_login);
        bar.addView(hint, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        Button cancel = new Button(activity, null, android.R.attr.borderlessButtonStyle);
        cancel.setText(R.string.cancel);
        cancel.setTextColor(0xFFFFFFFF);
        cancel.setOnClickListener(v -> listener.onCancel());
        bar.addView(cancel, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        addView(bar);

        site = new WebView(activity);
        site.getSettings().setJavaScriptEnabled(true);
        site.getSettings().setDomStorageEnabled(true);
        site.getSettings().setAllowFileAccess(false);
        site.setWebChromeClient(new WebChromeClient());
        site.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !isTelegram(request.getUrl()); // لا نغادر الموقع الرسمي
            }
        });
        addView(site, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        site.loadUrl("https://" + HOST + "/auth?to=apps");
        postDelayed(poll, POLL_MS);
    }

    private static boolean isTelegram(Uri url) {
        return "https".equals(url.getScheme()) && HOST.equals(url.getHost());
    }

    private static String readScript(Activity activity) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                activity.getAssets().open("keys.js"), StandardCharsets.UTF_8))) {
            return r.lines().collect(Collectors.joining("\n"));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void check() {
        if (closed) return;
        String url = site.getUrl();
        if (url == null || !isTelegram(Uri.parse(url))) {
            postDelayed(poll, POLL_MS);
            return;
        }
        site.evaluateJavascript(script, result -> {
            if (closed) return;
            try {
                JSONObject r = new JSONObject(result);
                String state = r.getString("state");
                if (state.equals("done")) {
                    listener.onKeys(r.getLong("apiId"), r.getString("apiHash"));
                    return;
                }
                hint.setText(state.equals("create") ? R.string.keys_create : R.string.keys_login);
            } catch (JSONException ignored) {
                // الصفحة ما زالت تتحمّل
            }
            postDelayed(poll, POLL_MS);
        });
    }

    /** ينهي الجلسة على الموقع؛ التطبيق لا يحتاجها بعد قراءة المفاتيح. */
    void close() {
        closed = true;
        removeCallbacks(poll);
        site.destroy();
        CookieManager.getInstance().removeAllCookies(null);
        WebStorage.getInstance().deleteOrigin("https://" + HOST);
    }
}
