package com.qaseda.bot;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONException;
import org.json.JSONObject;

/** Shows the interface in assets/ui, which talks to the bot through Bridge. */
public final class MainActivity extends Activity {
    private WebView web;
    private Engine engine;
    private Settings settings;

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        engine = Engine.get(this);
        settings = new Settings(this);

        web = new WebView(this);
        web.setBackgroundColor(getColor(R.color.night));
        web.setOverScrollMode(WebView.OVER_SCROLL_NEVER);
        web.getSettings().setJavaScriptEnabled(true);
        // The layout follows the system font size only as far as it still fits.
        web.getSettings().setTextZoom(Math.min(130, web.getSettings().getTextZoom()));
        web.addJavascriptInterface(new Bridge(), "App");
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return true; // the bundled page is the only one ever shown
            }
        });

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.night));
        root.addView(web);
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets space = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(space.left, space.top, space.right, space.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        web.loadUrl("file:///android_asset/ui/index.html");
    }

    @Override protected void onStart() {
        super.onStart();
        engine.setScreen(event -> refresh());
        refresh();
    }

    @Override protected void onStop() {
        engine.setScreen(null);
        super.onStop();
    }

    @Override protected void onDestroy() {
        web.destroy();
        super.onDestroy();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) refresh(); // back from the battery dialog
    }

    private void refresh() {
        web.evaluateJavascript("window.render && render(" + snapshot() + ")", null);
    }

    private JSONObject snapshot() {
        try {
            PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
            return engine.snapshot()
                    .put("form", settings.form())
                    .put("unrestricted", power.isIgnoringBatteryOptimizations(getPackageName()));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Called from the page, on a background thread. */
    private final class Bridge {
        @JavascriptInterface public void ready() { runOnUiThread(MainActivity.this::refresh); }

        @JavascriptInterface public void save(String form) { settings.saveForm(form); }

        @JavascriptInterface public void start() {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
                }
                BotService.start(MainActivity.this);
            });
        }

        @JavascriptInterface public void stop() { runOnUiThread(() -> BotService.stop(MainActivity.this)); }

        @SuppressLint("BatteryLife")
        @JavascriptInterface public void allowBackground() {
            open(new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        }

        @JavascriptInterface public void signIn(String url, String code) {
            if (!url.startsWith("https://")) return;
            runOnUiThread(() -> getSystemService(ClipboardManager.class)
                    .setPrimaryClip(ClipData.newPlainText("code", code)));
            // Microsoft's page fills in the code by itself when the link carries it.
            open(new Intent(Intent.ACTION_VIEW, Uri.parse(url).buildUpon().appendQueryParameter("otc", code).build()));
        }

        private void open(Intent intent) {
            runOnUiThread(() -> {
                try {
                    startActivity(intent);
                } catch (ActivityNotFoundException e) {
                    android.widget.Toast.makeText(MainActivity.this, R.string.cannot_open,
                            android.widget.Toast.LENGTH_LONG).show();
                }
            });
        }
    }
}
