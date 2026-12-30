package com.fastclick.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Point;
import java.util.ArrayList;
import java.util.List;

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

    List<Point> points() {
        List<Point> out = new ArrayList<>();
        for (String s : p.getString("points", "").split(";")) {
            if (s.isEmpty()) continue;
            String[] xy = s.split(",");
            out.add(new Point(Integer.parseInt(xy[0]), Integer.parseInt(xy[1])));
        }
        return out;
    }

    void points(List<Point> list) {
        StringBuilder b = new StringBuilder();
        for (Point q : list) b.append(q.x).append(',').append(q.y).append(';');
        p.edit().putString("points", b.toString()).apply();
    }
}
