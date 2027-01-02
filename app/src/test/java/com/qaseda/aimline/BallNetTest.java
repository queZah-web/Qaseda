package com.qaseda.aimline;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class BallNetTest {
    /** The balls of the picture in MATCH_BACKGROUND, and the circle where the game shows they would meet. */
    private static final int[][] BALLS = {{795, 307}, {470, 482}, {566, 477}, {608, 555}, {578, 626}, {487, 683}, {1259, 427},
            {1284, 465}, {1334, 384}, {1396, 413}, {1352, 455}, {1142, 563}, {1135, 632}};

    /** Where balls lay when the game was shown, marks of their size come to light later: none is a ball. */
    @Test public void seesNoBallsWhereTheyWere() {
        String file = System.getenv("MATCH_BACKGROUND");
        assumeTrue(file != null);
        Bitmap b = BitmapFactory.decodeFile(file);
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        java.util.List<double[]> marks = new java.util.ArrayList<>();
        for (int[] p : BALLS) marks.add(new double[] {p[0], p[1]});
        Taught t = Taught.learn(px, w, h, 360, 203, 1513, 739, 20.7, marks, 8, null);
        assertEquals(BALLS.length, t.find(px).size());
        Bitmap later = b.copy(Bitmap.Config.ARGB_8888, true);
        android.graphics.Canvas c = new android.graphics.Canvas(later);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        for (int i = 1; i <= 6; i++) {
            int x = BALLS[i][0], y = BALLS[i][1];
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(0xFF1C86CC);
            c.drawCircle(x, y, 30, p);
            if (i % 3 == 0) p.setColor(0xFF0D5E9C);
            else if (i % 3 == 1) p.setColor(0xFF4FB0EA);
            else p.setColor(0x60000000);
            c.drawCircle(x, y, 20, p);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(4);
            p.setColor(0xFFFFFFFF);
            if (i % 2 == 0) c.drawCircle(x, y, 20, p);
        }
        later.getPixels(px, 0, w, 0, 0, w, h);
        java.util.List<double[]> seen = t.find(px);
        for (double[] s : seen) System.out.printf("net later %.0f %.0f: %.1f%n", s[0], s[1], BallNet.get().score(px, w, h, s[0], s[1], 20.7));
        assertEquals(BALLS.length - 6, seen.size());
        long t0 = System.nanoTime();
        for (int i = 0; i < 300; i++) BallNet.get().score(px, w, h, 900 + i, 500, 20.7);
        System.out.printf("net warm %.2f ms%n", (System.nanoTime() - t0) / 3e8);
    }

    /** Correcting the balls keeps all else that was shown, and what is not ringed is part of the table. */
    @Test public void correctingKeepsTheRest() {
        String file = System.getenv("MATCH_BACKGROUND");
        assumeTrue(file != null);
        Bitmap b = BitmapFactory.decodeFile(file);
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        Model m = new Model();
        m.move(Model.TOP_LEFT, 360f / w, 203f / h);
        m.move(Model.BOTTOM_RIGHT, 1513f / w, 739f / h);
        java.util.List<double[]> marks = new java.util.ArrayList<>();
        for (int[] p : BALLS) marks.add(new double[] {p[0], p[1]});
        m.looks = Taught.learn(px, w, h, 360, 203, 1513, 739, 20.7, marks, 8, new double[] {1100, 820});
        assertTrue(m.looks.knowsStick());
        boolean[] done = new boolean[1];
        TeachView v = new TeachView(org.robolectric.RuntimeEnvironment.getApplication(), m, px, w, h, false, new TeachView.Listener() {
            @Override public void openSpin() {
            }

            @Override public void done(boolean finished) {
                done[0] = finished;
            }
        });
        v.layout(0, 0, w, h);
        v.correct(Detector.scan(px, m.looks, true));
        v.draw(new android.graphics.Canvas(b.copy(Bitmap.Config.ARGB_8888, true)));
        assertEquals(TeachView.BALLS, v.step());
        assertEquals(BALLS.length, v.balls());
        tap(v, 1135, 632);
        assertEquals(BALLS.length - 1, v.balls());
        tap(v, v.nextArea().centerX(), v.nextArea().centerY());
        assertTrue(done[0]);
        assertTrue(m.looks.knowsStick());
        assertEquals("never again", BALLS.length - 1, m.looks.find(px).size());
    }

    private static void tap(android.view.View v, float x, float y) {
        for (int a : new int[] {android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP}) {
            v.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 0, a, x, y, 0));
        }
    }

    @Test public void knowsBallsFromCircles() {
        String file = System.getenv("MATCH_BACKGROUND");
        assumeTrue(file != null);
        Bitmap b = BitmapFactory.decodeFile(file);
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        BallNet net = BallNet.get();
        long t = System.nanoTime();
        for (int[] p : BALLS) {
            double s = net.score(px, w, h, p[0], p[1], 20.7);
            System.out.printf("net ball %d %d: %.1f%n", p[0], p[1], s);
            assertTrue(p[0] + "," + p[1] + " " + s, s > BallNet.SURE + 2);
        }
        System.out.printf("net %.2f ms each, circle %.1f%n", (System.nanoTime() - t) / 1e6 / BALLS.length, net.near(px, w, h, 1057, 697, 20.7));
        assertTrue(net.near(px, w, h, 1057, 697, 20.7) < BallNet.SURE);
        Detector d = Detector.scan(px, w, h, 360, 203, 1513, 739, 20, true);
        int real = 0;
        for (Detector.Ball o : d.balls) for (int[] p : BALLS) if (Math.hypot(o.x - p[0], o.y - p[1]) < 6) real++;
        assertEquals(BALLS.length, real);
        assertEquals("nothing else", BALLS.length, d.balls.size());
    }
}
