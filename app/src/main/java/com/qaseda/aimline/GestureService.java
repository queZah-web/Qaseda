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
        Path path = new Path();
        path.moveTo(at(pts[0][0]), at(pts[0][1]));
        for (int i = 1; i < pts.length; i++) path.lineTo(at(pts[i][0]), at(pts[i][1]));
        Path rest = new Path();
        double[] end = pts[pts.length - 1];
        rest.moveTo(at(end[0]), at(end[1]));
        GestureDescription.StrokeDescription move = new GestureDescription.StrokeDescription(path, 0, ms, true);
        send(move, ok -> {
            if (ok) send(move.continueStroke(rest, 0, HOLD_MS, false), done);
            else done.accept(false);
        });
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
