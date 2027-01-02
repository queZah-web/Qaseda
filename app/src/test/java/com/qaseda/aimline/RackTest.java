package com.qaseda.aimline;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;

import com.qaseda.billiards.RealGame;
import com.qaseda.engine.Match;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Balls that touch each other, as in the rack, are all found, however they are turned. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w1000dp-h450dp-land-xhdpi")
public class RackTest {
    private static final int W = 2000, H = 900;

    private static int[] picture(RealGame g) {
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        g.view().draw(new Canvas(b));
        int[] px = new int[W * H];
        b.getPixels(px, 0, W, 0, 0, W, H);
        b.recycle();
        return px;
    }

    @Test public void findsEveryBallOfTheRack() {
        double k = H / 841.0, ox = (W - 1870 * k) / 2, radius = Match.R * 1.153 * k;
        int pictures = 0, miscounted = 0;
        for (int seed = 0; seed < 12; seed++) {
            RealGame g = new RealGame(RuntimeEnvironment.getApplication());
            g.view().layout(0, 0, W, H);
            g.start(true, 0);
            for (int i = 0; i < 200; i++) g.tick();
            List<double[]> real = new ArrayList<>();
            for (double[] p : g.match().pos) real.add(new double[] {ox + k * (360 + 1.153 * p[0]), k * (203 + 1.153 * p[1])});
            Taught looks = Taught.learn(picture(g), W, H, (int) (ox + k * 360), (int) (k * 203), (int) (ox + k * 1513),
                    (int) (k * 779.5), radius, real, 8, null);
            Random random = new Random(seed);
            for (int turn = 0; turn < 5; turn++) {
                if (turn > 0) g.tumble(random);
                int[] px = picture(g);
                List<double[]> found = looks.find(px);
                pictures++;
                if (found.size() != 16) miscounted++;
                int cue = looks.cueBall(px, found);
                assertTrue(cue >= 0);
                assertEquals(0, Math.hypot(found.get(cue)[0] - real.get(0)[0], found.get(cue)[1] - real.get(0)[1]), 5);
                for (double[] r : real) {
                    double near = 1e9;
                    for (double[] f : found) near = Math.min(near, Math.hypot(f[0] - r[0], f[1] - r[1]));
                    assertTrue("a ball is off by " + near, near < 0.5 * radius);
                }
            }
        }
        System.out.printf("rack: miscounted %d of %d pictures%n", miscounted, pictures);
        assertTrue(miscounted <= 1);
    }
}
