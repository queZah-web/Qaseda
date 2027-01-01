package com.qaseda.aimline;

import static org.junit.Assert.*;

import org.junit.Test;

public class ShotTest {
    private static Shot trace(double[] cue, double[] aim, double[] target, int bounces) {
        return Shot.trace(0, 0, 1000, 500, 10, cue, aim, target, bounces);
    }

    private static double[] p(double x, double y) {
        return new double[] {x, y};
    }

    @Test public void reflectsOffCushionAtBallRadius() {
        Shot s = trace(p(300, 250), p(400, 150), null, 1);
        assertArrayEquals(p(540, 10), s.cue.get(1), 1e-6);
        assertArrayEquals(p(990, 460), s.cue.get(2), 1e-6);
        assertEquals(3, s.cue.size());
    }

    @Test public void straightHitSendsObjectBallStraight() {
        Shot s = trace(p(200, 250), p(300, 250), p(600, 250), 0);
        assertArrayEquals(p(580, 250), s.ghost, 1e-6);
        assertArrayEquals(p(990, 250), s.object.get(1), 1e-6);
        assertTrue(s.deflection.isEmpty());
    }

    @Test public void cutShotSeparatesAtRightAngle() {
        Shot s = trace(p(200, 250), p(300, 250), p(600, 260), 0);
        double[] o0 = s.object.get(0), o1 = s.object.get(1), d0 = s.deflection.get(0), d1 = s.deflection.get(1);
        assertEquals(0, (o1[0] - o0[0]) * (d1[0] - d0[0]) + (o1[1] - o0[1]) * (d1[1] - d0[1]), 1e-6);
        assertTrue(o1[1] > o0[1] && d1[1] < d0[1]);
    }

    @Test public void dropsInCornerAndSidePockets() {
        assertTrue(trace(p(200, 200), p(100, 100), null, 3).cuePocketed);
        assertTrue(trace(p(500, 250), p(500, 100), null, 3).cuePocketed);
        assertFalse(trace(p(400, 250), p(400, 100), null, 3).cuePocketed);
    }

    @Test public void hitsTargetAfterBounce() {
        Shot s = trace(p(300, 250), p(400, 150), p(700, 170), 2);
        assertNotNull(s.ghost);
        assertEquals(3, s.cue.size());
    }

    @Test public void everyDirectionStaysOnTable() {
        for (int a = 0; a < 3600; a++) {
            double t = Math.toRadians(a / 10.0);
            Shot s = trace(p(330, 210), p(330 + Math.cos(t), 210 + Math.sin(t)), p(700, 300), 5);
            for (java.util.List<double[]> path : java.util.List.of(s.cue, s.object, s.deflection)) {
                for (double[] q : path) {
                    assertTrue(q[0] >= 10 - 1e-6 && q[0] <= 990 + 1e-6);
                    assertTrue(q[1] >= 10 - 1e-6 && q[1] <= 490 + 1e-6);
                }
            }
        }
    }

    @Test public void degenerateInputGivesNoLine() {
        assertTrue(trace(p(300, 250), p(300, 250), null, 3).cue.isEmpty());
        assertTrue(Shot.trace(5, 5, 5, 5, 0, p(1, 1), p(2, 2), null, 3).cue.isEmpty());
    }
}
