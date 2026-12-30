package com.qaseda.bot;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

/** What the person entered, and whether the bot should be running. */
final class Settings {
    private final SharedPreferences store;

    Settings(Context context) { store = context.getSharedPreferences("bot", Context.MODE_PRIVATE); }

    JSONObject form() {
        try {
            return new JSONObject(store.getString("form", "{}"));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    JSONObject engine() {
        JSONObject engine = form().optJSONObject("engine");
        return engine != null ? engine : new JSONObject();
    }

    void saveForm(String form) { store.edit().putString("form", form).apply(); }
    boolean shouldRun() { return store.getBoolean("run", false); }
    void setShouldRun(boolean run) { store.edit().putBoolean("run", run).apply(); }
}
