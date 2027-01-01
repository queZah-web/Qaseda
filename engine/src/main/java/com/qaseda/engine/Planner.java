package com.qaseda.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Chooses the shot most certain to pot a ball, by trying candidates in {@link Sim}. */
public final class Planner {
    /** What is on the table, in pixels. */
    public static final class Scene {
        public double left, top, right, bottom, r, maxSpeed;
        public double[] cue;
        public final List<double[]> balls = new ArrayList<>();
        /** Index in balls of the black ball; -1 if none. It is never potted while others remain. */
        public int black = -1;
        /**
         * Which balls may be hit first and potted, by index in balls; null means all but the black.
         * Once none of them is left, the black is the target.
         */
        public boolean[] target;
        /** Do not pot the black even when it is the only ball left. */
        public boolean neverBlack;
        /** Strength of the game's spin relative to {@link Sim}; 0 when spin cannot be used. */
        public double spin;
        /** Current cue direction, or null if it could not be seen. */
        public double[] aim;
        /** Whether this is a match whose display could be read, and if so whether it is our turn. */
        public boolean match, myTurn;
        /** Our balls in a match: 0 while undecided, 1 for solids, 2 for stripes. */
        public int group;
        /** In a match, which of balls are striped. */
        public boolean[] stripe;
    }

    public static final class Shot {
        public double angle, power, spinX, spinY, score;
        /** Where everything would come to rest. */
        private Scene after;
        /** Share of slightly-off versions of this shot that still pot cleanly, 0..1. */
        public double safety;
    }

    private static final double[] POWERS = {0.15, 0.2, 0.27, 0.35, 0.45, 0.6, 0.8};
    /** Aim error in degrees and relative power error that a good shot has to survive. */
    private static final double[][] ERRORS = {
            {0.2, 0}, {-0.2, 0}, {0.5, 0}, {-0.5, 0}, {0, 0.15}, {0, -0.15}, {0.1, 0.07}, {-0.1, -0.07},
            {0.35, 0}, {-0.35, 0}};
    private static final double[] OFFSETS = {-0.8, -0.5, -0.3, -0.15, 0.15, 0.3, 0.5, 0.8};
    /** Bigger misses, in degrees. Surviving them is a bonus that favours the simplest pot. */
    private static final double[] BIG_ERRORS = {0.8, -0.8, 1.3, -1.3};
    private static final double[][] SPINS = {{0, 0.5}, {0, 0.9}, {0, -0.5}, {0, -0.9},
            {0.7, 0}, {-0.7, 0}, {0.5, 0.5}, {-0.5, 0.5}, {0.5, -0.5}, {-0.5, -0.5}};
    /** Relative spin and power errors a spin shot has to survive. */
    private static final double[][] SPIN_ERRORS = {{0.35, 0}, {-0.35, 0}, {0.2, 0.08}, {-0.2, -0.08},
            {0.2, -0.08}, {-0.2, 0.08}};
    /** Random variations a shot must survive without sinking the black, which loses the game. */
    private static final int BLACK_CHECKS = 60;
    private static final int MAX_CANDIDATES = 14;

    private final Scene s;
    /** Copies of the table with every ball nudged by about a scanner error. */
    private static final int NUDGED = 5;

    private final double[][] all, pockets;
    /** Best shots so far, best first. */
    private final List<Shot> top = new ArrayList<>();
    private int keep = 1;
    private long deadline, budget;
    private static final long patience = 1500000000L;
    private volatile double floor = -1e9;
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

    /**
     * @param depth 0: just pot something; 1: also leave an easy next shot;
     *              2: play out the best shots and compare the real next shots they leave
     */
    public static Shot best(Scene s, int depth) {
        return new Planner(s).search(depth);
    }

    /** As above, settling for the best shot found once this much time has passed. */
    public static Shot best(Scene s, int depth, int budgetMs) {
        Planner p = new Planner(s);
        p.budget = budgetMs * 1000000L;
        p.deadline = System.nanoTime() + p.budget;
        return p.search(depth);
    }

    /** With something to play already found, time is up; with nothing, twice the time is allowed. */
    private boolean late() {
        long over = System.nanoTime() - deadline;
        return deadline != 0 && over > 0 && (!top.isEmpty() || over > Math.min(patience, budget));
    }

    private Shot search(int depth) {
        if (racked(s)) return breakUp();
        keep = depth == 2 ? 10 : depth == 1 ? 6 : 1;
        List<double[]> direct = direct();
        rateAll(straight(direct), depth);
        if (safety() < (depth > 0 ? 0.99 : 0.6)) {
            // Aiming slightly thick or thin often leaves more room for error than dead centre.
            List<double[]> tries = new ArrayList<>();
            for (double[] t : straight(direct)) {
                for (double off : OFFSETS) tries.add(new double[] {t[0] + Math.toRadians(off), t[1], 0, 0});
            }
            rateAll(tries, depth);
        }
        if (depth > 0) addSpin(depth);
        if (safety() < 0.75) {
            // Nothing easy: look for banks, combinations and caroms in every direction.
            List<double[]> tries = new ArrayList<>();
            int directions = depth > 0 ? 1080 : 360;
            for (int i = 0; i < directions; i++) {
                for (double power : new double[] {0.35, 0.55, 0.8}) {
                    tries.add(new double[] {2 * Math.PI * i / directions, power, 0, 0});
                }
            }
            rateAll(tries, depth);
            if (depth > 0) addSpin(depth);
        }
        if (top.isEmpty()) return safe();
        if (depth == 2) {
            top.parallelStream().forEach(t -> {
                if (!late()) t.score += 4 * followUp(t.after);
            });
            top.sort((a, b) -> Double.compare(b.score, a.score));
        }
        return top.get(0);
    }

    /** Whether the balls still stand together as a game begins. */
    public static boolean racked(Scene s) {
        int n = s.balls.size();
        if (n < 14 && n != 9) return false;
        double l = 1e9, t = 1e9, r = -1e9, b = -1e9;
        for (double[] p : s.balls) {
            l = Math.min(l, p[0]);
            r = Math.max(r, p[0]);
            t = Math.min(t, p[1]);
            b = Math.max(b, p[1]);
        }
        return r - l < 11 * s.r && b - t < 11 * s.r && (n != 9 || Math.min(r - l, b - t) < 7 * s.r);
    }

    /** Hard and straight at the nearest ball; there is nothing to work out. */
    private Shot breakUp() {
        double[] near = s.balls.get(0);
        for (double[] b : s.balls) {
            if (Math.hypot(b[0] - s.cue[0], b[1] - s.cue[1]) < Math.hypot(near[0] - s.cue[0], near[1] - s.cue[1])) near = b;
        }
        Shot shot = new Shot();
        shot.angle = Math.atan2(near[1] - s.cue[1], near[0] - s.cue[0]);
        shot.power = 0.95;
        return shot;
    }

    /** Whether a shot pots as it should, also when it comes out a little to either side. */
    public static boolean pots(Scene s, double angle, double power, double spinX, double spinY) {
        Planner p = new Planner(s);
        for (double off : new double[] {0, 0.005, -0.005}) {
            if (p.pots(p.play(p.all, angle + off, power, spinX, spinY)) <= 0) return false;
        }
        return true;
    }

    /** Index in balls of the first ball this shot reaches, or -1 if it reaches none. */
    public static int reaches(Scene s, double angle, double power) {
        Planner p = new Planner(s);
        return Math.max(0, p.play(p.all, angle, power, 0, 0).firstHit) - 1;
    }

    /** How safely the next ball can be potted from here, 0..1. */
    private static double followUp(Scene after) {
        if (after.balls.size() <= (after.black < 0 || !after.neverBlack ? 0 : 1)) return 1;
        Planner next = new Planner(after);
        next.rateAll(next.straight(next.direct()), 0);
        return next.safety();
    }

    /** Aim angles for the unobstructed pots, easiest first. */
    private List<double[]> direct() {
        List<double[]> out = new ArrayList<>();
        for (int b = 1; b < all.length; b++) {
            if (skip(b)) continue;
            for (double[] pocket : pockets) {
                double q = ease(s.cue, all, b, pocket, null);
                if (q > 0) out.add(new double[] {angleTo(s.cue, all[b], pocket), q});
            }
        }
        out.sort((a, b) -> Double.compare(b[1], a[1]));
        return out.subList(0, Math.min(MAX_CANDIDATES, out.size()));
    }

    private static List<double[]> straight(List<double[]> direct) {
        List<double[]> out = new ArrayList<>();
        for (double[] d : direct) for (double power : POWERS) out.add(new double[] {d[0], power, 0, 0});
        return out;
    }

    /** Varies the best shots with spin, which changes where the cue ball ends up. */
    private void addSpin(int depth) {
        if (s.spin < 0.15) return;
        List<double[]> tries = new ArrayList<>();
        for (Shot t : top) {
            if (t.spinX != 0 || t.spinY != 0) continue;
            for (double[] spin : SPINS) tries.add(new double[] {t.angle, t.power, spin[0], spin[1]});
        }
        rateAll(tries, depth);
    }

    private double safety() {
        return top.isEmpty() ? 0 : top.get(0).safety;
    }

    /** Tries angle, power, spinX, spinY sets on all cores and keeps the best. */
    private void rateAll(List<double[]> tries, int depth) {
        // In order, as the likeliest come first and time may run out.
        java.util.concurrent.atomic.AtomicInteger next = new java.util.concurrent.atomic.AtomicInteger();
        java.util.stream.IntStream.range(0, tries.size()).parallel().forEach(any -> {
            if (late()) return;
            Shot shot = rate(tries.get(next.getAndIncrement()), depth > 0);
            if (shot == null) return;
            synchronized (this) {
                int at = 0;
                while (at < top.size() && top.get(at).score >= shot.score) at++;
                top.add(at, shot);
                if (top.size() > keep) top.remove(keep);
                if (top.size() == keep) floor = top.get(keep - 1).score;
            }
        });
    }

    /**
     * Learns how hard the game really hits and spins: the full-power speed and spin strength that
     * best explain where the balls of a finished shot came to rest. Returns {speed, spin},
     * or null if nothing explains it.
     */
    public static double[] learn(Scene before, double angle, double power, double spinX, double spinY, Scene after) {
        Planner p = new Planner(before);
        double cap = 4 * before.r;
        boolean spun = before.spin > 0 && Math.hypot(spinX, spinY) > 0.1;
        List<double[]> guesses = new ArrayList<>();
        for (int i = -30; i <= 30; i++) {
            double speed = before.maxSpeed * Math.exp(i * 0.025);
            if (!spun) guesses.add(new double[] {speed, before.spin, 0});
            else for (double k = 0; k <= 1.81; k += 0.2) guesses.add(new double[] {speed, k, 0});
        }
        guesses.parallelStream().forEach(g -> {
            double[][] at = p.all.clone();
            for (Sim.Track t : Sim.run(before.left, before.top, before.right, before.bottom, before.r, p.all,
                    Math.cos(angle), Math.sin(angle), power * g[0], spinX * g[1], spinY * g[1])) {
                at[t.ball] = t.pocketed ? null : t.end();
            }
            // Long chains of hits are unpredictable, so no single ball may dominate.
            g[2] = at[0] == null ? cap
                    : Math.min(cap, Math.hypot(at[0][0] - after.cue[0], at[0][1] - after.cue[1]));
            for (double[] b : after.balls) {
                double d = cap;
                for (int k = 1; k < at.length; k++) {
                    if (at[k] != null) d = Math.min(d, Math.hypot(at[k][0] - b[0], at[k][1] - b[1]));
                }
                g[2] += d;
            }
        });
        for (double[] g : guesses) {
            // Several speeds can explain one shot equally well; then the one nearest to what earlier
            // shots taught is right.
            g[2] += 2 * before.r * Math.abs(Math.log(g[0] / before.maxSpeed))
                    + 0.5 * before.r * Math.abs(g[1] - before.spin);
        }
        double[] best = guesses.get(0);
        for (double[] g : guesses) if (g[2] < best[2]) best = g;
        return best[2] < cap ? best : null;
    }

    private boolean skip(int ball) {
        if (s.target != null) return !(ball == s.black + 1 ? blackNext() : s.target[ball - 1]);
        return s.black >= 0 && ball == s.black + 1 && (s.neverBlack || s.balls.size() > 1);
    }

    /** With set targets: whether they are all gone, so the black is on. */
    private boolean blackNext() {
        for (int i = 0; i < s.target.length; i++) if (s.target[i] && i != s.black) return false;
        return true;
    }

    private boolean isBlack(int ball) {
        return s.black >= 0 && ball == s.black + 1;
    }

    private Sim.Result play(double[][] balls, double angle, double power, double spinX, double spinY) {
        return Sim.play(s.left, s.top, s.right, s.bottom, s.r, balls, Math.cos(angle), Math.sin(angle),
                Math.min(1, power) * s.maxSpeed, spinX * s.spin, spinY * s.spin, false);
    }

    /** Balls usefully potted; -1 for a foul, -2 if the black goes down in a way that loses. */
    private int pots(Sim.Result result) {
        int n = 0;
        boolean foul = s.target != null && (result.firstHit < 0 || skip(result.firstHit)), black = false;
        for (Sim.Track t : result.tracks) {
            if (!t.pocketed) continue;
            if (t.ball == 0) {
                foul = true;
            } else if (isBlack(t.ball)) {
                if (skip(t.ball)) return -2;
                black = s.target != null;
                n++;
            } else if (!skip(t.ball)) {
                n++;
            }
        }
        return foul ? black ? -2 : -1 : n;
    }

    /** Returns null for a shot that does not pot, or cannot make the list. */
    private Shot rate(double[] t, boolean lookAhead) {
        double angle = t[0], power = t[1], sx = t[2], sy = t[3];
        Sim.Result tracks = play(all, angle, power, sx, sy);
        int pots = pots(tracks);
        if (pots <= 0) return null;
        boolean spun = sx != 0 || sy != 0;
        int trials = ERRORS.length + NUDGED + (spun ? SPIN_ERRORS.length : 0), good = trials;
        // Spin has to earn its place: it adds a step and one more thing that can differ.
        double extras = 0.3 * pots - 0.5 * power - (spun ? 0.7 : 0);
        double most = extras + (lookAhead ? 3 : 1);
        boolean nearBlack = touchesBlack(tracks);
        for (int i = 0; i < trials; i++) {
            Sim.Result varied;
            if (i < ERRORS.length) {
                varied = play(all, angle + Math.toRadians(ERRORS[i][0]), power * (1 + ERRORS[i][1]), sx, sy);
            } else if (i < ERRORS.length + NUDGED) {
                varied = play(nudged[i - ERRORS.length], angle, power, sx, sy);
            } else {
                double[] e = SPIN_ERRORS[i - ERRORS.length - NUDGED];
                varied = play(all, angle, power * (1 + e[1]), sx * (1 + e[0]), sy * (1 + e[0]));
            }
            int got = pots(varied);
            nearBlack |= touchesBlack(varied);
            if (got == -2) return null;
            if (got <= 0) good--;
            if (10.0 * good / trials + most <= floor) return null;
        }
        Shot shot = new Shot();
        shot.angle = angle;
        shot.power = power;
        shot.spinX = sx;
        shot.spinY = sy;
        shot.safety = Math.max(0, (double) good / trials);
        shot.score = 10.0 * good / trials + extras;
        for (double e : BIG_ERRORS) {
            int got = pots(play(all, angle + Math.toRadians(e), power, sx, sy));
            if (got == -2) return null;
            if (got > 0) shot.score += 1.0 / BIG_ERRORS.length;
        }
        if (shot.score + (lookAhead ? 2 : 0) <= floor || sinksBlack(t, nearBlack ? BLACK_CHECKS : 10)) return null;
        if (lookAhead) {
            shot.score += 2 * nextEase(tracks.tracks, false);
            shot.after = after(tracks.tracks);
        }
        return shot;
    }

    /** Whether this shot, played roughly like this, could lose the game by sinking the black. */
    public static boolean risksBlack(Scene s, double angle, double power, double spinX, double spinY) {
        return new Planner(s).sinksBlack(new double[] {angle, power, spinX, spinY}, 25);
    }

    /**
     * Whether the black could go down if the shot comes out somewhat different from planned.
     * Stops early once that many variations never reached the black.
     */
    private boolean sinksBlack(double[] t, int untouchedChecks) {
        if (s.black < 0 || !skip(s.black + 1)) return false;
        Random random = new Random(7);
        double[][] balls = new double[all.length][];
        boolean touched = false;
        for (int k = 0; k < BLACK_CHECKS; k++) {
            for (int i = 0; i < all.length; i++) {
                balls[i] = new double[] {all[i][0] + 0.02 * s.r * random.nextGaussian(),
                        all[i][1] + 0.02 * s.r * random.nextGaussian()};
            }
            double spin = 1 + 0.3 * random.nextGaussian();
            Sim.Result tracks = play(balls, t[0] + Math.toRadians(0.3 * random.nextGaussian()),
                    t[1] * (1 + 0.12 * random.nextGaussian()), t[2] * spin, t[3] * spin);
            if (pots(tracks) == -2) return true;
            // The black was never reached: a few variations are enough to trust that.
            for (Sim.Track track : tracks.tracks) {
                if (track.ball != s.black + 1) continue;
                touched = true;
                // Passing close by a pocket is too close: the real game will differ a little.
                for (double[] p : track.points) if (pocketDistance(p) < 4 * s.r) return true;
            }
            if (!touched && k >= untouchedChecks) return false;
        }
        return false;
    }

    private boolean touchesBlack(Sim.Result result) {
        for (Sim.Track t : result.tracks) if (t.ball == s.black + 1 && s.black >= 0) return true;
        return false;
    }

    private double pocketDistance(double[] p) {
        double d = Double.MAX_VALUE;
        for (double[] pocket : pockets) d = Math.min(d, Math.hypot(p[0] - pocket[0], p[1] - pocket[1]));
        return d;
    }

    private Scene after(List<Sim.Track> tracks) {
        Scene a = new Scene();
        a.left = s.left;
        a.top = s.top;
        a.right = s.right;
        a.bottom = s.bottom;
        a.r = s.r;
        a.maxSpeed = s.maxSpeed;
        a.neverBlack = s.neverBlack;
        if (s.target != null) a.target = new boolean[0];
        double[][] at = all.clone();
        for (Sim.Track t : tracks) at[t.ball] = t.pocketed ? null : t.end();
        a.cue = at[0];
        for (int i = 1; i < at.length; i++) {
            if (at[i] == null) continue;
            if (i == s.black + 1) a.black = a.balls.size();
            a.balls.add(at[i]);
            if (s.target != null) {
                a.target = java.util.Arrays.copyOf(a.target, a.target.length + 1);
                a.target[a.target.length - 1] = s.target[i - 1];
            }
        }
        return a;
    }

    /** How easy the best following shot is, 0..1, for this player or for the opponent. */
    private double nextEase(List<Sim.Track> tracks, boolean opponent) {
        double[][] after = all.clone();
        boolean[] gone = new boolean[all.length];
        for (Sim.Track t : tracks) {
            after[t.ball] = t.end();
            gone[t.ball] = t.pocketed;
        }
        double best = 0;
        boolean any = false;
        for (int b = 1; b < after.length; b++) {
            if (gone[b] || isBlack(b) || (opponent ? !skip(b) : skip(b))) continue;
            any = true;
            for (double[] pocket : pockets) best = Math.max(best, ease(after[0], after, b, pocket, gone));
        }
        if (any) return best;
        int black = s.black + 1;
        if (s.black < 0 || gone[black] || s.neverBlack) return 1;
        for (double[] pocket : pockets) best = Math.max(best, ease(after[0], after, black, pocket, gone));
        return best;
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

    /** Chance, 0..1, that the easiest pot from here offers; quick enough to compare many places. */
    public static double ease(Scene s) {
        List<double[]> direct = new Planner(s).direct();
        return direct.isEmpty() ? 0 : direct.get(0)[1];
    }

    /** No pot exists: play legally, leaving the opponent (or, alone, the next shot) as it suits us. */
    private Shot safe() {
        Shot best = new Shot();
        best.score = -10;
        best.power = 0.5;
        double[] first = s.cue;
        for (int b = 1; b < all.length; b++) if (first == s.cue || !skip(b)) first = all[b];
        best.angle = Math.atan2(first[1] - s.cue[1], first[0] - s.cue[0]);
        for (int i = 0; i < 720; i++) {
            // Spread over all directions from the start, in case time runs out.
            double angle = Math.PI * (i * 7 % 720) / 360;
            if (best.score > -10 && late()) break;
            for (double power : new double[] {0.25, 0.5, 0.8}) {
                Sim.Result result = play(all, angle, power, 0, 0);
                if (result.firstHit < 0 || pots(result) < 0 || s.target != null && !result.railAfterHit) continue;
                double score = s.target == null ? nextEase(result.tracks, false) : -nextEase(result.tracks, true);
                if (score <= best.score || sinksBlack(new double[] {angle, power, 0, 0}, 25)) continue;
                best.score = score;
                best.angle = angle;
                best.power = power;
            }
        }
        return best;
    }
}
