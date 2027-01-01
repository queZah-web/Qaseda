package com.qaseda.aimline;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Plays whole racks against a simulated game that is only reachable by looking and dragging. */
public class AutoPlayerTest {
    private static final double[] ZERO = {60, 200}, FULL = {60, 500};

    private static final class Game implements AutoPlayer.Port {
        final ArrayDeque<Runnable> queue = new ArrayDeque<>();
        final Random random;
        final Planner.Scene s = new Planner.Scene();
        double aim = 2;
        /** The cue turns by this much of the finger's turn; 0 means it points at the finger. */
        double gain = 0;
        /** The game's real speed relative to what the player believes. */
        double realSpeed = 1;
        boolean powerWorks = true, hideCue;
        double safety, speedGuess;
        String misses = "";
        int shots, pots, hits, scratches;
        long clock;
        AutoPlayer.End end;

        Game(long seed) {
            random = new Random(seed);
            s.left = 280;
            s.top = 220;
            s.right = 1460;
            s.bottom = 795;
            s.r = 20;
            s.maxSpeed = 3.2;
            s.cue = new double[] {500, 480};
            while (s.balls.size() < 15) {
                double[] p = {320 + 1100 * random.nextDouble(), 260 + 490 * random.nextDouble()};
                boolean free = Math.hypot(p[0] - 500, p[1] - 480) > 45;
                for (double[] q : s.balls) free &= Math.hypot(p[0] - q[0], p[1] - q[1]) > 42;
                if (free) s.balls.add(p);
            }
            s.black = 7;
        }

        Planner.Scene copy() {
            Planner.Scene c = new Planner.Scene();
            c.left = s.left;
            c.top = s.top;
            c.right = s.right;
            c.bottom = s.bottom;
            c.r = s.r;
            c.maxSpeed = s.maxSpeed;
            c.black = s.black;
            // Roughly the scanner's precision.
            c.cue = blur(s.cue);
            for (double[] b : s.balls) c.balls.add(blur(b));
            double a = aim + Math.toRadians(0.04 * random.nextGaussian());
            if (!hideCue) c.aim = new double[] {Math.cos(a), Math.sin(a)};
            return c;
        }

        double[] blur(double[] p) {
            return new double[] {p[0] + 0.25 * random.nextGaussian(), p[1] + 0.25 * random.nextGaussian()};
        }

        @Override public void look(Consumer<Planner.Scene> then) {
            queue.add(() -> then.accept(copy()));
        }

        @Override public void drag(double[][] p, int ms, Consumer<Boolean> then) {
            clock += ms;
            double[] a = p[0], b = p[p.length - 1];
            if (a[0] == ZERO[0]) {
                if (powerWorks) hit((b[1] - a[1]) / (FULL[1] - ZERO[1]));
            } else if (gain == 0) {
                aim = angle(b);
            } else {
                for (int i = 1; i < p.length; i++) {
                    double d = angle(p[i]) - angle(p[i - 1]);
                    aim += gain * Math.atan2(Math.sin(d), Math.cos(d));
                }
            }
            queue.add(() -> then.accept(true));
        }

        double angle(double[] p) {
            return Math.atan2(p[1] - s.cue[1], p[0] - s.cue[0]);
        }

        void hit(double power) {
            double[][] all = new double[s.balls.size() + 1][];
            all[0] = s.cue;
            for (int i = 1; i < all.length; i++) all[i] = s.balls.get(i - 1);
            List<Sim.Track> tracks = Sim.run(s.left, s.top, s.right, s.bottom, s.r, all,
                    Math.cos(aim), Math.sin(aim), power * s.maxSpeed * realSpeed, 0, 0);
            shots++;
            int potted = 0;
            double[] black = s.black < 0 ? null : s.balls.get(s.black);
            for (Sim.Track t : tracks) {
                if (t.ball == 0) {
                    if (t.pocketed) scratches++;
                    s.cue = t.pocketed ? new double[] {575, 507} : t.end();
                    continue;
                }
                double[] old = all[t.ball];
                int at = s.balls.indexOf(old);
                if (t.pocketed) {
                    s.balls.remove(at);
                    potted++;
                    if (old == black) black = null;
                } else {
                    s.balls.set(at, t.end());
                    if (old == black) black = t.end();
                }
            }
            s.black = black == null ? -1 : s.balls.indexOf(black);
            pots += potted;
            if (potted > 0) hits++;
            else misses += String.format(" %.2f@%d", safety, s.balls.size());
        }

        @Override public void later(long ms, Runnable then) {
            clock += ms;
            queue.add(then);
        }

        @Override public void compute(Supplier<Planner.Shot> work, Consumer<Planner.Shot> then) {
            queue.add(() -> then.accept(work.get()));
        }

        @Override public void show(Planner.Scene scene, Planner.Shot shot) {
            safety = shot.safety;
        }

        @Override public void learned(double maxSpeed) {
            speedGuess = maxSpeed;
        }

        @Override public void ended(AutoPlayer.End why) {
            end = why;
        }

        Game play(int level, int speed) {
            new AutoPlayer(this, level, speed, ZERO, FULL, random).start();
            for (int i = 0; i < 20000 && end == null && !queue.isEmpty() && shots < 120; i++) queue.poll().run();
            return this;
        }
    }

    /** Plays racks and returns {share of shots that pot, seconds per shot, shots per rack}. */
    static double[] racks(int n, String name, int level, int speed, double gain, double realSpeed) {
        List<Game> games = IntStream.range(0, n).parallel().mapToObj(i -> {
            Game g = new Game(100 + i);
            g.gain = gain;
            g.realSpeed = realSpeed;
            return g.play(level, speed);
        }).collect(Collectors.toList());
        double shots = games.stream().mapToInt(g -> g.shots).sum(), hits = games.stream().mapToInt(g -> g.hits).sum();
        long clock = games.stream().mapToLong(g -> g.clock).sum();
        int scratches = games.stream().mapToInt(g -> g.scratches).sum();
        long cleared = games.stream().filter(g -> g.end == AutoPlayer.End.CLEARED).count();
        double[] r = {hits / shots, clock / 1000.0 / shots, shots / n};
        System.out.printf("%s: pots %.1f%% of shots, %.1f shots/rack, %.1f s/shot, %d scratches, %d/%d cleared%n",
                name, 100 * r[0], r[2], r[1], scratches, cleared, n);
        assertEquals(n, cleared);
        return r;
    }

    @Test public void levelsDifferInSkill() {
        double natural = racks(12, "natural", AutoPlayer.NATURAL, 1, 0, 1)[0];
        double pro = racks(12, "pro", AutoPlayer.PRO, 1, 0, 1)[0];
        double perfect = racks(12, "perfect", AutoPlayer.PERFECT, 1, 0, 1)[0];
        assertTrue(natural < pro && pro <= perfect + 0.02);
        assertTrue("perfect " + perfect, perfect > 0.94);
    }

    @Test public void copesWithOtherControlsAndWrongSpeedGuess() {
        assertTrue(racks(6, "perfect, cue turns half as far", AutoPlayer.PERFECT, 2, 0.5, 1)[0] > 0.9);
        assertTrue(racks(6, "perfect, game 25% faster", AutoPlayer.PERFECT, 2, 0, 1.25)[0] > 0.85);
        assertTrue(racks(6, "perfect, game 25% slower", AutoPlayer.PERFECT, 2, 0, 0.75)[0] > 0.85);
    }

    @Test public void speedSettingChangesPace() {
        double slow = racks(3, "pro slow", AutoPlayer.PRO, 0, 0, 1)[1], fast = racks(3, "pro fast", AutoPlayer.PRO, 2, 0, 1)[1];
        assertTrue(slow > 1.3 * fast);
    }

    @Test public void learnsTheGamesSpeed() {
        Game g = new Game(5);
        g.realSpeed = 1.3;
        g.play(AutoPlayer.PERFECT, 2);
        assertEquals(1.3 * 3.2, g.speedGuess, 0.25);
    }

    @Test public void stopsWhenPowerDragDoesNothing() {
        Game g = new Game(1);
        g.powerWorks = false;
        assertEquals(AutoPlayer.End.NOT_SHOOTING, g.play(AutoPlayer.PERFECT, 2).end);
    }

    @Test public void stillPlaysWhenTheCueCannotBeSeen() {
        Game g = new Game(2);
        g.hideCue = true;
        assertEquals(AutoPlayer.End.CLEARED, g.play(AutoPlayer.PERFECT, 2).end);
    }

    @Test public void stopsWhenTold() {
        Game g = new Game(3);
        AutoPlayer p = new AutoPlayer(g, 2, 2, ZERO, FULL, new Random(1));
        p.start();
        p.stop();
        while (!g.queue.isEmpty()) g.queue.poll().run();
        assertEquals(AutoPlayer.End.STOPPED, g.end);
        assertEquals(0, g.shots);
    }
}
