package com.qaseda.scheduler;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.webkit.ProxyController;
import androidx.webkit.WebViewFeature;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;

/** يحفظ البروكسي ويطبّقه على كل صفحات التطبيق. الدوال تُستدعى خارج خيط الواجهة. */
final class ProxyManager {
    private static final int TEST_MS = 20_000;

    private final SharedPreferences prefs;
    private ProxyRelay relay;

    ProxyManager(Context context) {
        prefs = context.getSharedPreferences("proxy", Context.MODE_PRIVATE);
    }

    private ProxyConfig saved() {
        String text = prefs.getString("text", "");
        if (text.isEmpty()) return null;
        try {
            return ProxyConfig.parse(text, prefs.getBoolean("http", false));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    String label() {
        ProxyConfig c = saved();
        return c == null ? "" : c.label();
    }

    /** البروكسي الحالي إذا كان MTProto، وإلا null. */
    ProxyConfig mtProto() {
        ProxyConfig c = saved();
        return c != null && c.isMtProto() ? c : null;
    }

    /** عند فتح التطبيق. */
    synchronized void restore(Runnable done) {
        ProxyConfig c = saved();
        if (c == null || c.isMtProto() || !supported()) {
            done.run();
            return;
        }
        try {
            use(new ProxyRelay(c), done);
        } catch (IOException e) {
            done.run();
        }
    }

    /** يفحص البروكسي، ولا يحفظه إلا إذا وصل للتليجرام فعلاً. */
    synchronized void set(String text, boolean http, java.util.function.Consumer<String> result) {
        ProxyConfig parsed;
        try {
            parsed = ProxyConfig.parse(text, http);
        } catch (IllegalArgumentException e) {
            result.accept("invalid");
            return;
        }
        if (parsed.isMtProto()) {
            if (!MtProxy.reachesTelegram(parsed)) {
                result.accept("dead");
                return;
            }
            save(text, http);
            stopRelay(() -> result.accept("ok")); // الصفحة تفتح اتصالاتها عبر MtSockets
            return;
        }
        if (!supported()) {
            result.accept("unsupported");
            return;
        }
        ProxyRelay candidate;
        try {
            candidate = new ProxyRelay(parsed);
        } catch (IOException e) {
            result.accept("dead");
            return;
        }
        if (!reachesTelegram(candidate)) {
            closeQuietly(candidate);
            result.accept("dead");
            return;
        }
        save(text, http);
        use(candidate, () -> result.accept("ok"));
    }

    synchronized void clear(Runnable done) {
        prefs.edit().clear().apply();
        stopRelay(done);
    }

    private void save(String text, boolean http) {
        prefs.edit().putString("text", text).putBoolean("http", http).apply();
    }

    private void stopRelay(Runnable done) {
        if (!supported()) {
            done.run();
            return;
        }
        ProxyRelay old = relay;
        relay = null;
        ProxyController.getInstance().clearProxyOverride(Runnable::run, () -> {
            closeQuietly(old);
            done.run();
        });
    }

    synchronized void close() {
        closeQuietly(relay);
        relay = null;
    }

    private void use(ProxyRelay next, Runnable done) {
        ProxyRelay old = relay;
        relay = next;
        androidx.webkit.ProxyConfig config = new androidx.webkit.ProxyConfig.Builder()
                .addProxyRule("http://127.0.0.1:" + next.port())
                // بروكسيات التليجرام غالباً تمنع غيره، فخدمة الذكاء تمر مباشرة
                .addBypassRule("generativelanguage.googleapis.com")
                .build();
        ProxyController.getInstance().setProxyOverride(config, Runnable::run, () -> {
            closeQuietly(old);
            done.run();
        });
    }

    private static boolean supported() {
        return WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE);
    }

    private static boolean reachesTelegram(ProxyRelay relay) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL("https://my.telegram.org/auth").openConnection(
                    new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", relay.port())));
            c.setConnectTimeout(TEST_MS);
            c.setReadTimeout(TEST_MS);
            return c.getResponseCode() < 500; // شهادة TLS تُفحص تلقائياً
        } catch (IOException e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static void closeQuietly(ProxyRelay r) {
        if (r == null) return;
        try {
            r.close();
        } catch (IOException ignored) {
            // لا شيء نفعله
        }
    }
}
