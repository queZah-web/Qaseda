package com.fastclick.app;

import static org.junit.Assert.*;

import org.junit.Test;

public class SteadyTest {
    static ImageMatcher.Match at(int x, double score, double diff) {
        return new ImageMatcher.Match(x, 100, score, diff);
    }

    @Test public void waitsUntilStill() {
        Steady s = new Steady(200);
        long t = 0;
        for (int x = 0; x < 300; x += 20, t += 16) assertFalse(s.ready(at(x, 0.99, 1), t));
        assertFalse(s.ready(at(300, 0.99, 1), t));
        assertFalse(s.ready(at(300, 0.99, 1), t + 199));
        assertTrue(s.ready(at(300, 0.99, 1), t + 200));
    }

    @Test public void waitsUntilFadedIn() {
        Steady s = new Steady(200);
        long t = 0;
        for (int diff = 39; diff > 0; diff -= 3, t += 30) assertFalse(s.ready(at(5, 0.99, diff), t));
        assertTrue(s.ready(at(5, 0.99, 0), t + 200));
    }

    @Test public void neverPressesADimmedPicture() {
        Steady s = new Steady(200);
        for (long t = 0; t < 5000; t += 50) assertFalse(s.ready(at(5, 0.99, 30), t));
    }

    @Test public void outwaitsLag() {
        Steady s = new Steady(200);
        // Still sliding, but the screen only shows a new frame every 400 ms.
        for (int f = 0; f < 6; f++) {
            for (int k = 0; k < 400; k += 10) {
                boolean ready = s.ready(at(f * 30, 0.99, 1), f * 400 + k);
                if (f > 0) assertFalse(ready);
            }
        }
        assertFalse(s.ready(at(180, 0.99, 1), 2400));
        assertTrue(s.ready(at(180, 0.99, 1), 3200));
    }

    @Test public void startsOverWhenItDisappears() {
        Steady s = new Steady(200);
        assertFalse(s.ready(at(5, 0.99, 1), 0));
        assertFalse(s.ready(null, 100));
        assertFalse(s.ready(at(5, 0.99, 1), 250));
        assertTrue(s.ready(at(5, 0.99, 1), 450));
    }

    @Test public void zeroMeansAtOnce() {
        assertTrue(new Steady(0).ready(at(5, 0.86, 39), 0));
        assertFalse(new Steady(0).ready(null, 0));
    }
}
