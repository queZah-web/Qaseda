package com.qaseda.billiards;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;

import com.qaseda.engine.Bot;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w935dp-h420dp-land-xhdpi")
public class GameTest {
    private static final int W = 1870, H = 841;
    private final Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
    private final Canvas canvas = new Canvas(out);
    private GameView v;

    @Before public void setUp() {
        v = new GameView(RuntimeEnvironment.getApplication());
        // Attached, so what the thinking thread posts is delivered.
        Robolectric.buildActivity(android.app.Activity.class).setup().get().setContentView(v);
        shadowOf(Looper.getMainLooper()).idle();
        v.layout(0, 0, W, H);
        v.draw(canvas);
    }

    private void touch(int action, float x, float y) {
        long t = SystemClock.uptimeMillis();
        v.onTouchEvent(MotionEvent.obtain(t, t, action, x, y, 0));
    }

    private void tap(float x, float y) {
        v.draw(canvas);
        touch(MotionEvent.ACTION_DOWN, x, y);
        touch(MotionEvent.ACTION_UP, x, y);
        v.draw(canvas);
    }

    private void save(String name) throws Exception {
        v.draw(canvas);
        new File("build").mkdirs();
        try (FileOutputStream f = new FileOutputStream("build/shot-" + name + ".png")) {
            out.compress(Bitmap.CompressFormat.PNG, 100, f);
        }
    }

    /** Runs the game until it reaches one of these states. */
    private void until(GameView.State... wanted) throws Exception {
        for (int i = 0; i < 20000; i++) {
            for (GameView.State s : wanted) if (v.state == s) return;
            v.tick(0.016f);
            if (v.state == GameView.State.THINK) Thread.sleep(1);
            shadowOf(Looper.getMainLooper()).idle();
        }
        fail("stuck in " + v.state);
    }

    @Test public void playsAShotByTouch() throws Exception {
        save("menu");
        tap(935, 610);
        assertTrue(v.match.practice);
        assertEquals(GameView.State.AIM, v.state);
        for (int i = 0; i < 40; i++) v.tick(0.016f);
        save("break");
        // Move the cue ball, which is in hand, then turn the cue a little.
        double[] before = v.match.pos[0].clone();
        float cx = TableArt.LEFT + (float) before[0] * TableArt.SCALE, cy = TableArt.TOP + (float) before[1] * TableArt.SCALE;
        touch(MotionEvent.ACTION_DOWN, cx, cy);
        touch(MotionEvent.ACTION_MOVE, cx - 60, cy + 40);
        touch(MotionEvent.ACTION_UP, cx - 60, cy + 40);
        assertTrue(v.match.pos[0][0] < before[0] - 40);
        touch(MotionEvent.ACTION_DOWN, 147, 300);
        touch(MotionEvent.ACTION_MOVE, 147, 480);
        v.tick(0.016f);
        assertEquals(0.45, v.power, 0.01);
        save("power");
        touch(MotionEvent.ACTION_MOVE, 147, 690);
        touch(MotionEvent.ACTION_UP, 147, 690);
        assertEquals(GameView.State.STRIKE, v.state);
        until(GameView.State.ROLL);
        for (int i = 0; i < 40; i++) v.tick(0.016f);
        save("rolling");
        until(GameView.State.AIM);
        assertFalse(v.match.breaking);
        // Cancelled shot: pull and push back.
        touch(MotionEvent.ACTION_DOWN, 147, 300);
        touch(MotionEvent.ACTION_MOVE, 147, 400);
        touch(MotionEvent.ACTION_MOVE, 147, 290);
        touch(MotionEvent.ACTION_UP, 147, 290);
        assertEquals(GameView.State.AIM, v.state);
        tap(1783, 84);
        touch(MotionEvent.ACTION_DOWN, 980, 520);
        save("spin");
        touch(MotionEvent.ACTION_UP, 980, 520);
        tap(300, 700);
        touch(MotionEvent.ACTION_DOWN, 147, 300);
        touch(MotionEvent.ACTION_MOVE, 147, 520);
        save("spun");
        touch(MotionEvent.ACTION_CANCEL, 147, 520);
        tap(50, 55);
        save("pause");
        assertTrue(v.back());
    }

    @Test public void playsAWholeGameOnAutomatic() throws Exception {
        v.start(false, Bot.PRO);
        tap(175, 55);
        assertTrue(v.autoPlay);
        boolean captured = false;
        for (int shots = 0; v.state != GameView.State.OVER; shots++) {
            assertTrue(shots < 200);
            until(GameView.State.ROLL, GameView.State.OVER, GameView.State.BOT_AIM);
            if (v.state == GameView.State.BOT_AIM) {
                for (int i = 0; i < 65 && v.state == GameView.State.BOT_AIM; i++) v.tick(0.016f);
                if (!captured && v.match.potted.size() >= 4 && v.power > 0.1) {
                    save("match");
                    captured = true;
                }
            }
            until(GameView.State.ROLL, GameView.State.OVER);
            until(GameView.State.AIM, GameView.State.THINK, GameView.State.OVER);
        }
        for (int i = 0; i < 60; i++) v.tick(0.016f);
        save("over");
        tap(660, 560);
        assertEquals(-1, v.match.winner);
    }

    @Test public void soundsAreAudibleAndClean() {
        for (int k = 0; k < 5; k++) {
            float peak = 0;
            float[] s = Sounds.make(k);
            for (float x : s) peak = Math.max(peak, Math.abs(x));
            assertTrue(peak > 0.2 && peak <= 1);
            assertTrue(Math.abs(s[s.length - 1]) < 0.05);
        }
    }
}
