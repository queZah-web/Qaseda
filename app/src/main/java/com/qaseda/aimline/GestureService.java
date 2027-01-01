package com.qaseda.aimline;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.view.accessibility.AccessibilityEvent;

import java.util.function.Consumer;

/** Performs the auto player's drags. It asks for no access to what other apps show. */
public class GestureService extends AccessibilityService {
    private static final int HOLD_MS = 120;
    static GestureService instance;

    @Override
    protected void onServiceConnected() {
        instance = this;
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }

    /** Drags through the points, rests at the last one so it is not a fling, then lifts. */
    void drag(double[][] pts, int ms, Consumer<Boolean> done) {
        send(new GestureDescription.StrokeDescription(path(pts, ms), 0, ms + (pts.length > 1 ? HOLD_MS : 0)), done);
    }

    /**
     * One unbroken stroke. The rest is a tremble too small to matter, because a stroke moves at an even
     * speed; joining a second stroke on instead is cancelled by Android if the two points differ by
     * even a rounding error.
     */
    static Path path(double[][] pts, int ms) {
        Path path = new Path();
        path.moveTo(at(pts[0][0]), at(pts[0][1]));
        double length = 0;
        for (int i = 1; i < pts.length; i++) {
            path.lineTo(at(pts[i][0]), at(pts[i][1]));
            length += Math.hypot(pts[i][0] - pts[i - 1][0], pts[i][1] - pts[i - 1][1]);
        }
        if (pts.length == 1 || length < 1) return path;
        float x = at(pts[pts.length - 1][0]), y = at(pts[pts.length - 1][1]);
        int turns = (int) Math.min(400, Math.ceil(length * HOLD_MS / ms));
        float size = (float) (length * HOLD_MS / ms / turns / 2);
        for (int i = 0; i < turns; i++) {
            path.lineTo(x + size, y);
            path.lineTo(x, y);
        }
        return path;
    }

    private static float at(double v) {
        return (float) Math.max(0, v);
    }

    private void send(GestureDescription.StrokeDescription stroke, Consumer<Boolean> done) {
        boolean sent = dispatchGesture(new GestureDescription.Builder().addStroke(stroke).build(),
                new GestureResultCallback() {
                    @Override
                    public void onCompleted(GestureDescription g) {
                        done.accept(true);
                    }

                    @Override
                    public void onCancelled(GestureDescription g) {
                        done.accept(false);
                    }
                }, null);
        if (!sent) done.accept(false);
    }
}
