package com.qaseda.aimline;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.List;

public class SimTest {
    private static double[] p(double x, double y) {
        return new double[] {x, y};
    }

    private static List<Sim.Track> run(double dx, double dy, double speed, double sx, double sy, double[]... balls) {
        return Sim.run(0, 0, 1000, 500, 15, balls, dx, dy, speed, sx, sy);
    }

    @Test public void distanceMatchesTheFormulaAtEveryPower() {
        for (double v = 0.1; v < 0.85; v += 0.01) {
            // Slides down to 5/7 of its speed, then rolls to a stop.
            double rolling = v * 5 / 7;
            double expected = (v * v - rolling * rolling) / 2 + rolling * rolling / 0.7;
            double x = run(1, 0, v, 0, 0, p(100, 250)).get(0).end()[0];
            assertEquals("speed " + v, 100 + 1000 * expected, x, 6);
        }
    }

    @Test public void railBounceMirrorsAtBallRadius() {
        List<double[]> pts = run(1, -1, 1.5, 0, 0, p(300, 250)).get(0).points;
        double top = pts.stream().mapToDouble(q -> q[1]).min().getAsDouble();
        assertEquals(15, top, 0.01);
        double[] corner = pts.stream().filter(q -> q[1] < 15.01).findFirst().get();
        assertEquals(535, corner[0], 0.5);
    }

    @Test public void spinDecidesWhereTheCueBallGoesAfterAFullHit() {
        double[] cue = p(200, 250), ball = p(400, 250);
        double draw = run(1, 0, 1, 0, -1, cue, ball).get(0).end()[0];
        double stun = run(1, 0, 1, 0, 0, cue, ball).get(0).end()[0];
        double follow = run(1, 0, 1, 0, 1, cue, ball).get(0).end()[0];
        assertTrue(draw + " " + stun + " " + follow, draw < 350 && stun > draw + 20 && follow > stun + 20);
    }

    @Test public void sideSpinBendsTheReboundTowardsItsSide() {
        double right = run(0, -1, 0.7, 1, 0, p(300, 250)).get(0).end()[0];
        double left = run(0, -1, 0.7, -1, 0, p(300, 250)).get(0).end()[0];
        assertTrue(right > 320 && left < 280);
        assertEquals(300, (left + right) / 2, 0.01);
    }

    @Test public void cutAngleFollowsTheLineOfCentres() {
        List<Sim.Track> t = run(1, 0, 1.5, 0, 0, p(200, 250), p(500, 265));
        double[] a = t.get(1).points.get(0), b = t.get(1).points.get(3);
        // Half-ball hit: the object ball leaves at 30 degrees.
        assertEquals(30, Math.toDegrees(Math.atan2(b[1] - a[1], b[0] - a[0])), 0.3);
    }

    @Test public void everyBallInAChainMovesAndUntouchedOnesAreLeftOut() {
        List<Sim.Track> t = run(1, 0, 2, 0, 0, p(100, 250), p(300, 250), p(400, 252), p(700, 100), p(460, 250));
        assertTrue(t.stream().anyMatch(k -> k.ball == 1));
        assertTrue(t.stream().anyMatch(k -> k.ball == 2));
        assertTrue(t.stream().anyMatch(k -> k.ball == 4));
        assertTrue(run(1, 0, 0.3, 0, 0, p(100, 250), p(700, 100)).size() == 1);
    }

    @Test public void pocketsSwallowBalls() {
        assertTrue(run(-1, -1, 1.5, 0, 0, p(200, 200)).get(0).pocketed);
        assertTrue(run(0, -1, 1.5, 0, 0, p(500, 250)).get(0).pocketed);
        assertFalse(run(0, -1, 1.5, 0, 0, p(400, 250)).get(0).pocketed);
    }

    @Test public void everyShotStaysOnTheTableAndRestingBallsDoNotOverlap() {
        double[][] balls = new double[16][];
        balls[0] = p(250, 240);
        for (int i = 0, row = 0; row < 5; row++) {
            for (int k = 0; k <= row; k++) balls[++i] = p(700 + row * 26.5, 250 + (k - row / 2.0) * 30.5);
        }
        for (int a = 0; a < 360; a += 3) {
            double t = Math.toRadians(a);
            double[][] end = new double[16][];
            for (int i = 0; i < 16; i++) end[i] = balls[i];
            for (Sim.Track k : run(Math.cos(t), Math.sin(t), 3.2, 0.7, -0.7, balls)) {
                for (double[] q : k.points) {
                    assertTrue(q[0] >= 14.9 && q[0] <= 985.1 && q[1] >= 14.9 && q[1] <= 485.1);
                }
                end[k.ball] = k.pocketed ? null : k.end();
            }
            for (int i = 0; i < 16; i++) {
                for (int j = 0; j < i; j++) {
                    if (end[i] == null || end[j] == null) continue;
                    double gap = Math.hypot(end[i][0] - end[j][0], end[i][1] - end[j][1]);
                    assertTrue("angle " + a + " gap " + gap, gap > 28);
                }
            }
        }
    }

    @Test public void degenerateInputGivesNothing() {
        assertTrue(run(0, 0, 1, 0, 0, p(1, 1)).isEmpty());
        assertTrue(run(1, 0, 0, 0, 0, p(1, 1)).isEmpty());
        assertTrue(Sim.run(5, 5, 5, 5, 1, new double[][] {p(5, 5)}, 1, 0, 1, 0, 0).isEmpty());
    }
}
