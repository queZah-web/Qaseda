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

    // ---- The floating panel ----

    /** In percent. */
    int opacity() { return p.getInt("opacity", 100); }
    void opacity(int v) { p.edit().putInt("opacity", v).apply(); }
    int runOpacity() { return p.getInt("runOpacity", 70); }
    void runOpacity(int v) { p.edit().putInt("runOpacity", v).apply(); }
    int panelScale() { return p.getInt("panelScale", 100); }
    void panelScale(int v) { p.edit().putInt("panelScale", v).apply(); }
    int circleOpacity() { return p.getInt("circleOpacity", 100); }
    void circleOpacity(int v) { p.edit().putInt("circleOpacity", v).apply(); }
    int circleScale() { return p.getInt("circleScale", 100); }
    void circleScale(int v) { p.edit().putInt("circleScale", v).apply(); }

    /** Names under the panel's buttons. */
    boolean labels() { return p.getBoolean("labels", true); }
    void labels(boolean v) { p.edit().putBoolean("labels", v).apply(); }

    /** Whether the panel moves to the nearest edge when it is let go. */
    boolean snap() { return p.getBoolean("snap", true); }
    void snap(boolean v) { p.edit().putBoolean("snap", v).apply(); }

    /** Whether the folded panel is only a line. */
    boolean line() { return p.getBoolean("line", false); }
    void line(boolean v) { p.edit().putBoolean("line", v).apply(); }

    boolean buzz() { return p.getBoolean("buzz", true); }
    void buzz(boolean v) { p.edit().putBoolean("buzz", v).apply(); }

    /** While running, show nothing, the round, or everything. */
    int details() { return p.getInt("details", 2); }
    void details(int v) { p.edit().putInt("details", v).apply(); }

    /** 0 turns by itself, 1 is always upright, 2 always flat. */
    int direction() { return p.getInt("direction", 0); }
    void direction(int v) { p.edit().putInt("direction", v).apply(); }

    /** The edge that the panel belongs to, one of ClickService's, or -1 when it was never moved. */
    int panelEdge() { return p.getInt("panelEdge", -1); }
    void panelEdge(int v) { p.edit().putInt("panelEdge", v).apply(); }

    void resetPanel() {
        SharedPreferences.Editor e = p.edit();
        for (String k : new String[] {"opacity", "runOpacity", "panelScale", "circleOpacity", "circleScale", "labels",
                "snap", "line", "buzz", "details", "direction", "panelEdge", "panelX", "panelY",
                "panelCentre"}) e.remove(k);
        e.apply();
    }

    int panelX(int none) { return p.getInt("panelX", none); }
    int panelY(int none) { return p.getInt("panelY", none); }
    /** Where the middle of the panel is when it lies along the top or bottom, as a part of the screen's width. */
    float panelMiddle() { return p.getFloat("panelCentre", 0.5f); }
    void panelAt(int x, int y, float middle) {
        p.edit().putInt("panelX", x).putInt("panelY", y).putFloat("panelCentre", middle).apply();
    }

    boolean panelVisible() { return p.getBoolean("panel", true); }
    void panelVisible(boolean v) { p.edit().putBoolean("panel", v).apply(); }

    /** How many times the whole sequence is repeated; 0 means until stopped. */
    int rounds() { return p.getInt("rounds", 0); }
    void rounds(int v) { p.edit().putInt("rounds", v).apply(); }

    /** Whether the current plan is already kept in step with its file; versions before 3.2 did not do that. */
    boolean synced() { return p.getBoolean("synced", false); }
    void synced(boolean v) { p.edit().putBoolean("synced", v).apply(); }

    /** Name of the current plan; empty when it has none yet. */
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
