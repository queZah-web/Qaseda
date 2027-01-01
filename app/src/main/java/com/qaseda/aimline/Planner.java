package com.qaseda.aimline;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Chooses the shot most certain to pot a ball, by trying candidates in {@link Sim}. */
final class Planner {
    /** What is on the table, in pixels. */
    static final class Scene {
        double left, top, right, bottom, r, maxSpeed;
        double[] cue;
        final List<double[]> balls = new ArrayList<>();
        /** Index in balls of the black ball, which is left for last; -1 if none. */
        int black = -1;
        /** Current cue direction, or null if it could not be seen. */
        double[] aim;
    }

    static final class Shot {
        double angle, power, score;
        /** Share of slightly-off versions of this shot that still pot cleanly, 0..1. */
        double safety;
    }

    private static final double[] POWERS = {0.15, 0.2, 0.27, 0.35, 0.45, 0.6, 0.8};
    /** Aim error in degrees and relative power error that a good shot has to survive. */
    private static final double[][] ERRORS = {
            {0.2, 0}, {-0.2, 0}, {0.5, 0}, {-0.5, 0}, {0, 0.15}, {0, -0.15}, {0.1, 0.07}, {-0.1, -0.07},
            {0.35, 0}, {-0.35, 0}};
    private static final double[] OFFSETS = {-0.8, -0.5, -0.3, -0.15, 0.15, 0.3, 0.5, 0.8};
    private static final int MAX_CANDIDATES = 14;

    private final Scene s;
    /** Copies of the table with every ball nudged by about a scanner error. */
    private static final int NUDGED = 5;

    private final double[][] all, pockets;
    private volatile Shot best;
    private final double[][][] nudged = new double[NUDGED][][];

    private Planner(Scene s) {
        this.s = s;
        all = new double[s.balls.size() + 1][];
        all[0] = s.cue;
        for (int i = 0; i < s.balls.size(); i++) all[i + 1] = s.balls.get(i);
        Random random = new Random(1);
        for (int k = 0; k < NUDGED; k++) {
            nudged[k] = new double[all.length][];
            for (int i = 0; i < all.length; i++) {
                nudged[k][i] = new double[] {all[i][0] + 0.02 * s.r * random.nextGaussian(),
                        all[i][1] + 0.02 * s.r * random.nextGaussian()};
            }
        }
        double mid = (s.left + s.right) / 2;
        pockets = new double[][] {{s.left, s.top}, {mid, s.top}, {s.right, s.top},
                {s.left, s.bottom}, {mid, s.bottom}, {s.right, s.bottom}};
    }

    /** @param lookAhead also weigh where the cue ball is left for the next shot */
    static Shot best(Scene s, boolean lookAhead) {
        return new Planner(s).search(lookAhead);
    }

    private Shot search(boolean lookAhead) {
        List<double[]> direct = new ArrayList<>();
        for (int b = 1; b < all.length; b++) {
            if (skip(b)) continue;
            for (double[] pocket : pockets) {
                double q = ease(s.cue, all, b, pocket, null);
                if (q > 0) direct.add(new double[] {angleTo(s.cue, all[b], pocket), q});
            }
        }
        direct.sort((a, b) -> Double.compare(b[1], a[1]));
        int n = Math.min(MAX_CANDIDATES, direct.size());
        List<double[]> tries = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            for (double power : POWERS) tries.add(new double[] {direct.get(i)[0], power});
        }
        rateAll(tries, lookAhead);
        if (best != null && (best.safety >= 0.99 || !lookAhead && best.safety >= 0.6)) return best;
        // Aiming slightly thick or thin often leaves more room for error than dead centre.
        tries.clear();
        for (int i = 0; i < n; i++) {
            for (double power : POWERS) {
                for (double off : OFFSETS) tries.add(new double[] {direct.get(i)[0] + Math.toRadians(off), power});
            }
        }
        rateAll(tries, lookAhead);
        if (best != null && best.safety >= 0.75) return best;
        // Nothing easy: look for banks, combinations and caroms in every direction.
        tries.clear();
        int directions = lookAhead ? 1080 : 360;
        for (int i = 0; i < directions; i++) {
            for (double power : new double[] {0.35, 0.55, 0.8}) {
                tries.add(new double[] {2 * Math.PI * i / directions, power});
            }
        }
        rateAll(tries, lookAhead);
        return best != null ? best : safe();
    }

    /** Tries angle,power pairs on all cores and keeps the best. */
    private void rateAll(List<double[]> tries, boolean lookAhead) {
        tries.parallelStream().forEach(t -> {
            Shot shot = rate(t[0], t[1], lookAhead, best);
            if (shot == null) return;
            synchronized (this) {
                if (best == null || shot.score > best.score) best = shot;
            }
        });
    }

    /**
     * Learns the game's real full-power speed: the one that best explains where the balls of a
     * finished shot came to rest. Returns the current belief unchanged if nothing explains it.
     */
    static double learnSpeed(Scene before, double angle, double power, Scene after) {
        Planner p = new Planner(before);
        double cap = 4 * before.r, bestError = Double.MAX_VALUE, best = before.maxSpeed;
        for (int i = -30; i <= 30; i++) {
            double speed = before.maxSpeed * Math.exp(i * 0.025);
            double[][] at = p.all.clone();
            for (Sim.Track t : Sim.run(before.left, before.top, before.right, before.bottom, before.r, p.all,
                    Math.cos(angle), Math.sin(angle), power * speed, 0, 0)) {
                at[t.ball] = t.pocketed ? null : t.end();
            }
            // Long chains of hits are unpredictable, so no single ball may dominate.
            double error = at[0] == null ? cap
                    : Math.min(cap, Math.hypot(at[0][0] - after.cue[0], at[0][1] - after.cue[1]));
            for (double[] b : after.balls) {
                double d = cap;
                for (int k = 1; k < at.length; k++) {
                    if (at[k] != null) d = Math.min(d, Math.hypot(at[k][0] - b[0], at[k][1] - b[1]));
                }
                error += d;
            }
            if (error < bestError) {
                bestError = error;
                best = speed;
            }
        }
        return bestError < 1.5 * cap ? best : before.maxSpeed;
    }

    private boolean skip(int ball) {
        return ball == s.black + 1 && s.balls.size() > 1;
    }

    private List<Sim.Track> play(double[][] balls, double angle, double power) {
        return Sim.run(s.left, s.top, s.right, s.bottom, s.r, balls, Math.cos(angle), Math.sin(angle),
                power * s.maxSpeed, 0, 0);
    }

    /** Balls potted, or -1 for a foul: the cue ball or an early black going down. */
    private int pots(List<Sim.Track> tracks) {
        int n = 0;
        for (Sim.Track t : tracks) {
            if (!t.pocketed) continue;
            if (t.ball == 0 || skip(t.ball)) return -1;
            n++;
        }
        return n;
    }

    /** Returns null for a shot that does not pot, or cannot beat the given one. */
    private Shot rate(double angle, double power, boolean lookAhead, Shot toBeat) {
        List<Sim.Track> tracks = play(all, angle, power);
        int pots = pots(tracks);
        if (pots <= 0) return null;
        int trials = ERRORS.length + NUDGED, good = trials;
        double extras = 0.3 * pots + (lookAhead ? 2 : 0) - 0.5 * power;
        for (int i = 0; i < trials; i++) {
            boolean ok = i < ERRORS.length
                    ? pots(play(all, angle + Math.toRadians(ERRORS[i][0]), Math.min(1, power * (1 + ERRORS[i][1])))) > 0
                    : pots(play(nudged[i - ERRORS.length], angle, power)) > 0;
            if (!ok) good--;
            if (toBeat != null && 10.0 * good / trials + extras <= toBeat.score) return null;
        }
        Shot shot = new Shot();
        shot.angle = angle;
        shot.power = power;
        shot.safety = (double) good / trials;
        shot.score = 10 * shot.safety + 0.3 * pots - 0.5 * power;
        if (lookAhead) shot.score += 2 * nextEase(tracks);
        return shot;
    }

    /** How easy the best following shot is, 0..1. */
    private double nextEase(List<Sim.Track> tracks) {
        double[][] after = all.clone();
        boolean[] gone = new boolean[all.length];
        for (Sim.Track t : tracks) {
            after[t.ball] = t.end();
            gone[t.ball] = t.pocketed;
        }
        double best = 0;
        boolean any = false;
        for (int b = 1; b < after.length; b++) {
            if (gone[b]) continue;
            any = true;
            for (double[] pocket : pockets) best = Math.max(best, ease(after[0], after, b, pocket, gone));
        }
        return any ? best : 1;
    }

    private double[] ghost(double[] ball, double[] pocket) {
        double dx = pocket[0] - ball[0], dy = pocket[1] - ball[1], d = Math.max(1e-6, Math.hypot(dx, dy));
        return new double[] {ball[0] - 2 * s.r * dx / d, ball[1] - 2 * s.r * dy / d};
    }

    private double angleTo(double[] cue, double[] ball, double[] pocket) {
        double[] g = ghost(ball, pocket);
        return Math.atan2(g[1] - cue[1], g[0] - cue[0]);
    }

    /** 0 if the pot is blocked or impossible, up to 1 for a tap-in. */
    private double ease(double[] cue, double[][] balls, int b, double[] pocket, boolean[] gone) {
        double[] g = ghost(balls[b], pocket);
        if (g[0] < s.left + s.r || g[0] > s.right - s.r || g[1] < s.top + s.r || g[1] > s.bottom - s.r) return 0;
        double d1 = Math.hypot(g[0] - cue[0], g[1] - cue[1]);
        double d2 = Math.hypot(pocket[0] - balls[b][0], pocket[1] - balls[b][1]);
        if (d1 < 1e-6 || d2 < 1e-6) return 0;
        double cut = ((g[0] - cue[0]) * (pocket[0] - balls[b][0])
                + (g[1] - cue[1]) * (pocket[1] - balls[b][1])) / (d1 * d2);
        if (cut < 0.2) return 0;
        // Side pockets only take balls that arrive reasonably square.
        if (Math.abs(pocket[0] - (s.left + s.right) / 2) < 1
                && Math.abs(pocket[1] - balls[b][1]) / d2 < 0.45) return 0;
        for (int i = 1; i < balls.length; i++) {
            if (i == b || gone != null && gone[i]) continue;
            if (near(balls[i], cue, g) < 2 * s.r || near(balls[i], balls[b], pocket) < 2 * s.r) return 0;
        }
        double w = s.right - s.left;
        return cut / ((1 + 2 * d1 / w) * (1 + 3 * d2 / w));
    }

    /** Distance from p to the segment a-b. */
    private static double near(double[] p, double[] a, double[] b) {
        double dx = b[0] - a[0], dy = b[1] - a[1];
        double t = ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / Math.max(1e-9, dx * dx + dy * dy);
        t = Math.max(0, Math.min(1, t));
        return Math.hypot(p[0] - a[0] - t * dx, p[1] - a[1] - t * dy);
    }

    /** No pot exists: hit something without losing the cue ball, leaving a good next shot. */
    private Shot safe() {
        Shot best = new Shot();
        best.score = -1;
        best.power = 0.5;
        double[] first = all[all.length > 1 ? 1 : 0];
        best.angle = Math.atan2(first[1] - s.cue[1], first[0] - s.cue[0]);
        for (int i = 0; i < 180; i++) {
            double angle = Math.PI * i / 90;
            List<Sim.Track> tracks = play(all, angle, 0.5);
            if (tracks.size() < 2 || pots(tracks) < 0) continue;
            double score = nextEase(tracks);
            if (score > best.score) {
                best.score = score;
                best.angle = angle;
            }
        }
        return best;
    }
}
