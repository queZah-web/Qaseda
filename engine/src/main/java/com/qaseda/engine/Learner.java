package com.qaseda.engine;

import java.util.ArrayList;
import java.util.List;

/**
 * Works out a game's own physics from where the balls of our last shots came to rest: how hard it
 * hits, how its power grows, how its cushions and balls bounce. One shot could be explained in many
 * ways; several together hardly.
 */
public final class Learner {
    private static final class Lesson {
        double left, top, right, bottom, r, angle, power, spinX, spinY;
        double[][] balls;
        double[] cue;
        List<double[]> after;
    }

    private static final int KEEP = 10;
    /** Speed, curve, cushion across and along, ball, spin, side spin: how far each usually strays, and its limits. */
    private static final double[] SPREAD = {0.35, 0.35, 0.2, 0.15, 0.06, 0.6, 0.5};
    private static final double[] LOW = {0.5, 0.4, 0.55, 0.6, 0.85, 0, 0.2}, HIGH = {10, 2.5, 1.25, 1, 1.04, 2, 2.5};

    private final List<Lesson> lessons = new ArrayList<>();
    /** What was believed before the first lesson. */
    private double[] first;

    /** Notes a shot of ours that nobody has played since. */
    public void add(Planner.Scene before, double angle, double power, double spinX, double spinY, Planner.Scene after) {
        // How a rack breaks says little, being ruled by gaps too small to see.
        if (Planner.racked(before) || after.cue == null) return;
        Lesson l = new Lesson();
        l.left = before.left;
        l.top = before.top;
        l.right = before.right;
        l.bottom = before.bottom;
        l.r = before.r;
        l.angle = angle;
        l.power = power;
        l.spinX = spinX;
        l.spinY = spinY;
        l.balls = new double[before.balls.size() + 1][];
        l.balls[0] = before.cue;
        for (int i = 1; i < l.balls.length; i++) l.balls[i] = before.balls.get(i - 1);
        l.cue = after.cue;
        l.after = new ArrayList<>(after.balls);
        lessons.add(l);
        if (lessons.size() > KEEP) lessons.remove(0);
    }

    /** What was noted was wrong. */
    public void forget() {
        lessons.clear();
    }

    public int size() {
        return lessons.size();
    }

    /** Sets what fits all remembered shots best, starting from what this scene holds now. */
    public void fit(Planner.Scene s, int budgetMs) {
        if (lessons.isEmpty()) return;
        long deadline = System.nanoTime() + budgetMs * 1000000L;
        pocket = s.physics.pocket;
        double[] at = {s.maxSpeed, s.curve, s.physics.rail, s.physics.along, s.physics.ball, s.spin, s.physics.side};
        if (first == null) first = at.clone();
        double best = misfit(at);
        boolean spun = false;
        for (Lesson l : lessons) spun |= Math.hypot(l.spinX, l.spinY) > 0.1;
        // The speed explains most, so it is looked for far and wide before anything fine.
        for (int i = -24; i <= 24; i++) {
            double[] t = at.clone();
            t[0] = first[0] * Math.exp(0.03 * i);
            double m = misfit(t);
            if (m < best) {
                best = m;
                at = t;
            }
        }
        // So does how spin works: what is a little off may fit worse than what is far off.
        for (int i = 0; spun && i <= 10; i++) {
            for (double side : new double[] {0.25, 0.5, 0.75, 1, 1.5}) {
                for (double hard = -0.1; hard < 0.15 && System.nanoTime() < deadline; hard += 0.1) {
                    double[] t = at.clone();
                    t[0] *= Math.exp(hard);
                    t[5] = 0.2 * i;
                    t[6] = side;
                    double m = misfit(t);
                    if (m < best) {
                        best = m;
                        at = t;
                    }
                }
            }
        }
        for (double step = 0.16; step > 0.008; step /= 2) {
            for (int round = 0; round < 2; round++) {
                boolean better = false;
                for (int k = 0; k < at.length; k++) {
                    if (k >= 5 && !spun) continue;
                    for (int way = -1; way <= 1; way += 2) {
                        if (System.nanoTime() > deadline) break;
                        double[] t = at.clone();
                        double by = way * step * Math.min(1, SPREAD[k] / 0.2);
                        t[k] = Math.max(LOW[k], Math.min(HIGH[k], k == 5 ? t[k] + 2 * by : t[k] * Math.exp(by)));
                        // Harder with a steeper curve is the same for middling shots, so both go together.
                        if (k == 1) t[0] *= Math.exp(by * 0.7);
                        double m = misfit(t);
                        if (m < best) {
                            best = m;
                            at = t;
                            better = true;
                        }
                    }
                }
                if (!better) break;
            }
        }
        s.maxSpeed = at[0];
        s.curve = at[1];
        s.physics = physics(at);
        s.spin = at[5];
    }

    /** Not learned, only kept. */
    private double pocket;

    private Sim.Physics physics(double[] at) {
        Sim.Physics p = new Sim.Physics();
        p.pocket = pocket;
        p.rail = at[2];
        p.along = at[3];
        p.ball = at[4];
        p.side = at[6];
        return p;
    }

    /** Distance in ball radii between where the balls lay and where they would have, over all lessons. */
    private double misfit(double[] at) {
        Sim.Physics physics = physics(at);
        double sum = lessons.parallelStream().mapToDouble(l -> {
            double[][] end = l.balls.clone();
            for (Sim.Track t : Sim.play(l.left, l.top, l.right, l.bottom, l.r, l.balls, Math.cos(l.angle), Math.sin(l.angle),
                    Math.pow(l.power, at[1]) * at[0], l.spinX * at[5], l.spinY * at[5], false, physics).tracks) {
                end[t.ball] = t.pocketed ? null : t.end();
            }
            // Long chains of hits are unpredictable, so no single ball and no single shot may dominate.
            double d = far(end[0], l.cue, l.r);
            for (double[] b : l.after) {
                double near = 4;
                for (int k = 1; k < end.length; k++) near = Math.min(near, far(end[k], b, l.r));
                d += near;
            }
            return Math.min(12, d);
        }).sum();
        for (int k = 0; k < at.length; k++) {
            double off = k == 5 ? at[k] - first[k] : Math.log(at[k] / (k == 0 ? first[k] : 1));
            sum += 0.5 * off * off / (SPREAD[k] * SPREAD[k]);
        }
        return sum;
    }

    private static double far(double[] a, double[] b, double r) {
        return a == null ? 4 : Math.min(4, Math.hypot(a[0] - b[0], a[1] - b[1]) / r);
    }
}
