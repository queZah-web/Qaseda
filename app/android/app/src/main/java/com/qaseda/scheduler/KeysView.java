package com.qaseda.scheduler;

import android.webkit.CookieManager;
import android.webkit.WebStorage;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;

/** يفتح my.telegram.org الرسمي، وبعد دخول المستخدم يقرأ api_id و api_hash. */
final class KeysView extends SiteView {
    interface Listener {
        void onKeys(long apiId, String apiHash);
    }

    private static final String ORIGIN = "https://my.telegram.org";
    private static final long POLL_MS = 1000;

    private final Listener listener;
    private final String script;
    private final Runnable poll = this::check;

    KeysView(MainActivity activity, boolean mtProto, Runnable onCancel, Listener listener) {
        super(activity, ORIGIN + "/auth?to=apps", R.string.keys_login,
                mtProto ? R.string.site_offline_mtproto : R.string.site_offline, onCancel);
        this.listener = listener;
        script = readScript(activity);
        postDelayed(poll, POLL_MS);
    }

    private static String readScript(MainActivity activity) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                activity.getAssets().open("keys.js"), StandardCharsets.UTF_8))) {
            return r.lines().collect(Collectors.joining("\n"));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void check() {
        if (closed) return;
        if (!ready()) {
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
                if (ready()) hint.setText(state.equals("create") ? R.string.keys_create
                        : state.equals("wait") ? R.string.keys_wait : R.string.keys_login);
            } catch (JSONException ignored) {
                // الصفحة ما زالت تتحمّل
            }
            postDelayed(poll, POLL_MS);
        });
    }

    /** ينهي الجلسة على الموقع؛ التطبيق لا يحتاجها بعد قراءة المفاتيح. */
    @Override
    void close() {
        removeCallbacks(poll);
        super.close();
        CookieManager.getInstance().removeAllCookies(null);
        WebStorage.getInstance().deleteOrigin(ORIGIN);
    }
}
