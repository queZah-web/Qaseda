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
    /** Follow the plan, or press any saved image the moment it appears. */
    static final int PLAN = 0, ANY_IMAGE = 1;
    private final SharedPreferences p;

    Prefs(Context c) {
        p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        if (mode() == 2) { // version 2.1 had a separate mode for numbers
            List<Step> plan = steps();
            plan.add(0, Step.of(Step.NUMBERS));
            steps(plan);
            mode(PLAN);
        }
    }

    /** Milliseconds between clicks. */
    int interval() { return p.getInt("interval", 50); }
    void interval(int v) { p.edit().putInt("interval", v).apply(); }

    /** Milliseconds to wait after pressing a found image. */
    int imageWait() { return p.getInt("imageWait", 300); }
    void imageWait(int v) { p.edit().putInt("imageWait", v).apply(); }

    /** For images pressed in any order: how long one must stay complete and still first; 0 means not at all. */
    int steady() { return p.getInt("steady", Steady.DEFAULT_MS); }
    void steady(int v) { p.edit().putInt("steady", v).apply(); }

    /** Required similarity in percent. */
    int similarity() { return p.getInt("similarity", 85); }
    void similarity(int v) { p.edit().putInt("similarity", v).apply(); }

    /** Stop after this many clicks; 0 means never. */
    int limit() { return p.getInt("limit", 0); }
    void limit(int v) { p.edit().putInt("limit", v).apply(); }

    int mode() { return p.getInt("mode", p.getBoolean("imageMode", false) ? ANY_IMAGE : PLAN); }
    void mode(int v) { p.edit().putInt("mode", v).apply(); }

    /** Whether one number that is high enough will do, instead of all of them. */
    boolean anyNumber() { return p.getBoolean("anyNumber", false); }
    void anyNumber(boolean v) { p.edit().putBoolean("anyNumber", v).apply(); }

    /** Milliseconds to keep trying to read the numbers before searching on. */
    int readTime() { return p.getInt("readTime", 3000); }
    void readTime(int v) { p.edit().putInt("readTime", v).apply(); }

    List<Rule> rules() {
        try {
            return Rule.list(new JSONArray(p.getString("rules", "[]")));
        } catch (JSONException e) {
            return new ArrayList<>();
        }
    }
    void rules(List<Rule> v) { p.edit().putString("rules", Rule.json(v).toString()).apply(); }

    /** Buttons pressed to look further while the numbers are too low. */
    List<Step> search() {
        try {
            return Profiles.steps(new JSONArray(p.getString("search", "[]")));
        } catch (JSONException e) {
            return new ArrayList<>();
        }
    }
    void search(List<Step> v) { p.edit().putString("search", Profiles.json(v).toString()).apply(); }

    /** Whether the panel is folded and the circles are out of the way. */
    boolean folded() { return p.getBoolean("folded", false); }
    void folded(boolean v) { p.edit().putBoolean("folded", v).apply(); }

    int panelX(int none) { return p.getInt("panelX", none); }
    int panelY(int none) { return p.getInt("panelY", none); }
    void panelAt(int x, int y) { p.edit().putInt("panelX", x).putInt("panelY", y).apply(); }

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
