package com.qaseda.aimline;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.PathMeasure;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.qaseda.billiards.RealGame;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowSettings;

import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** From a tap on the floating menu to balls dropping in a real game, through the app's own service. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w1000dp-h450dp-land-xhdpi")
public class WholeAppTest {
    private static final int W = 2000, H = 900;
    private RealGame game;
    private ServiceController<OverlayService> controller;
    private OverlayService service;
    private int looks, touches;

    /** Stands where Android would: pictures of the game go in, touches on it come out. */
    private final class Hands extends GestureService {
        private final Handler main = new Handler(Looper.getMainLooper());

        @Override void look(Picture then) {
            looks++;
            main.postDelayed(() -> then.taken(pixels(), W, H), 60);
        }

        @Override void drag(double[][] pts, int ms, Consumer<Boolean> done) {
            touches++;
            PathMeasure m = new PathMeasure(path(pts, ms), false);
            touch(m, 0, MotionEvent.ACTION_DOWN);
            int all = ms + 120;
            for (int t = 16; t <= all; t += 16) {
                float k = (float) t / all;
                main.postDelayed(() -> touch(m, k, MotionEvent.ACTION_MOVE), t);
            }
            main.postDelayed(() -> {
                touch(m, 1, MotionEvent.ACTION_UP);
                done.accept(true);
            }, all + 16);
        }

        private void touch(PathMeasure m, float k, int action) {
            float[] at = new float[2];
            m.getPosTan(m.getLength() * k, at, null);
            MotionEvent e = MotionEvent.obtain(0, SystemClock.uptimeMillis(), action, at[0], at[1], 0);
            game.view().onTouchEvent(e);
            e.recycle();
        }
    }

    private int[] pixels() {
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        game.view().draw(new Canvas(b));
        int[] px = new int[W * H];
        b.getPixels(px, 0, W, 0, 0, W, H);
        return px;
    }

    @Before public void open() {
        ShadowSettings.setCanDrawOverlays(true);
        game = new RealGame(RuntimeEnvironment.getApplication());
        Robolectric.buildActivity(android.app.Activity.class).setup().get().setContentView(game.view());
        shadowOf(Looper.getMainLooper()).idle();
        game.view().layout(0, 0, W, H);
        game.start(true, 1);
        for (int i = 0; i < 200; i++) game.tick();
        GestureService.instance = new Hands();
        controller = Robolectric.buildService(OverlayService.class).create().startCommand(0, 1);
        service = controller.get();
        service.model.level = AutoPlayer.PERFECT;
        service.model.speed = 2;
    }

    @After public void close() {
        controller.destroy();
        GestureService.instance = null;
    }

    private void waitFor(BooleanSupplier done, int seconds) throws Exception {
        long end = SystemClock.uptimeMillis() + seconds * 1000L;
        while (!done.getAsBoolean() && SystemClock.uptimeMillis() < end) {
            game.tick();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
            // The app's own threads work in real time.
            Thread.sleep(1);
        }
    }

    private static TextView find(View v, int text) {
        if (v instanceof TextView && v.getResources().getString(text).contentEquals(((TextView) v).getText())) return (TextView) v;
        if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
                TextView t = find(((ViewGroup) v).getChildAt(i), text);
                if (t != null) return t;
            }
        }
        return null;
    }

    private void press(int text) {
        for (View v : OverlayTest.windows(service)) {
            TextView t = find(v, text);
            if (t == null) continue;
            t.performClick();
            return;
        }
        fail("no such button");
    }

    @Test public void onePressPlaysTheGame() throws Exception {
        press(R.string.auto);
        waitFor(() -> game.match().potted.size() >= 6, 300);
        System.out.printf("whole app: %d looks, %d touches, %d potted%n", looks, touches, game.match().potted.size());
        assertTrue("potted " + game.match().potted.size(), game.match().potted.size() >= 6);
        assertNull("asked for something", shadowOf(RuntimeEnvironment.getApplication()).getNextStartedActivity());
    }

    @Test public void marksEveryBallByItself() throws Exception {
        press(R.string.live);
        waitFor(() -> service.model.balls == 15 && looks > 3, 20);
        assertEquals(15, service.model.balls);
        int before = looks;
        waitFor(() -> looks > before + 3, 20);
        assertTrue("keeps looking", looks > before + 3);
        Bitmap b = Bitmap.createBitmap(pixels(), W, H, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true);
        View lines = null;
        for (View v : OverlayTest.windows(service)) if (v instanceof LinesView) lines = v;
        lines.layout(0, 0, W, H);
        waitFor(() -> false, 1);
        int[] bare = pixels();
        lines.draw(new Canvas(b));
        // A ring beside the white ball, where the bare game shows none.
        float x = service.model.x[Model.CUE] * W, y = service.model.y[Model.CUE] * H;
        int ring = 0;
        for (int i = 0; i < 60; i++) {
            for (float r = 20; r < 32; r++) {
                int px = (int) (x + r * Math.cos(i / 9.55)), py = (int) (y + r * Math.sin(i / 9.55));
                if (b.getPixel(px, py) != bare[py * W + px] && Detector.isWhite(b.getPixel(px, py))) ring++;
            }
        }
        assertTrue("no ring: " + ring, ring > 60);
        try (java.io.FileOutputStream out = new java.io.FileOutputStream("build/preview-live.png")) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        press(R.string.live_off);
        int after = looks;
        waitFor(() -> false, 3);
        assertTrue("stops looking", looks <= after + 1);
        assertEquals(0, touches);
    }
}
