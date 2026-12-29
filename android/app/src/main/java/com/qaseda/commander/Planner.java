package com.qaseda.commander;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;
import org.json.JSONTokener;

/** يشغّل engine.js داخل WebView مخفي. لا يفتح أي صفحة من الإنترنت. */
final class Planner {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Context ctx; private WebView web;
    private final CompletableFuture<Boolean> ready = new CompletableFuture<>();

    @SuppressLint("SetJavaScriptEnabled")
    Planner(Context c) {
        ctx = c;
        web = new WebView(c);
        web.getSettings().setJavaScriptEnabled(true);
        web.setWebViewClient(new WebViewClient() { @Override public void onPageFinished(WebView v, String u) { ready.complete(true); } });
        web.loadDataWithBaseURL(null, "<script>" + asset("engine.js") + "</script><script>" + asset("bridge.js") + "</script>", "text/html", "utf-8", null);
    }
    private String asset(String n) {
        try (InputStream i = ctx.getAssets().open(n)) {
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(); byte[] b = new byte[8192];
            for (int k; (k = i.read(b)) > 0; ) o.write(b, 0, k);
            return new String(o.toByteArray(), StandardCharsets.UTF_8);
        }
        catch (java.io.IOException e) { throw new IllegalStateException(e); }
    }
    /** يُستدعى من خيط العمل فقط. */
    JSONObject plan(JSONObject input) throws Exception {
        ready.get(20, TimeUnit.SECONDS);
        CompletableFuture<String> r = new CompletableFuture<>();
        ui.post(() -> { if (web != null) web.evaluateJavascript("JSON.stringify(Bridge.planAttack(" + input + "))", r::complete); });
        Object s = new JSONTokener(r.get(90, TimeUnit.SECONDS)).nextValue();
        if (!(s instanceof String)) throw new IllegalStateException("planner");
        return new JSONObject((String) s);
    }
    void close() { if (web != null) { web.destroy(); web = null; } }
}
