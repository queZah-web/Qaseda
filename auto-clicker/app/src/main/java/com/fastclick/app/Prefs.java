package com.fastclick.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;

/** User settings. */
final class Prefs {
    static final int MIN_INTERVAL = 10, MAX_INTERVAL = 5000;
    private final SharedPreferences p;

    Prefs(Context c) {
        p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    /** Milliseconds between clicks. */
    int interval() { return p.getInt("interval", 50); }
    void interval(int v) { p.edit().putInt("interval", v).apply(); }

    /** Milliseconds to wait after pressing a found image. */
    int imageWait() { return p.getInt("imageWait", 300); }
    void imageWait(int v) { p.edit().putInt("imageWait", v).apply(); }

    /** Required similarity in percent. */
    int similarity() { return p.getInt("similarity", 85); }
    void similarity(int v) { p.edit().putInt("similarity", v).apply(); }

    /** Stop after this many clicks; 0 means never. */
    int limit() { return p.getInt("limit", 0); }
    void limit(int v) { p.edit().putInt("limit", v).apply(); }

    boolean imageMode() { return p.getBoolean("imageMode", false); }
    void imageMode(boolean v) { p.edit().putBoolean("imageMode", v).apply(); }

    boolean panelVisible() { return p.getBoolean("panel", true); }
    void panelVisible(boolean v) { p.edit().putBoolean("panel", v).apply(); }

    /** How many times the whole sequence is repeated; 0 means until stopped. */
    int rounds() { return p.getInt("rounds", 0); }
    void rounds(int v) { p.edit().putInt("rounds", v).apply(); }

    /** Name of the file that was saved or opened last. */
    String profile() { return p.getString("profile", ""); }
    void profile(String v) { p.edit().putString("profile", v).apply(); }

    List<Step> steps() {
        String s = p.getString("steps", null);
        if (s == null) return oldPoints();
        try {
            return Profiles.steps(new JSONArray(s));
        } catch (JSONException e) {
            return new ArrayList<>();
        }
    }

    void steps(List<Step> v) { p.edit().putString("steps", Profiles.json(v).toString()).apply(); }

    /** Points saved by versions before 1.2. */
    private List<Step> oldPoints() {
        List<Step> out = new ArrayList<>();
        for (String s : p.getString("points", "").split(";")) {
            if (s.isEmpty()) continue;
            String[] xy = s.split(",");
            out.add(new Step(Integer.parseInt(xy[0]), Integer.parseInt(xy[1])));
        }
        return out;
    }
}
