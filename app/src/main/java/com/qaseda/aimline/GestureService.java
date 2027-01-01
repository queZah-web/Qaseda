package com.qaseda.aimline;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.annotation.TargetApi;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Performs the auto player's drags, and takes the pictures of the screen it plays by. */
public class GestureService extends AccessibilityService {
    private static final int HOLD_MS = 120;
    static GestureService instance;

    @Override
    protected void onServiceConnected() {
        instance = this;
        refused = false;
    }

    @Override
    public void onDestroy() {
        instance = null;
        worker.shutdown();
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

    /** Whether pictures can be taken here: that needs no consent dialog, which some phones suppress. */
    static boolean canLook() {
        return Build.VERSION.SDK_INT >= 30 && instance != null && !refused;
    }

    private static boolean refused;
    private long lastLook;

    /** Gives up on this way of looking until the service is started again. */
    static void cannotLook() {
        refused = true;
    }

    interface Picture {
        /** Null if none could be taken. */
        void taken(int[] px, int w, int h);
    }

    /** Takes a picture; the answer comes on the main thread, always exactly once. */
    @TargetApi(30)
    void look(Picture then) {
        look(then, 0);
    }

    @TargetApi(30)
    private void look(Picture then, int tries) {
        Handler main = new Handler(Looper.getMainLooper());
        // Asking sooner than Android allows is refused, which would only cost time.
        long wait = lastLook + (Build.VERSION.SDK_INT >= 31 ? 340 : 1010) - SystemClock.uptimeMillis();
        if (wait > 0 && tries == 0) {
            main.postDelayed(() -> look(then, 1), wait);
            return;
        }
        lastLook = SystemClock.uptimeMillis();
        boolean[] answered = {false};
        Picture once = (px, w, h) -> main.post(() -> {
            if (answered[0]) return;
            answered[0] = true;
            then.taken(px, w, h);
        });
        main.postDelayed(() -> once.taken(null, 0, 0), 4000);
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, worker, new TakeScreenshotCallback() {
                @Override
                public void onSuccess(ScreenshotResult result) {
                    int[] px = null;
                    int w = 0, h = 0;
                    try (HardwareBuffer buffer = result.getHardwareBuffer()) {
                        Bitmap hard = Bitmap.wrapHardwareBuffer(buffer, result.getColorSpace());
                        Bitmap soft = hard == null ? null : hard.copy(Bitmap.Config.ARGB_8888, false);
                        if (soft != null) {
                            w = soft.getWidth();
                            h = soft.getHeight();
                            px = new int[w * h];
                            soft.getPixels(px, 0, w, 0, 0, w, h);
                            soft.recycle();
                        }
                    } catch (RuntimeException | OutOfMemoryError e) {
                        px = null;
                    }
                    once.taken(px, w, h);
                }

                @Override
                public void onFailure(int error) {
                    // Android allows only a few a second (one a second on Android 11).
                    if (error == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT && tries < 24) {
                        main.postDelayed(() -> {
                            if (answered[0]) return;
                            answered[0] = true;
                            look(then, tries + 1);
                        }, 60);
                    } else {
                        once.taken(null, 0, 0);
                    }
                }
            });
        } catch (RuntimeException e) {
            // Not granted, such as right after an update: the other way of looking is used instead.
            refused = true;
            once.taken(null, 0, 0);
        }
    }

    private final ExecutorService worker = Executors.newSingleThreadExecutor();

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
