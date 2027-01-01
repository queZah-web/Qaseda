package com.qaseda.aimline;

import android.content.SharedPreferences;

/** Everything the user has set. Points are fractions of the screen, so they survive resizing. */
final class Model {
    static final int CUE = 0, AIM = 1, TARGET = 2, TOP_LEFT = 3, BOTTOM_RIGHT = 4, COUNT = 5;
    static final int MAX_BOUNCES = 5;

    final float[] x = {0.55f, 0.61f, 0.72f, 0.166f, 0.873f};
    final float[] y = {0.51f, 0.40f, 0.35f, 0.234f, 0.845f};
    int bounces = 3;
    /** Ball radius as a fraction of the table's width. */
    float ball = 0.017f;
    boolean target = false;
    boolean table = true;
    boolean locked = false;

    void load(SharedPreferences p) {
        for (int i = 0; i < COUNT; i++) {
            x[i] = p.getFloat("x" + i, x[i]);
            y[i] = p.getFloat("y" + i, y[i]);
        }
        bounces = p.getInt("bounces", bounces);
        ball = p.getFloat("ball", ball);
        target = p.getBoolean("target", target);
        table = p.getBoolean("table", table);
    }

    void save(SharedPreferences p) {
        SharedPreferences.Editor e = p.edit();
        for (int i = 0; i < COUNT; i++) e.putFloat("x" + i, x[i]).putFloat("y" + i, y[i]);
        e.putInt("bounces", bounces).putFloat("ball", ball)
                .putBoolean("target", target).putBoolean("table", table).apply();
    }

    void move(int i, float nx, float ny) {
        x[i] = Math.max(0, Math.min(1, nx));
        y[i] = Math.max(0, Math.min(1, ny));
    }

    boolean handleVisible(int i) {
        if (locked) return false;
        if (i == TARGET) return target;
        if (i == TOP_LEFT || i == BOTTOM_RIGHT) return table;
        return true;
    }

    float radius(int w) {
        return ball * Math.abs(x[BOTTOM_RIGHT] - x[TOP_LEFT]) * w;
    }

    Shot shot(int w, int h) {
        return Shot.trace(
                Math.min(x[TOP_LEFT], x[BOTTOM_RIGHT]) * w, Math.min(y[TOP_LEFT], y[BOTTOM_RIGHT]) * h,
                Math.max(x[TOP_LEFT], x[BOTTOM_RIGHT]) * w, Math.max(y[TOP_LEFT], y[BOTTOM_RIGHT]) * h,
                radius(w), point(CUE, w, h), point(AIM, w, h),
                target ? point(TARGET, w, h) : null, bounces);
    }

    private double[] point(int i, int w, int h) {
        return new double[] {x[i] * w, y[i] * h};
    }
}
