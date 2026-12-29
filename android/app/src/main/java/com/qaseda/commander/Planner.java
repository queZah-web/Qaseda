package com.qaseda.commander;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.RenderProcessGoneDetail;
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
    private volatile CompletableFuture<Boolean> ready; private volatile CompletableFuture<String> waiting;

    Planner(Context c) { ctx = c; open(); }
    @SuppressLint("SetJavaScriptEnabled")
    private void open() {
        ready = new CompletableFuture<>(); final CompletableFuture<Boolean> mine = ready;
        web = new WebView(ctx);
        web.getSettings().setJavaScriptEnabled(true);
        web.setWebViewClient(new WebViewClient() { 
            @Override public void onPageFinished(WebView v, String u) { mine.complete(true); }
            // النظام قد يقتل محرك الويب عند ضيق الذاكرة. بدون هذا يسقط التطبيق كله
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                IllegalStateException e = new IllegalStateException("webview"); mine.completeExceptionally(e); CompletableFuture<String> w = waiting; if (w != null) w.completeExceptionally(e);
                v.destroy(); if (web == v) web = null; return true;
            }
        });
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
        try { return once(input); } catch (java.util.concurrent.ExecutionException e) { return once(input); }
    }
    private JSONObject once(JSONObject input) throws Exception {
        CompletableFuture<Boolean> up = new CompletableFuture<>(); ui.post(() -> { if (web == null) open(); up.complete(true); }); up.get(20, TimeUnit.SECONDS);
        ready.get(20, TimeUnit.SECONDS);
        CompletableFuture<String> r = new CompletableFuture<>(); waiting = r;
        ui.post(() -> { if (web != null) web.evaluateJavascript("JSON.stringify(Bridge.planAttack(" + input + "))", r::complete); });
        Object s = new JSONTokener(r.get(90, TimeUnit.SECONDS)).nextValue();
        if (!(s instanceof String)) throw new IllegalStateException("planner");
        return new JSONObject((String) s);
    }
    void close() { if (web != null) { web.destroy(); web = null; } }
}
