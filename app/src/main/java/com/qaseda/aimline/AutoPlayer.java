package com.qaseda.aimline;

import java.util.Random;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Plays shot after shot: wait until the balls rest, plan, turn the cue, check it, shoot.
 * It reaches the game only through {@link Port}, so tests can put a simulated game behind it.
 */
final class AutoPlayer {
    static final int NATURAL = 0, PRO = 1, PERFECT = 2;

    enum End { STOPPED, CLEARED, NO_PICTURE, NO_CUE_BALL, NOT_SHOOTING, CANNOT_AIM, TOUCHED }

    interface Port {
        /** Gives what is on screen now, or null if there is no picture. */
        void look(Consumer<Planner.Scene> then);
        /** Gives false if the drag was interrupted. */
        void drag(double[][] points, int ms, Consumer<Boolean> then);
        void later(long ms, Runnable then);
        void compute(Supplier<Planner.Shot> work, Consumer<Planner.Shot> then);
        /** Shows the chosen shot while "thinking". */
        void show(Planner.Scene scene, Planner.Shot shot);
        /** The game's full-power speed, worked out from how the last shot ended. */
        void learned(double maxSpeed);
        void ended(End why);
    }

    // Per level: aim error (degrees), power error, thinking time, drag time, accepted aim (degrees).
    private static final double[] AIM_ERROR = {0.7, 0.3, 0}, POWER_ERROR = {0.08, 0.04, 0};
    private static final int[] THINK = {3000, 1200, 250}, DRAG = {900, 500, 250};
    private static final double[] TOLERANCE = {0.4, 0.2, 0.12};
    /** Slow, normal, fast. */
    private static final double[] PACE = {1.7, 1, 0.45};
    private static final int MAX_AIM_TRIES = 7, MAX_IDLE_SHOTS = 2, SETTLE_LOOKS = 60;

    private final Port port;
    private final int level;
    private final double pace;
    /** Screen points where the power drag begins, and where it means full power. */
    private final double[] zero, full;
    private final Random random;
    private boolean over;
    private int idleShots;
    private Planner.Scene before;
    private double shotAngle, shotPower;
    /** Learned full-power speed; 0 until the first shot has been seen. */
    private double learned;

    AutoPlayer(Port port, int level, int speed, double[] zero, double[] full, Random random) {
        this.port = port;
        this.level = level;
        pace = PACE[speed];
        this.zero = zero;
        this.full = full;
        this.random = random;
    }

    void start() {
        settle(null, 0);
    }

    void stop() {
        end(End.STOPPED);
    }

    private void end(End why) {
        if (over) return;
        over = true;
        port.ended(why);
    }

    private void later(double ms, Runnable then) {
        port.later(Math.round(ms), () -> {
            if (!over) then.run();
        });
    }

    /** Two looks in a row that agree mean everything has stopped. */
    private void settle(Planner.Scene last, int looks) {
        port.look(now -> {
            if (over) return;
            if (now != null && now.cue != null && last != null && last.cue != null && same(last, now)) {
                resting(now);
            } else if (looks >= SETTLE_LOOKS) {
                end(now == null ? End.NO_PICTURE : End.NO_CUE_BALL);
            } else {
                later(300, () -> settle(now, looks + 1));
            }
        });
    }

    private static boolean same(Planner.Scene a, Planner.Scene b) {
        double slack = 0.25 * b.r;
        if (a.balls.size() != b.balls.size()
                || Math.hypot(a.cue[0] - b.cue[0], a.cue[1] - b.cue[1]) > slack) return false;
        for (double[] p : b.balls) {
            boolean found = false;
            for (double[] q : a.balls) found |= Math.hypot(p[0] - q[0], p[1] - q[1]) <= slack;
            if (!found) return false;
        }
        return true;
    }

    private void resting(Planner.Scene now) {
        if (now.balls.isEmpty()) {
            end(End.CLEARED);
            return;
        }
        if (before != null) {
            idleShots = same(before, now) ? idleShots + 1 : 0;
            if (idleShots >= MAX_IDLE_SHOTS) {
                end(End.NOT_SHOOTING);
                return;
            }
        }
        Planner.Scene last = before;
        before = now;
        if (learned > 0) now.maxSpeed = learned;
        port.compute(() -> {
            if (last != null && idleShots == 0) {
                // Move only part of the way, so one odd shot cannot spoil what was learned.
                double seen = Planner.learnSpeed(last, shotAngle, shotPower, now);
                now.maxSpeed = Math.sqrt(now.maxSpeed * seen);
            }
            return Planner.best(now, level != NATURAL);
        }, shot -> {
            if (over) return;
            if (last != null) {
                learned = now.maxSpeed;
                port.learned(learned);
            }
            port.show(now, shot);
            double angle = shot.angle + Math.toRadians(AIM_ERROR[level] * random.nextGaussian());
            double power = shot.power * (1 + POWER_ERROR[level] * random.nextGaussian());
            later(THINK[level] * pace * (0.75 + 0.5 * random.nextDouble()),
                    () -> aim(now, angle, Math.max(0.05, Math.min(1, power)), 0, 0, 1, Double.NaN));
        });
    }

    /**
     * Turns the cue and looks again until it points the right way. What a drag does differs per game
     * (the cue may follow the finger or turn by some fraction), so the response is measured.
     */
    private void aim(Planner.Scene s, double angle, double power, int tries,
            double sent, double gain, double previous) {
        boolean seen = s.aim != null;
        double at = seen ? Math.atan2(s.aim[1], s.aim[0]) : angle - 0.3;
        double off = turn(angle - at);
        if (seen && Math.abs(off) <= Math.toRadians(TOLERANCE[level])) {
            shoot(at, power);
            return;
        }
        if (!seen && tries >= 2) {
            // This game's cue is not recognisable: trust the drag, which ended on the target line.
            shoot(angle, power);
            return;
        }
        if (tries >= MAX_AIM_TRIES) {
            if (Math.abs(off) < Math.toRadians(1)) shoot(at, power);
            else end(End.CANNOT_AIM);
            return;
        }
        // Only a large turn tells the response reliably; small ones drown in measuring error.
        if (seen && !Double.isNaN(previous) && Math.abs(sent) > 0.03) {
            gain = Math.max(0.15, Math.min(4, turn(at - previous) / sent));
        }
        double by = Math.max(-Math.PI, Math.min(Math.PI, off / gain));
        double used = gain;
        port.drag(arc(s, at, by), (int) Math.max(120, DRAG[level] * pace), ok -> {
            if (over) return;
            if (!ok) {
                end(End.TOUCHED);
                return;
            }
            later(150, () -> port.look(next -> {
                if (over) return;
                if (next == null) {
                    end(End.NO_PICTURE);
                    return;
                }
                // Positions are kept from the resting picture; only the cue has changed.
                s.aim = next.aim;
                aim(s, angle, power, tries + 1, by, used, seen ? at : Double.NaN);
            }));
        });
    }

    private static double turn(double a) {
        return Math.atan2(Math.sin(a), Math.cos(a));
    }

    /** A drag around the cue ball, as wide as the cloth allows at both ends. */
    private static double[][] arc(Planner.Scene s, double from, double by) {
        double radius = Math.max(4 * s.r, Math.min(14 * s.r, Math.min(reach(s, from), reach(s, from + by))));
        int n = Math.max(6, (int) Math.ceil(Math.abs(by) / 0.1));
        double[][] pts = new double[n + 1][];
        for (int i = 0; i <= n; i++) {
            double a = from + by * i / n;
            pts[i] = new double[] {s.cue[0] + radius * Math.cos(a), s.cue[1] + radius * Math.sin(a)};
        }
        return pts;
    }

    private static double reach(Planner.Scene s, double a) {
        double dx = Math.cos(a), dy = Math.sin(a);
        double tx = dx > 0 ? (s.right - s.cue[0]) / dx : dx < 0 ? (s.left - s.cue[0]) / dx : 1e9;
        double ty = dy > 0 ? (s.bottom - s.cue[1]) / dy : dy < 0 ? (s.top - s.cue[1]) / dy : 1e9;
        return Math.min(tx, ty);
    }

    private void shoot(double angle, double power) {
        shotAngle = angle;
        shotPower = power;
        double[][] pull = new double[9][];
        for (int i = 0; i < pull.length; i++) {
            double k = power * i / (pull.length - 1);
            pull[i] = new double[] {zero[0] + (full[0] - zero[0]) * k, zero[1] + (full[1] - zero[1]) * k};
        }
        port.drag(pull, (int) Math.max(150, DRAG[level] * pace), ok -> {
            if (over) return;
            if (!ok) end(End.TOUCHED);
            else later(600, () -> settle(null, 0));
        });
    }
}
