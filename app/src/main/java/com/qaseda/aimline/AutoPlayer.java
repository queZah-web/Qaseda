package com.qaseda.aimline;

import com.qaseda.engine.Planner;
import com.qaseda.engine.Sim;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Plays shot after shot: wait until the balls rest, plan, turn the cue, check it, shoot.
 * It reaches the game only through {@link Port}, so tests can put a simulated game behind it.
 */
final class AutoPlayer {
    static final int NATURAL = 0, PRO = 1, PERFECT = 2;

    enum End { STOPPED, CLEARED, NO_PICTURE, NO_CUE_BALL, NOT_SHOOTING, CANNOT_AIM, TOUCHED, BLACK_LEFT, NO_BLACK, NO_TURN }

    enum Step { LOOKING, WAITING, THINKING, AIMING, SHOOTING }

    /** Which balls are ours: worked out from the game, as told by the user, or every ball (no opponent). */
    static final int MINE_AUTO = 0, MINE_SOLIDS = 1, MINE_STRIPES = 2, MINE_ALL = 3;

    static final int SPIN_OFF = 0, SPIN_DIRECT = 1, SPIN_POPUP = 2;

    /** Where the game's controls are on screen. */
    static final class Controls {
        /** Where the power drag begins, and where it means full power; null to pull back from the cue ball. */
        double[] zero, full;
        /** Other places the power control may be, each {zero, full}; tried when a shot does nothing. */
        List<double[][]> others = new ArrayList<>();
        int spinMode = SPIN_OFF;
        int mine = MINE_AUTO;
        /** Whether the power control is known to be right: shown by the user, or it has worked before. */
        boolean sure;
        /** The spin ball's centre and right edge; in a popup, also what opens and closes it. */
        double[] spinCenter, spinEdge, spinOpen, spinClose;
    }

    interface Port {
        /** Gives what is on screen now, or null if there is no picture. */
        void look(Consumer<Planner.Scene> then);
        /** Gives false if the drag was interrupted. */
        void drag(double[][] points, int ms, Consumer<Boolean> then);
        void later(long ms, Runnable then);
        void compute(Supplier<Planner.Shot> work, Consumer<Planner.Shot> then);
        /** Shows the chosen shot while "thinking". */
        void show(Planner.Scene scene, Planner.Shot shot);
        /** The game's full-power speed, worked out from how the last shot ended. Also its spin strength. */
        void learned(double maxSpeed, double spin);
        long now();
        void doing(Step step);
        /** A drag between these two places did shoot; null for pulling back from the cue ball. */
        void powerWorks(double[] zero, double[] full);
        void ended(End why);
    }

    // Per level: aim error (degrees), power error, thinking time, drag time, accepted aim (degrees).
    private static final double[] AIM_ERROR = {0.7, 0.3, 0}, POWER_ERROR = {0.08, 0.04, 0};
    private static final int[] THINK = {3000, 1200, 250}, DRAG = {900, 500, 250};
    private static final double[] TOLERANCE = {0.25, 0.2, 0.12};
    /** Slow, normal, fast. */
    private static final double[] PACE = {1.7, 1, 0.45};
    /** Long enough to see the chosen lines before the cue moves. */
    private static final int[] SHOW_MS = {300, 200, 40};
    /** Pause between looks, and the time allowed for working out a shot. */
    private static final int[] LOOK_MS = {220, 120, 30}, BUDGET_MS = {3000, 1800, 800};
    private static final int MAX_AIM_TRIES = 7, MAX_IDLE_SHOTS = 3, MAX_CANCELS = 3, MAX_LOST_AIMS = 4, SETTLE_LOOKS = 60;
    /** In a match, looks that must agree: the turn changes a moment after the balls stop. */
    private static final int MATCH_AGREE = 3, MAX_WAITS = 450;

    private final Port port;
    private final int level;
    private final double pace;
    private final int speedSetting;
    private final Controls controls;
    private final boolean neverBlack;
    private final Random random;
    private boolean over;
    private int idleShots;
    private Planner.Scene before;
    private double shotAngle;
    private Planner.Shot shot;
    private double shotPower;
    /** The angle and power to play, human error included. */
    private double[] played;
    /** Learned full-power speed; 0 until the first shot has been seen. */
    private double speed;
    private double spin;
    private boolean spinSet;
    private int blackLooks, emptyLooks;
    private boolean blackSeen;
    private int lessons;
    /** Looks spent waiting for the opponent, and whether they have played since our last shot. */
    private int waits;
    private boolean opponentPlayed;
    /** Our group as worked out from our own shots, for when the display does not show it. */
    private int ownGroup;
    private boolean atBlack;
    /** Whether an unchanged table has been looked at again after a pause. */
    private boolean rechecked;
    /** Drags in a row that were cut off, and shots in a row whose aim could not be confirmed. */
    private int cancels, lostAims;
    /** Whether the cue has turned out to point the other way from how it is read. */
    private boolean reversed;
    private boolean aimSeen;
    /** Power places tried since a shot last worked. */
    private int tried;
    /** Whether a touch on the table shoots as it lifts, away from where the finger pulled. */
    private boolean slingshot;
    /** While the display says it is the opponent's turn: the table as first seen, and when. */
    private Planner.Scene idleTable;
    private long idleSince;
    /** Whether we are playing although the display says it is not our turn, and whether that proved right. */
    private boolean forced, turnWrong;
    private static final int STUCK_MS = 12000, RIVAL_MS = 8000;
    /** How much the cue turns per turn of the finger, as measured so far. */
    private double response = 1, measured = 1;
    /** The table as it last came to rest, and whether the shot since then was ours. */
    private Planner.Scene rest;
    private boolean ourShot;
    /** Without a display to read: the table we left to the opponent, since when, and how long to wait. */
    private Planner.Scene left;
    private long leftSince;
    private double patience = RIVAL_MS;
    /** Whether we are playing because the opponent did not. */
    private boolean impatient;
    /** How our last shot ended, kept to learn from while the opponent plays. */
    private Planner.Scene outcome;
    /** What the last shot should have hit first, and balls that stayed put although hit: likely not balls. */
    private double[] aimedAt;
    private final List<double[]> doubted = new ArrayList<>();

    AutoPlayer(Port port, int level, int speed, Controls controls, boolean neverBlack,
            double spin, Random random) {
        this.port = port;
        this.level = level;
        pace = PACE[speed];
        speedSetting = speed;
        this.controls = controls;
        slingshot = controls.zero == null;
        this.neverBlack = neverBlack;
        this.spin = controls.spinMode == SPIN_OFF ? 0 : spin;
        this.random = random;
    }

    void start() {
        settle(null, 0, 0);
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

    private void look(Consumer<Planner.Scene> then) {
        port.look(s -> {
            if (over) return;
            if (s != null && s.aim != null && reversed) s.aim = new double[] {-s.aim[0], -s.aim[1]};
            then.accept(s);
        });
    }

    /** Two looks in a row that agree mean everything has stopped. */
    private void settle(Planner.Scene last, int looks, int agreed) {
        look(now -> {
            if (now != null && odd(now) && ++oddLooks < 8) {
                // Most likely a message over the table: wait until it is gone.
                later(150, () -> settle(null, looks, 0));
                return;
            }
            // It did not go away, so it is another game after all.
            restarted = now != null && oddLooks >= 8 && now.balls.size() > rest(now) + 2;
            if (now != null && !odd(now)) oddLooks = 0;
            if (now != null && now.match && !now.myTurn && !turnWrong && !stuck(now)) {
                // What goes down meanwhile tells whose balls are whose.
                if (now.cue != null && last != null && last.cue != null && same(last, now)) rested(now);
                opponentPlayed = true;
                port.doing(Step.WAITING);
                if (++waits > MAX_WAITS) end(End.NO_TURN);
                else later(300, () -> settle(now, 0, 0));
                return;
            }
            if (now != null && now.cue != null && last != null && last.cue != null
                    && (same(last, now) || looks > 12 && nearly(last, now))) {
                if (now.match && agreed + 1 < MATCH_AGREE && turnMayEnd(now)) {
                    later(Math.max(100, LOOK_MS[speedSetting]), () -> settle(now, looks + 1, agreed + 1));
                } else {
                    waits = 0;
                    if (!rivalsTurn(now)) resting(now);
                }
            } else if (looks >= SETTLE_LOOKS) {
                end(now == null ? End.NO_PICTURE : End.NO_CUE_BALL);
            } else {
                later(LOOK_MS[speedSetting], () -> settle(now, looks + 1, 0));
            }
        });
    }

    /** Balls never become more during a game; only a new one brings them all back. */
    private boolean odd(Planner.Scene now) {
        int n = now.balls.size();
        return n > 15 || rest != null && n > rest.balls.size() && !Planner.racked(now);
    }

    private int oddLooks;
    private boolean restarted;

    private int rest(Planner.Scene now) {
        return rest == null ? now.balls.size() : rest.balls.size();
    }

    private boolean newGame(Planner.Scene now) {
        return restarted || Planner.racked(now);
    }

    /** Whether someone has played: that moves the cue ball and at least one other. */
    private static boolean played(Planner.Scene a, Planner.Scene b) {
        if (Math.hypot(a.cue[0] - b.cue[0], a.cue[1] - b.cue[1]) <= 0.25 * b.r) return false;
        for (double[] p : a.balls) {
            boolean there = false;
            for (double[] q : b.balls) there |= Math.hypot(p[0] - q[0], p[1] - q[1]) <= 0.25 * b.r;
            if (!there) return true;
        }
        return false;
    }

    /** The display changes a moment after the balls stop, so it is given time where it may change. */
    private boolean turnMayEnd(Planner.Scene now) {
        return ourShot && (rest == null || now.balls.size() >= rest.balls.size());
    }

    /** Whether the rules of eight-ball apply, as far as can be told. */
    private boolean rules(Planner.Scene s) {
        return controls.mine != MINE_ALL && (s.match || s.stripe != null);
    }

    /**
     * For games whose display cannot be read: leaves the table to the opponent after a shot that did not
     * pot one of ours, until they have played. Returns false when it is our turn.
     */
    private boolean rivalsTurn(Planner.Scene now) {
        if (left == null) return false;
        if (!played(left, now)) {
            if (port.now() - leftSince < patience) {
                port.doing(Step.WAITING);
                later(200, () -> settle(null, 0, 0));
                return true;
            }
            // Perhaps there is none, or the rules differ.
            left = null;
            impatient = true;
            return false;
        }
        patience = RIVAL_MS;
        opponentPlayed = true;
        int had = left.balls.size(), theirs = ownGroup == 0 ? 0 : count(left, ownGroup == 1) - count(now, ownGroup == 1);
        rested(now);
        boolean again = now.balls.size() < had && (ownGroup == 0 || theirs > 0);
        left = again ? now : null;
        leftSince = port.now();
        if (again) later(200, () -> settle(null, 0, 0));
        return again;
    }

    /** Notes the table at rest: on an open table, what went down shows which balls are whose. */
    private void rested(Planner.Scene now) {
        Planner.Scene was = rest;
        boolean ours = ourShot;
        rest = now;
        ourShot = false;
        if (was == null || now.stripe == null || was.stripe == null) return;
        if (newGame(now)) {
            ownGroup = 0;
            doubted.clear();
            return;
        }
        int stripes = count(was, true) - count(now, true), solids = count(was, false) - count(now, false);
        // After the break the table is still open in most games, but the kind that fell is allowed in all.
        if ((ownGroup == 0 || groupFromBreak) && stripes >= 0 && solids >= 0 && (stripes == 0) != (solids == 0)) {
            ownGroup = ours == stripes > 0 ? 2 : 1;
            groupFromBreak = Planner.racked(was);
        }
    }

    private boolean groupFromBreak;

    /** An opponent who never moves is no opponent: the display has been misread, so it is worth a try. */
    private boolean stuck(Planner.Scene now) {
        if (forced) return true;
        if (now.cue == null) return false;
        if (idleTable == null || !same(idleTable, now)) {
            idleTable = now;
            idleSince = port.now();
        }
        forced = port.now() - idleSince > STUCK_MS;
        return forced;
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

    /** For games where something on the table never stops moving: most balls are where they were. */
    private static boolean nearly(Planner.Scene a, Planner.Scene b) {
        if (Math.hypot(a.cue[0] - b.cue[0], a.cue[1] - b.cue[1]) > 0.25 * b.r) return false;
        int still = 0;
        for (double[] p : b.balls) {
            for (double[] q : a.balls) {
                if (Math.hypot(p[0] - q[0], p[1] - q[1]) <= 0.25 * b.r) {
                    still++;
                    break;
                }
            }
        }
        return still >= 0.75 * Math.max(a.balls.size(), b.balls.size());
    }

    private void resting(Planner.Scene now) {
        if (now.black < 0 && before != null && before.black >= 0) {
            // Recognise a black ball that has not moved even if this picture of it is unclear.
            double[] was = before.balls.get(before.black);
            for (int i = 0; i < now.balls.size(); i++) {
                double[] p = now.balls.get(i);
                if (Math.hypot(p[0] - was[0], p[1] - was[1]) < 0.3 * now.r) now.black = i;
            }
        }
        if (now.balls.isEmpty() || rules(now) && atBlack && now.black < 0) {
            // One ball can be missed in a picture or two, so look again before calling it over.
            if (++emptyLooks >= 4) end(End.CLEARED);
            else later(250, () -> settle(null, 0, 0));
            return;
        }
        emptyLooks = 0;
        // In a match the black has to go down in the end, but never before its time.
        if (neverBlack || rules(now)) {
            // Playing on without knowing which ball is the black could lose the game.
            if (now.black < 0) {
                if (++blackLooks < 5) {
                    later(300, () -> settle(null, 0, 0));
                    return;
                }
                if (blackSeen) {
                    end(End.NO_BLACK);
                    return;
                }
                // Never seen one: a game without a black ball, such as nine-ball.
            } else {
                blackLooks = 0;
                blackSeen = true;
            }
            if (now.black >= 0 && !rules(now) && now.balls.size() == 1) {
                end(End.BLACK_LEFT);
                return;
            }
        }
        if (before != null) {
            // Any real shot moves the cue ball.
            boolean idle = Math.hypot(before.cue[0] - now.cue[0], before.cue[1] - now.cue[1]) <= 0.25 * now.r && !opponentPlayed;
            if (impatient && outcome == null && ourShot) {
                impatient = false;
                if (idle) {
                    // It was not our turn after all.
                    ourShot = false;
                    left = now;
                    leftSince = port.now();
                    later(200, () -> settle(null, 0, 0));
                    return;
                }
                if (mismatch(now, shotAngle) < 1.5 * now.r) patience = Math.max(1200, patience / 2);
            }
            if (forced) {
                forced = false;
                idleTable = null;
                if (!idle && mismatch(now, shotAngle) < 1.5 * now.r) turnWrong = true;
                if (idle) {
                    // It really was not our turn.
                    before = null;
                    later(400, () -> settle(null, 0, 0));
                    return;
                }
            }
            if (idle && !rechecked) {
                // It may be an opponent's turn that could not be recognised: give them time.
                rechecked = true;
                port.doing(Step.WAITING);
                later(2500, () -> settle(null, 0, 0));
                return;
            }
            rechecked = false;
            idleShots = idle ? idleShots + 1 : 0;
            if (!idle) {
                tried = 0;
                if (!opponentPlayed) {
                    port.powerWorks(controls.zero, controls.full);
                    controls.sure |= controls.zero != null;
                    checkDirection(now);
                    if (ourShot) doubt(now);
                }
            } else if (tried < controls.others.size()) {
                // Nothing moved: the power control is probably somewhere else.
                double[][] next = controls.others.remove(0);
                controls.others.add(new double[][] {controls.zero, controls.full});
                controls.zero = next[0];
                controls.full = next[1];
                tried++;
                idleShots = 1;
            } else if (idleShots >= MAX_IDLE_SHOTS) {
                end(End.NOT_SHOOTING);
                return;
            }
        }
        if (rules(now) && !now.match && before != null && idleShots == 0 && !opponentPlayed && ourShot) {
            int had = rest == null ? before.balls.size() : rest.balls.size(), group = ownGroup;
            int ours = group == 0 || rest == null ? had - now.balls.size() : count(rest, group == 2) - count(now, group == 2);
            rested(now);
            if (ours <= 0) {
                outcome = now;
                left = now;
                leftSince = port.now();
                port.doing(Step.WAITING);
                later(200, () -> settle(null, 0, 0));
                return;
            }
        } else {
            rested(now);
        }
        chooseTargets(now);
        // What the opponent moved says nothing about our own shot.
        Planner.Scene last = opponentPlayed && outcome == null ? null : before, ended = outcome == null ? now : outcome;
        boolean moved = idleShots == 0;
        outcome = null;
        opponentPlayed = false;
        before = now;
        now.neverBlack = neverBlack && !rules(now);
        now.spin = spin;
        if (speed > 0) now.maxSpeed = speed;
        long began = port.now();
        port.doing(Step.THINKING);
        port.compute(() -> {
            if (last != null && moved && shot != null) {
                double[] seen = Planner.learn(last, shotAngle, shotPower, shot.spinX, shot.spinY, ended);
                if (seen != null) {
                    // Average over the shots so far, so one odd shot cannot spoil what was learned.
                    double weight = Math.max(0.12, 1.0 / (++lessons + 1));
                    now.maxSpeed *= Math.pow(seen[0] / now.maxSpeed, weight);
                    now.spin += Math.min(0.25, weight) * (seen[1] - now.spin);
                }
            }
            Planner.Shot best = Planner.best(now, level, BUDGET_MS[speedSetting]);
            played = withError(now, best);
            return best;
        }, next -> {
            if (over) return;
            if (last != null) {
                speed = now.maxSpeed;
                spin = now.spin;
                port.learned(speed, spin);
            }
            shot = next;
            port.show(now, next);
            double angle = played[0], power = played[1];
            // Time spent working the shot out counts as thinking, so the rhythm stays even.
            double wait = THINK[level] * pace * (0.75 + 0.5 * random.nextDouble()) - (port.now() - began);
            later(Math.max(SHOW_MS[speedSetting], wait), () -> {
                port.doing(Step.AIMING);
                spin(now, () -> aim(now, angle, power, 0, 0, response, Double.NaN));
            });
        });
    }

    /** Whether the last shot makes sense only if it went the opposite way from how the cue was read. */
    private void checkDirection(Planner.Scene now) {
        if (!aimSeen) return;
        double as = mismatch(now, shotAngle), opposite = mismatch(now, shotAngle + Math.PI);
        if (as > 1.5 * now.r && opposite < 0.4 * as) reversed = !reversed;
    }

    /** How far, per ball, the table is from where this shot would have left it. */
    private double mismatch(Planner.Scene now, double angle) {
        double[][] all = new double[before.balls.size() + 1][];
        all[0] = before.cue;
        for (int i = 1; i < all.length; i++) all[i] = before.balls.get(i - 1);
        List<Sim.Track> tracks = Sim.run(before.left, before.top, before.right, before.bottom, before.r, all,
                Math.cos(angle), Math.sin(angle), shotPower * before.maxSpeed, shot.spinX * before.spin, shot.spinY * before.spin);
        boolean[] gone = new boolean[all.length];
        double[][] after = all.clone();
        for (Sim.Track t : tracks) {
            after[t.ball] = t.end();
            gone[t.ball] = t.pocketed;
        }
        double sum = gone[0] ? 6 * now.r : Math.min(12 * now.r, Math.hypot(after[0][0] - now.cue[0], after[0][1] - now.cue[1]));
        for (int i = 1; i < all.length; i++) {
            if (gone[i]) continue;
            double near = 6 * now.r;
            for (double[] b : now.balls) near = Math.min(near, Math.hypot(b[0] - after[i][0], b[1] - after[i][1]));
            sum += near;
        }
        return sum / Math.min(4, all.length);
    }

    /** Sets which balls are ours to hit. */
    private void chooseTargets(Planner.Scene now) {
        int all = now.balls.size();
        boolean rules = rules(now);
        atBlack = false;
        if (!rules && doubted.isEmpty()) return;
        // More balls than before: a new game.
        if (newGame(now)) ownGroup = 0;
        if (now.group != 0) {
            ownGroup = now.group;
            groupFromBreak = false;
        }
        int group = !rules ? 0 : controls.mine == MINE_AUTO ? ownGroup : controls.mine;
        now.target = new boolean[all];
        int ours = 0, sure = 0;
        for (int i = 0; i < all; i++) {
            now.target[i] = i != now.black && (group == 0 || now.stripe[i] == (group == 2));
            if (!now.target[i]) continue;
            ours++;
            if (!isDoubted(now, i)) sure++;
        }
        atBlack = rules && ours == 0;
        if (sure == 0) doubted.clear();
        else for (int i = 0; i < all; i++) now.target[i] &= !isDoubted(now, i);
        if (!rules && now.target != null && doubted.isEmpty()) now.target = null;
    }

    private boolean isDoubted(Planner.Scene s, int ball) {
        double[] b = s.balls.get(ball);
        for (double[] d : doubted) if (Math.hypot(b[0] - d[0], b[1] - d[1]) < 0.2 * s.r) return true;
        return false;
    }

    /** A ball that was hit has to move. One that did not may be a mark on the cloth: others come first. */
    private void doubt(Planner.Scene now) {
        if (aimedAt == null || !aimSeen || Math.hypot(now.cue[0] - before.cue[0], now.cue[1] - before.cue[1]) < 2 * now.r) return;
        for (double[] b : now.balls) {
            if (Math.hypot(b[0] - aimedAt[0], b[1] - aimedAt[1]) < 0.12 * now.r) {
                doubted.add(b);
                return;
            }
        }
    }

    private static int count(Planner.Scene s, boolean stripe) {
        int n = 0;
        for (int i = 0; i < s.balls.size(); i++) if (i != s.black && s.stripe[i] == stripe) n++;
        return n;
    }

    /** Misses like a person of this level would, but never in a way that could sink the black. */
    private double[] withError(Planner.Scene s, Planner.Shot best) {
        for (int i = 0; i < 12 && AIM_ERROR[level] > 0; i++) {
            double angle = best.angle + Math.toRadians(AIM_ERROR[level] * random.nextGaussian());
            double power = Math.max(0.05, Math.min(1, best.power * (1 + POWER_ERROR[level] * random.nextGaussian())));
            if (!Planner.risksBlack(s, angle, power, best.spinX, best.spinY)) return new double[] {angle, power};
        }
        return new double[] {best.angle, best.power};
    }

    /** Sets the shot's spin before aiming, so a cue nudged by these touches is corrected after. */
    private void spin(Planner.Scene s, Runnable then) {
        boolean wanted = shot.spinX != 0 || shot.spinY != 0;
        // Games differ in whether spin resets after a shot, so a used spin is always set back.
        if (controls.spinMode == SPIN_OFF || !wanted && !spinSet) {
            then.run();
            return;
        }
        spinSet = wanted;
        double reach = 0.92 * Math.hypot(controls.spinEdge[0] - controls.spinCenter[0],
                controls.spinEdge[1] - controls.spinCenter[1]);
        double[] spot = {controls.spinCenter[0] + reach * shot.spinX, controls.spinCenter[1] - reach * shot.spinY};
        Runnable look = () -> later(120, () -> look(next -> {
            if (next == null) {
                end(End.NO_PICTURE);
                return;
            }
            s.aim = next.aim;
            then.run();
        }));
        Runnable set = () -> touch(new double[][] {controls.spinCenter, spot}, 180, controls.spinMode == SPIN_DIRECT
                ? look : () -> later(150, () -> touch(new double[][] {controls.spinClose}, 40, () -> later(250, look))));
        if (controls.spinMode == SPIN_DIRECT) set.run();
        else touch(new double[][] {controls.spinOpen}, 40, () -> later(400, set));
    }

    private void touch(double[][] points, int ms, Runnable then) {
        port.drag(points, ms, ok -> {
            if (over) return;
            if (ok) {
                cancels = 0;
                then.run();
            } else if (++cancels >= MAX_CANCELS) {
                end(End.TOUCHED);
            } else {
                // Something else touched the screen for a moment: look at the table afresh and go on.
                before = null;
                later(700, () -> settle(null, 0, 0));
            }
        });
    }

    /**
     * Turns the cue and looks again until it points the right way. What a drag does differs per game
     * (the cue may follow the finger or turn by some fraction), so the response is measured.
     */
    private void aim(Planner.Scene s, double angle, double power, int tries,
            double sent, double gain, double previous) {
        if (slingshot) {
            shoot(angle, power);
            return;
        }
        boolean seen = s.aim != null;
        double at = seen ? Math.atan2(s.aim[1], s.aim[0]) : angle - 0.3;
        double off = turn(angle - at);
        if (seen && Math.abs(off) <= Math.toRadians(TOLERANCE[level])) {
            lostAims = 0;
            aimSeen = true;
            shoot(at, power);
            return;
        }
        // Where it points now may do just as well, which saves another touch.
        if (seen && AIM_ERROR[level] == 0 && Math.abs(off) < Math.toRadians(0.3)
                && Planner.pots(s, at, power, shot.spinX, shot.spinY)) {
            lostAims = 0;
            aimSeen = true;
            shoot(at, power);
            return;
        }
        if (!seen && tries >= 2) {
            // This game's cue is not recognisable: trust the drag, which ended on the target line.
            aimSeen = false;
            shoot(angle, power);
            return;
        }
        if (tries >= MAX_AIM_TRIES) {
            boolean close = Math.abs(off) < Math.toRadians(1);
            response = measured = 1;
            if (!close && ++lostAims >= MAX_LOST_AIMS) {
                end(End.CANNOT_AIM);
                return;
            }
            aimSeen = close;
            if (close && Planner.reaches(s, at, power) < 0) {
                // That would hit nothing at all: start over instead.
                before = null;
                settle(null, 0, 0);
            } else if (close) {
                shoot(at, power);
            } else {
                // What is read does not follow the drags, so it is not the cue: trust a drag to the line.
                touch(arc(s, angle - 0.3, 0.3), (int) (DRAG[level] * pace), () -> later(110, () -> shoot(angle, power)));
            }
            return;
        }
        // Only a large turn tells the response reliably; small ones drown in measuring error.
        if (seen && !Double.isNaN(previous) && Math.abs(sent) > 0.03) {
            gain = Math.max(0.15, Math.min(4, turn(at - previous) / sent));
            // Kept for the next shots only if the turn was large enough to measure it well.
            if (Math.abs(sent) > 0.15 && Math.abs(sent) < 2.5) measured = gain;
        }
        double by = Math.max(-Math.PI, Math.min(Math.PI, off / gain));
        double used = gain;
        // Small corrections are quicker, so the cue seems to glide to a stop.
        double size = 0.35 + 0.65 * Math.min(1, Math.abs(by));
        touch(arc(s, at, by), (int) Math.max(110, DRAG[level] * pace * size), () -> later(speedSetting == 2 ? 40 : 110, () -> look(next -> {
            if (next == null) {
                end(End.NO_PICTURE);
                return;
            }
            if (next.cue != null && Math.hypot(next.cue[0] - s.cue[0], next.cue[1] - s.cue[1]) > 2 * s.r) {
                before = null;
                if (controls.sure) {
                    // The opponent was still playing.
                    opponentPlayed = true;
                    ourShot = false;
                    later(200, () -> settle(null, 0, 0));
                    return;
                }
                // That turned out to be a shot, so this game has no separate power control.
                slingshot = true;
                controls.zero = controls.full = null;
                later(500, () -> settle(null, 0, 0));
                return;
            }
            // Positions are kept from the resting picture; only the cue has changed.
            s.aim = next.aim;
            aim(s, angle, power, tries + 1, by, used, seen ? at : Double.NaN);
        })));
    }

    private static double turn(double a) {
        return Math.atan2(Math.sin(a), Math.cos(a));
    }

    /** A drag around the cue ball, as wide as the cloth allows at both ends. */
    private static double[][] arc(Planner.Scene s, double from, double by) {
        double radius = Math.max(4 * s.r, Math.min(14 * s.r, Math.min(reach(s, from), reach(s, from + by))));
        int n = Math.max(6, (int) Math.ceil(Math.abs(by) / 0.03));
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
        port.doing(Step.SHOOTING);
        shotAngle = angle;
        shotPower = power;
        response = aimSeen ? measured : 1;
        ourShot = true;
        int hit = Planner.reaches(before, angle, power);
        aimedAt = hit < 0 ? null : before.balls.get(hit);
        double[] zero = controls.zero, full = controls.full;
        if (zero == null) {
            // Away from the shot, as far as the screen around the table allows.
            double length = Math.min(0.3 * (before.right - before.left), reach(before, angle + Math.PI) + 2 * before.r);
            zero = before.cue;
            full = new double[] {zero[0] - length * Math.cos(angle), zero[1] - length * Math.sin(angle)};
        }
        double[][] pull = new double[9][];
        for (int i = 0; i < pull.length; i++) {
            double k = power * i / (pull.length - 1);
            pull[i] = new double[] {zero[0] + (full[0] - zero[0]) * k, zero[1] + (full[1] - zero[1]) * k};
        }
        touch(pull, (int) Math.max(150, DRAG[level] * pace), () -> later(speedSetting == 2 ? 300 : 500, () -> settle(null, 0, 0)));
    }
}
