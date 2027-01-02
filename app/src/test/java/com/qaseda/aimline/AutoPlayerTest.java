package com.qaseda.aimline;

import com.qaseda.engine.Planner;
import com.qaseda.engine.Sim;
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
    static final double[] ZERO = {60, 200}, FULL = {60, 500};
    private static final double[] SPIN = {1550, 300}, OPEN = {1550, 100}, CLOSE = {1550, 700};
    private static final double SPIN_RADIUS = 50;

    enum Style { FOLLOW, AWAY, TURN, BACKWARDS, SIDEWAYS, UPDOWN, STROKE, SLING }

    static class Game implements AutoPlayer.Port {
        final ArrayDeque<Runnable> queue = new ArrayDeque<>();
        final Random random;
        final Planner.Scene s = new Planner.Scene();
        double aim = 2;
        /** The cue turns by this much of the finger's turn; 0 means it points at the finger. */
        double gain = 0;
        /** Other ways for a finger to turn the cue, instead of the above. */
        Style style;
        /** How far a finger has to go before the game takes notice, in pixels, and whether it knows whole pixels only. */
        double slop;
        boolean whole;
        /** Share of the way still to go that is left after each 16 ms, as the cue glides after the finger. */
        double glide;
        private double wanted = Double.NaN;
        private long glidedAt;
        /** Touches on the table, and how far the cue was turned in all, in radians. */
        int turns;
        double turned;
        /** The game's real speed relative to what the player believes. */
        double realSpeed = 1;
        /** How lively the real cushions are. */
        final Sim.Physics real = new Sim.Physics();
        double realCurve = 1;
        /** Share of pictures in which the cue is not seen, or is read as pointing anywhere. */
        double unseen, wild;
        /** Marks on the cloth that look like balls. */
        final List<double[]> marks = new java.util.ArrayList<>();
        /** Shots that touched no ball, or a cushion first. */
        int whiffs, railFirst;
        double[] working;
        /** The cue is read as pointing the opposite way. */
        boolean misread;
        int cancel;
        boolean powerWorks = true, hideCue, hideBlack, neverBlack = true, popupOpen;
        int spinMode = AutoPlayer.SPIN_DIRECT;
        /** The game's real spin strength, and whether spin returns to the middle after a shot. */
        double realSpin = 1;
        boolean spinResets = true;
        double spinX, spinY;
        int spun, blackLost;
        double safety, speedGuess, spinGuess;
        String misses = "";
        int shots, pots, hits, scratches;
        long clock;
        AutoPlayer.End end;
        Planner.Scene learnt;
        String breaks = "";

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
            settleGlide();
            Planner.Scene c = new Planner.Scene();
            c.left = s.left;
            c.top = s.top;
            c.right = s.right;
            c.bottom = s.bottom;
            c.r = s.r;
            c.maxSpeed = s.maxSpeed;
            c.black = hideBlack ? -1 : s.black;
            // Roughly the scanner's precision.
            c.cue = blur(s.cue);
            for (double[] b : s.balls) c.balls.add(blur(b));
            for (double[] b : marks) c.balls.add(b.clone());
            double a = (misread ? Math.PI : 0) + aim + Math.toRadians(0.04 * random.nextGaussian());
            if (wild > 0 && random.nextDouble() < wild) a = 6.28 * random.nextDouble();
            if (!hideCue && !(unseen > 0 && random.nextDouble() < unseen)) c.aim = new double[] {Math.cos(a), Math.sin(a)};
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
            if (cancel > 0 && shots > 1) {
                cancel--;
                queue.add(() -> then.accept(false));
                return;
            }
            double[] a = p[0], b = p[p.length - 1];
            if (a[0] == ZERO[0]) {
                if (powerWorks) hit((b[1] - a[1]) / (FULL[1] - ZERO[1]));
            } else if (a[0] == SPIN[0]) {
                if (a[1] == OPEN[1]) popupOpen = true;
                else if (a[1] == CLOSE[1]) popupOpen = false;
                else {
                    assertTrue(spinMode == AutoPlayer.SPIN_DIRECT || popupOpen);
                    spinX = (b[0] - SPIN[0]) / SPIN_RADIUS / 0.92;
                    spinY = (SPIN[1] - b[1]) / SPIN_RADIUS / 0.92;
                    assertTrue(Math.hypot(spinX, spinY) <= 1);
                }
            } else if (style != null) {
                steer(p, ms);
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

        private void steer(double[][] path, int ms) {
            settleGlide();
            turns++;
            double was = Double.isNaN(wanted) ? aim : wanted;
            List<double[]> p = new java.util.ArrayList<>();
            // What comes in between, as often as a screen reports it.
            for (int i = 0; i < path.length; i++) {
                if (slop > 0 && p.isEmpty() && Math.hypot(path[i][0] - path[0][0], path[i][1] - path[0][1]) < slop) continue;
                p.add(whole ? new double[] {Math.round(path[i][0]), Math.round(path[i][1])} : path[i]);
            }
            if (p.isEmpty()) return;
            double[] a = p.get(0), b = p.get(p.size() - 1);
            double next = was;
            switch (style) {
                case FOLLOW: next = angle(b); break;
                case AWAY: next = angle(b) + Math.PI; break;
                case TURN: case BACKWARDS:
                    for (int i = 1; i < p.size(); i++) {
                        double d = angle(p.get(i)) - angle(p.get(i - 1));
                        next += (style == Style.TURN ? turnBy : -turnBy) * Math.atan2(Math.sin(d), Math.cos(d));
                    }
                    break;
                case SIDEWAYS: next += turnBy * (b[0] - a[0]) / 300; break;
                case UPDOWN: next += turnBy * (b[1] - a[1]) / 300; break;
                case STROKE: if (p.size() > 1) next = Math.atan2(b[1] - path[0][1], b[0] - path[0][0]); break;
                case SLING: if (p.size() > 1) next = Math.atan2(path[0][1] - b[1], path[0][0] - b[0]); break;
                default:
            }
            turned += Math.abs(Math.atan2(Math.sin(next - was), Math.cos(next - was)));
            if (glide > 0) {
                wanted = next;
                glidedAt = clock - ms / 4;
            } else {
                aim = next;
            }
        }

        double turnBy = 1;

        private void settleGlide() {
            if (Double.isNaN(wanted)) return;
            double left = Math.atan2(Math.sin(wanted - aim), Math.cos(wanted - aim)) * Math.pow(glide, (clock - glidedAt) / 16.0);
            aim = wanted - left;
            glidedAt = clock;
        }

        double angle(double[] p) {
            return Math.atan2(p[1] - s.cue[1], p[0] - s.cue[0]);
        }

        void hit(double power) {
            settleGlide();
            double[][] all = new double[s.balls.size() + 1][];
            all[0] = s.cue;
            for (int i = 1; i < all.length; i++) all[i] = s.balls.get(i - 1);
            Sim.Result result = Sim.play(s.left, s.top, s.right, s.bottom, s.r, all, Math.cos(aim), Math.sin(aim),
                    Math.pow(power, realCurve) * s.maxSpeed * realSpeed, spinX * realSpin, spinY * realSpin, false, real);
            List<Sim.Track> tracks = result.tracks;
            if (result.firstHit < 0) whiffs++;
            if (result.railsBeforeHit > 0) railFirst++;
            assertFalse(popupOpen);
            if (Math.hypot(spinX, spinY) > 0.1) spun++;
            if (spinResets) spinX = spinY = 0;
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
                    if (old == black) {
                        black = null;
                        if (neverBlack || !s.balls.isEmpty()) blackLost++;
                    }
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

        @Override public void doing(AutoPlayer.Step step) {
        }

        @Override public void powerWorks(double[] zero, double[] full) {
            working = zero;
        }

        @Override public long now() {
            return clock;
        }

        @Override public void learned(Planner.Scene game) {
            speedGuess = game.maxSpeed;
            spinGuess = game.spin;
            learnt = game;
        }

        String steering = "";

        @Override public void steered(String how) {
            steering = how;
        }

        @Override public void broke(String record) {
            breaks = record;
        }

        @Override public void ended(AutoPlayer.End why) {
            end = why;
        }

        AutoPlayer.Controls controls() {
            AutoPlayer.Controls c = new AutoPlayer.Controls();
            c.zero = ZERO;
            c.full = FULL;
            c.spinMode = spinMode;
            c.spinCenter = SPIN;
            c.spinEdge = new double[] {SPIN[0] + SPIN_RADIUS, SPIN[1]};
            c.spinOpen = OPEN;
            c.spinClose = CLOSE;
            return c;
        }

        Game play(int level, int speed) {
            new AutoPlayer(this, level, speed, controls(), neverBlack, 1, random).start();
            for (int i = 0; i < 20000 && end == null && !queue.isEmpty() && shots < 120; i++) queue.poll().run();
            return this;
        }
    }

    /** Plays racks and returns {share of shots that pot, seconds per shot, shots per rack}. */
    static double[] racks(int n, String name, int level, int speed, Consumer<Game> setup) {
        List<Game> games = IntStream.range(0, n).parallel().mapToObj(i -> {
            Game g = new Game(100 + i);
            setup.accept(g);
            return g.play(level, speed);
        }).collect(Collectors.toList());
        double shots = games.stream().mapToInt(g -> g.shots).sum(), hits = games.stream().mapToInt(g -> g.hits).sum();
        long clock = games.stream().mapToLong(g -> g.clock).sum();
        int scratches = games.stream().mapToInt(g -> g.scratches).sum();
        long cleared = games.stream().filter(g -> g.end == AutoPlayer.End.BLACK_LEFT).count();
        int spun = games.stream().mapToInt(g -> g.spun).sum(), black = games.stream().mapToInt(g -> g.blackLost).sum();
        double[] r = {hits / shots, clock / 1000.0 / shots, shots / n};
        System.out.printf("%s: pots %.1f%% of shots, %.1f shots/rack, %.1f s/shot, %d scratches, %d/%d cleared, "
                        + "spin on %.0f%%, black lost %d%n",
                name, 100 * r[0], r[2], r[1], scratches, cleared, n, 100 * spun / shots, black);
        assertEquals(0, black);
        assertEquals(n, cleared);
        return r;
    }

    /** A phone at its worst: cushions unlike ours, a cue not always seen or misread, marks that look like balls. */
    @Test public void neverShootsIntoEmptyCloth() {
        int shots = 0, whiffs = 0, rail = 0, hits = 0, black = 0;
        for (int level = AutoPlayer.PRO; level <= AutoPlayer.PERFECT; level++) {
            int of = level;
            List<Game> games = IntStream.range(0, 6).parallel().mapToObj(i -> {
                Game g = new Game(300 + i);
                g.real.rail = i % 2 == 0 ? 0.8 : 1.15;
                g.realSpeed = 0.85 + 0.06 * i;
                g.unseen = 0.25;
                g.wild = 0.06;
                if (i % 3 == 0) g.marks.add(new double[] {870, 300});
                g.spinMode = AutoPlayer.SPIN_OFF;
                return g.play(of, 2);
            }).collect(Collectors.toList());
            for (Game g : games) {
                shots += g.shots;
                whiffs += g.whiffs;
                rail += g.railFirst;
                hits += g.hits;
                black += g.blackLost;
            }
            System.out.println("rough, level " + level + ": " + games.stream().map(g -> g.end + " " + g.hits + "/" + g.shots).collect(Collectors.joining(", ")));
        }
        System.out.printf("rough: %d shots, %d pot, %d touch nothing, %d cushion first, %d black lost%n", shots, hits, whiffs, rail, black);
        assertTrue("whiffs " + whiffs + " of " + shots, whiffs <= 0.03 * shots);
    }

    @Test public void levelsDifferInSkill() {
        double natural = racks(5, "natural", AutoPlayer.NATURAL, 1, g -> { })[0];
        double pro = racks(5, "pro", AutoPlayer.PRO, 1, g -> { })[0];
        double perfect = racks(5, "perfect", AutoPlayer.PERFECT, 1, g -> { })[0];
        assertTrue(natural < pro && pro <= perfect + 0.03);
        assertTrue("perfect " + perfect, perfect > 0.94);
    }

    @Test public void copesWithOtherControlsAndWrongSpeedGuess() {
        assertTrue(racks(2, "perfect, cue turns half as far", AutoPlayer.PERFECT, 2, g -> g.gain = 0.5)[0] > 0.85);
        assertTrue(racks(2, "perfect, game 25% faster", AutoPlayer.PERFECT, 2, g -> g.realSpeed = 1.25)[0] > 0.85);
        assertTrue(racks(2, "perfect, game 25% slower", AutoPlayer.PERFECT, 2, g -> g.realSpeed = 0.75)[0] > 0.85);
    }

    @Test public void speedSettingChangesPace() {
        double slow = racks(2, "pro slow", AutoPlayer.PRO, 0, g -> { })[1], fast = racks(3, "pro fast", AutoPlayer.PRO, 2, g -> { })[1];
        assertTrue(slow > 1.3 * fast);
    }

    @Test public void spinHelpsAndSurvivesOtherSpinRules() {
        assertTrue(racks(2, "perfect, popup spin that stays set, half strength", AutoPlayer.PERFECT, 2, g -> {
            g.spinMode = AutoPlayer.SPIN_POPUP;
            g.spinResets = false;
            g.realSpin = 0.5;
        })[0] > 0.85);
        assertTrue(racks(2, "perfect, no spin", AutoPlayer.PERFECT, 2, g -> g.spinMode = AutoPlayer.SPIN_OFF)[0] > 0.85);
    }

    @Test public void learnsThatSpinDoesNothing() {
        Game g = new Game(8);
        g.realSpin = 0;
        g.play(AutoPlayer.PERFECT, 2);
        assertEquals(AutoPlayer.End.BLACK_LEFT, g.end);
        assertTrue("guess " + g.spinGuess + " after " + g.spun, g.spun == 0 || g.spinGuess < 0.9);
    }

    @Test public void playsGamesWithoutABlackBall() {
        Game g = new Game(9);
        g.s.black = -1;
        assertEquals(AutoPlayer.End.CLEARED, g.play(AutoPlayer.PERFECT, 2).end);
    }

    @Test public void findsThePowerControlByTrying() {
        Game g = new Game(11);
        AutoPlayer.Controls c = g.controls();
        c.others.add(new double[][] {{1700, 200}, {1700, 500}});
        c.others.add(new double[][] {c.zero, c.full});
        c.zero = new double[] {30, 200};
        c.full = new double[] {30, 500};
        new AutoPlayer(g, AutoPlayer.PERFECT, 2, c, true, 1, new Random(1)).start();
        for (int i = 0; i < 20000 && g.end == null; i++) g.queue.poll().run();
        assertEquals(AutoPlayer.End.BLACK_LEFT, g.end);
        assertArrayEquals(ZERO, g.working, 0);
    }

    @Test public void noticesACueReadBackwards() {
        Game g = new Game(12);
        g.misread = true;
        g.gain = 0.7;
        assertEquals(AutoPlayer.End.BLACK_LEFT, g.play(AutoPlayer.PERFECT, 2).end);
        assertTrue("shots " + g.shots, g.shots < 24);
    }

    /** No power control: pulling back from the cue ball and letting go shoots, as any touch does. */
    private static final class Slingshot extends Game {
        int taps;

        Slingshot(long seed) {
            super(seed);
            hideCue = true;
            spinMode = AutoPlayer.SPIN_OFF;
        }

        @Override public void drag(double[][] p, int ms, Consumer<Boolean> then) {
            clock += ms;
            double[] b = p[p.length - 1];
            if (p[0][0] != ZERO[0]) {
                aim = Math.atan2(s.cue[1] - b[1], s.cue[0] - b[0]);
                hit(Math.min(1, Math.hypot(b[0] - s.cue[0], b[1] - s.cue[1]) / (0.3 * (s.right - s.left))));
            }
            queue.add(() -> then.accept(true));
        }
    }

    @Test public void worksOutGamesThatShootByPullingBack() {
        Slingshot g = new Slingshot(5);
        g.play(AutoPlayer.PERFECT, 2);
        assertEquals(AutoPlayer.End.BLACK_LEFT, g.end);
        assertNull(g.working);
        assertTrue("shots " + g.shots, g.shots < 40);
    }

    @Test public void goesOnAfterABriefInterruption() {
        Game g = new Game(13);
        g.cancel = 2;
        assertEquals(AutoPlayer.End.BLACK_LEFT, g.play(AutoPlayer.PERFECT, 2).end);
        g = new Game(13);
        g.cancel = 3;
        assertEquals(AutoPlayer.End.TOUCHED, g.play(AutoPlayer.PERFECT, 2).end);
    }

    @Test public void potsTheBlackLastWhenAllowed() {
        Game g = new Game(10);
        g.neverBlack = false;
        assertEquals(AutoPlayer.End.CLEARED, g.play(AutoPlayer.PERFECT, 2).end);
        assertEquals(0, g.blackLost);
    }

    /** The same rack game after game, in a game unlike ours: what has potted before is played again. */
    @Test public void breaksBetterWithEachGame() {
        int games = 16, rounds = 6;
        int[] pots = new int[games];
        IntStream.range(0, rounds).parallel().forEach(round -> {
            Random r = new Random(round);
            Sim.Physics real = new Sim.Physics();
            real.rail = 0.9 + 0.3 * r.nextDouble();
            real.ball = 0.95 + 0.05 * r.nextDouble();
            double strength = 0.9 + 0.3 * r.nextDouble();
            String record = "";
            for (int g = 0; g < games; g++) {
                Planner.Scene s = new Planner.Scene();
                s.right = 1153;
                s.bottom = 536;
                s.r = 20;
                s.maxSpeed = 3.2;
                s.cue = new double[] {288, 268};
                for (int row = 0; row < 5; row++) {
                    for (int i = 0; i <= row; i++) s.balls.add(new double[] {830 + row * 35.2, 268 + (i - row / 2.0) * 40.6});
                }
                s.black = 4;
                Breaks b = new Breaks(record);
                Planner.Shot shot = b.choose(Planner.breaks(s, 400));
                double[][] all = new double[16][];
                all[0] = s.cue;
                for (int i = 1; i < 16; i++) all[i] = s.balls.get(i - 1);
                double a = shot.angle + Math.toRadians(0.02 * r.nextGaussian());
                int down = 0;
                for (Sim.Track t : Sim.play(0, 0, 1153, 536, 20, all, Math.cos(a), Math.sin(a), shot.power * 3.2 * strength, 0, 0, false, real).tracks) {
                    if (t.pocketed) down += t.ball == 0 || t.ball == 5 ? -9 : 1;
                }
                b.ended(down < 0 ? -1 : down > 0 ? 1 : 0);
                record = b.toString();
                if (down > 0) synchronized (pots) {
                    pots[g]++;
                }
            }
        });
        int early = 0, late = 0;
        for (int g = 0; g < games; g++) {
            if (g < 4) early += pots[g];
            if (g >= games - 8) late += pots[g];
        }
        System.out.printf("break pots: first 4 games %d/%d, last 8 %d/%d%n", early, 4 * rounds, late, 8 * rounds);
        assertTrue(late / 8.0 > early / 4.0);
    }

    /** However a game turns its cue, it is found out in a shot or two, and then one touch is mostly enough. */
    @Test public void learnsHowTheCueFollowsTheFinger() {
        steer(new Object[][] {{Style.FOLLOW, 1.0, 0.0, 0.0}, {Style.FOLLOW, 1.0, 0.0, 0.85}, {Style.AWAY, 1.0, 0.0, 0.0}, {Style.STROKE, 1.0, 24.0, 0.0}, {Style.SLING, 1.0, 0.0, 0.0}});
    }

    @Test public void learnsHowTheCueIsTurned() {
        steer(new Object[][] {{Style.TURN, 1.0, 24.0, 0.0}, {Style.TURN, 0.4, 24.0, 0.0}, {Style.TURN, 1.0, 24.0, 0.85}, {Style.BACKWARDS, 1.0, 0.0, 0.0}, {Style.SIDEWAYS, 1.0, 24.0, 0.0},
                {Style.UPDOWN, -0.7, 24.0, 0.0}});
    }

    private static void steer(Object[][] kinds) {
        StringBuilder bad = new StringBuilder();
        for (Object[] k : kinds) {
            List<Game> games = IntStream.range(0, 4).parallel().mapToObj(i -> {
                Game g = new Game(i);
                g.style = (Style) k[0];
                g.turnBy = (double) k[1];
                g.slop = (double) k[2];
                g.glide = (double) k[3];
                g.whole = true;
                return g.play(AutoPlayer.PERFECT, 2);
            }).collect(Collectors.toList());
            int shots = 0, pots = 0, turns = 0, whiffs = 0, done = 0;
            double turned = 0, time = 0;
            for (Game g : games) {
                shots += g.shots;
                pots += g.hits;
                turns += g.turns;
                whiffs += g.whiffs;
                turned += g.turned;
                time += g.clock;
                if (g.end == AutoPlayer.End.BLACK_LEFT) done++;
            }
            for (Game g : games) if (g.end != AutoPlayer.End.BLACK_LEFT) System.out.println("steer ended " + g.end + " knowing " + g.steering);
            System.out.printf("steer %s x%.1f slop %.0f glide %.2f: %d of 4 cleared, %d shots, %d potted, %d touch nothing, %.1f touches and %.0f degrees a shot, %.1f s a shot%n",
                    k[0], (double) k[1], (double) k[2], (double) k[3], done, shots, pots, whiffs, (double) turns / Math.max(1, shots),
                    Math.toDegrees(turned) / Math.max(1, shots), time / 1000 / Math.max(1, shots));
            if (done < 4 || turns > 2.6 * shots || pots < 0.8 * shots) bad.append(k[0]).append(k[1]).append(' ');
        }
        assertEquals("", bad.toString());
    }

    /** A game whose power, cushions and balls all behave unlike ours. */
    @Test public void learnsAnotherGamesPhysics() {
        double[] share = racks(6, "perfect, foreign physics", AutoPlayer.PERFECT, 2, g -> {
            g.realSpeed = 1.1;
            g.realCurve = 1.5;
            g.real.rail = 1.2;
            g.real.along = 0.88;
            g.real.ball = 0.95;
            g.spinMode = AutoPlayer.SPIN_OFF;
            foreign.add(g);
        });
        for (Game g : foreign) {
            System.out.printf("learnt speed %.2f (3.52) curve %.2f (1.5) rail %.2f (1.2) along %.2f (0.88) ball %.2f (0.95)%n", g.learnt.maxSpeed,
                    g.learnt.curve, g.learnt.physics.rail, g.learnt.physics.along, g.learnt.physics.ball);
        }
        assertTrue("pots " + share[0], share[0] > 0.85);
        double curve = foreign.stream().mapToDouble(g -> g.learnt.curve).average().orElse(0);
        assertEquals(1.5, curve, 0.25);
    }

    private final java.util.Queue<Game> foreign = new java.util.concurrent.ConcurrentLinkedQueue<>();

    @Test public void learnsTheGamesSpeed() {
        Game g = new Game(5);
        g.realSpeed = 1.3;
        g.play(AutoPlayer.PERFECT, 2);
        // Shots are chosen to survive being 15% too hard or soft, so 10% is close enough.
        assertEquals(1.3 * 3.2, g.speedGuess, 0.416);
    }

    @Test public void stopsWhenPowerDragDoesNothing() {
        Game g = new Game(1);
        g.powerWorks = false;
        assertEquals(AutoPlayer.End.NOT_SHOOTING, g.play(AutoPlayer.PERFECT, 2).end);
    }

    @Test public void stillPlaysWhenTheCueCannotBeSeen() {
        Game g = new Game(2);
        g.hideCue = true;
        assertEquals(AutoPlayer.End.BLACK_LEFT, g.play(AutoPlayer.PERFECT, 2).end);
    }

    @Test public void stopsWhenTold() {
        Game g = new Game(3);
        AutoPlayer p = new AutoPlayer(g, 2, 2, g.controls(), true, 1, new Random(1));
        p.start();
        p.stop();
        while (!g.queue.isEmpty()) g.queue.poll().run();
        assertEquals(AutoPlayer.End.STOPPED, g.end);
        assertEquals(0, g.shots);
    }
}
