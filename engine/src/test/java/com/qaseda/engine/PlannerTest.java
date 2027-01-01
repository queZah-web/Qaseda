package com.qaseda.engine;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.Random;

public class PlannerTest {
    private static final double W = 1000, H = 465, R = 17.6;

    private static Planner.Scene table(double cueX, double cueY, double[]... balls) {
        Planner.Scene s = new Planner.Scene();
        s.right = W;
        s.bottom = H;
        s.r = R;
        s.maxSpeed = 3.4;
        s.cue = new double[] {cueX, cueY};
        for (double[] b : balls) s.balls.add(b);
        return s;
    }

    /** Share of slightly different versions of a shot that pot one of ours without a foul. */
    private static double works(Planner.Scene s, Planner.Shot shot) {
        Random r = new Random(9);
        int good = 0;
        for (int k = 0; k < 200; k++) {
            double[][] all = new double[s.balls.size() + 1][];
            for (int i = 0; i < all.length; i++) {
                double[] p = i == 0 ? s.cue : s.balls.get(i - 1);
                all[i] = new double[] {p[0] + 0.25 * r.nextGaussian(), p[1] + 0.25 * r.nextGaussian()};
            }
            double a = shot.angle + Math.toRadians(0.06 * r.nextGaussian());
            Sim.Result result = Sim.play(0, 0, W, H, R, all, Math.cos(a), Math.sin(a), shot.power * s.maxSpeed * (1 + 0.04 * r.nextGaussian()),
                    0, 0, false, rail(1 + 0.03 * r.nextGaussian()));
            boolean ok = result.firstHit > 0 && (s.target == null || s.target[result.firstHit - 1]), potted = false;
            for (Sim.Track t : result.tracks) {
                if (!t.pocketed) continue;
                if (t.ball == 0 || t.ball - 1 == s.black) ok = false;
                else if (s.target == null || s.target[t.ball - 1]) potted = true;
            }
            if (ok && potted) good++;
        }
        return good / 200.0;
    }

    private static Sim.Physics rail(double k) {
        Sim.Physics p = new Sim.Physics();
        p.rail = k;
        return p;
    }

    private static Sim.Result play(Planner.Scene s, Planner.Shot shot) {
        double[][] all = new double[s.balls.size() + 1][];
        all[0] = s.cue;
        for (int i = 1; i < all.length; i++) all[i] = s.balls.get(i - 1);
        return Sim.play(0, 0, W, H, R, all, Math.cos(shot.angle), Math.sin(shot.angle), shot.power * s.maxSpeed, 0, 0, false);
    }

    /** Only the first ball is ours; the rest stand in the way of every straight pot. */
    private static Planner.Scene only(Planner.Scene s, int ours) {
        s.target = new boolean[s.balls.size()];
        for (int i = 0; i < ours; i++) s.target[i] = true;
        return s;
    }

    @Test public void banksABallThatCannotGoStraight() {
        // In front of the middle of a long cushion, the cue ball square behind: no pocket can be cut to.
        Planner.Scene s = only(table(560, 150, new double[] {620, 380}, new double[] {480, 60}, new double[] {880, 420}, new double[] {520, 430}), 1);
        for (int depth = 1; depth <= 2; depth++) {
            Planner.Shot shot = Planner.best(s, depth, 1500);
            System.out.printf("bank, depth %d: safety %.2f, works %.2f%n", depth, shot.safety, works(s, shot));
            assertTrue(play(s, shot).firstHit == 1);
        }
    }

    @Test public void playsOneBallOntoAnother() {
        // Ours hangs in the corner behind the opponent's; another of ours can push it in.
        Planner.Scene s = only(table(300, 240, new double[] {600, 150}, new double[] {960, 42}, new double[] {700, 60}, new double[] {820, 200}), 2);
        for (int depth = 1; depth <= 2; depth++) {
            Planner.Shot shot = Planner.best(s, depth, 1500);
            System.out.printf("combination, depth %d: safety %.2f, works %.2f%n", depth, shot.safety, works(s, shot));
        }
    }

    /** Crowded tables where nothing goes straight in. */
    @Test public void findsAWayWhenNothingGoesStraight() {
        Random r = new Random(3);
        int tables = 0, tried = 0;
        double[] sum = new double[3];
        long[] slowest = new long[3];
        while (tables < 25 && tried++ < 4000) {
            Planner.Scene s = table(60 + 880 * r.nextDouble(), 60 + 345 * r.nextDouble());
            while (s.balls.size() < 11) {
                double[] p = {30 + 940 * r.nextDouble(), 30 + 405 * r.nextDouble()};
                boolean free = Math.hypot(p[0] - s.cue[0], p[1] - s.cue[1]) > 2.1 * R;
                for (double[] q : s.balls) free &= Math.hypot(p[0] - q[0], p[1] - q[1]) > 2.1 * R;
                if (free) s.balls.add(p);
            }
            s.black = 10;
            only(s, 3);
            if (Planner.ease(s) > 0) continue;
            tables++;
            for (int depth = 0; depth <= 2; depth++) {
                long t = System.nanoTime();
                Planner.Shot shot = Planner.best(s, depth, 800);
                slowest[depth] = Math.max(slowest[depth], System.nanoTime() - t);
                sum[depth] += works(s, shot);
            }
        }
        for (int d = 0; d <= 2; d++) System.out.printf("nothing straight, depth %d: pots %.0f%%, slowest %d ms%n", d, 100 * sum[d] / tables, slowest[d] / 1000000);
        assertEquals(25, tables);
        assertTrue(sum[2] > sum[0]);
        assertTrue(sum[2] > 0.4 * tables);
    }

    @Test public void breaksBetterThanStraightOn() {
        double[] good = new double[2], lost = new double[2];
        long slowest = 0;
        int n = 400;
        for (int place = 0; place < 4; place++) {
            Match m = new Match(true, 0, new Random(place));
            Planner.Scene s = m.scene();
            s.cue = new double[] {250, 232 + (place - 1) * 30};
            s.target = new boolean[15];
            java.util.Arrays.fill(s.target, true);
            s.target[s.black] = false;
            long t = System.nanoTime();
            Planner.Shot shot = Planner.best(s, 2, 800);
            slowest = Math.max(slowest, System.nanoTime() - t);
            double[] near = s.balls.get(0);
            for (double[] b : s.balls) if (b[0] < near[0]) near = b;
            Planner.Shot plain = new Planner.Shot();
            plain.angle = Math.atan2(near[1] - s.cue[1], near[0] - s.cue[0]);
            plain.power = 0.95;
            good[0] += works(s, plain) / 4;
            good[1] += works(s, shot) / 4;
        }
        System.out.printf("break: straight on pots %.0f%%, chosen %.0f%%, slowest %d ms%n", 100 * good[0], 100 * good[1], slowest / 1000000);
        assertTrue(good[1] > good[0]);
    }
}
