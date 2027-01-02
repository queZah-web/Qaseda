package com.qaseda.aimline;

import com.qaseda.engine.Learner;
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
        /** What is known of this game's physics, and of its breaks, from earlier; may be null. */
        Planner.Scene game;
        String breaks = "";
        /** How a finger turns this game's cue, as learned earlier. */
        String steering = "";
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
        /** The game's own speed, spin and bounce, worked out from how our shots ended. */
        void learned(Planner.Scene game);
        /** What breaking in different ways has brought so far, to be kept for the next game. */
        void broke(String record);
        /** How a finger turns the cue here, to be kept. */
        void steered(String how);
        long now();
        void doing(Step step);
        /** A drag between these two places did shoot; null for pulling back from the cue ball. */
        void powerWorks(double[] zero, double[] full);
        void ended(End why);
    }

    // Per level: aim error (degrees), power error, thinking time, drag time, accepted aim (degrees).
    private static final double[] AIM_ERROR = {0.7, 0.1, 0}, POWER_ERROR = {0.08, 0.02, 0};
    private static final int[] THINK = {3000, 1200, 250}, DRAG = {900, 500, 250};
    private static final double[] TOLERANCE = {0.25, 0.14, 0.12};
    /** Slow, normal, fast. */
    private static final double[] PACE = {1.7, 1, 0.45};
    /** Long enough to see the chosen lines before the cue moves. */
    private static final int[] SHOW_MS = {300, 200, 40};
    /** Pause between looks, and the time allowed for working out a shot. */
    private static final int[] LOOK_MS = {220, 120, 30}, BUDGET_MS = {3000, 1800, 800};
    private static final int LEARN_MS = 250;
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
    /** Holds the game's physics as learned; null until the first picture. */
    private Planner.Scene game;
    private final Learner learner = new Learner();
    private final Breaks breaks;
    private double spin;
    private boolean spinSet;
    private int blackLooks, emptyLooks;
    private boolean blackSeen;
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
    /** Evidence that the cue is read the right way round; below -1 it is not. */
    private double straight;
    /** Whether the last shot went rather as if the cue had been read backwards, and so teaches nothing. */
    private boolean odd;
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
    private final Steering steering;
    private String steered = "";
    /** How long the cue goes on gliding after the finger has lifted, in milliseconds. */
    private double glides;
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
    /** All that was ever doubted in this game, and what has proved not to be a ball. */
    private final List<double[]> suspects = new ArrayList<>(), ghosts = new ArrayList<>();
    /** Pictures of this aim in which the ball to hit was not there, and shots given up over it. */
    private int vanished, givenUp;
    /** Whether the cue has been seen at all, and shots whose aim was confirmed. */
    private boolean cueKnown;
    private int confirmed;
    /** Pictures in a row that did not show the cue, and shots in a row that looked reversed. */
    private int blinks;
    /** Where the last drag should have left the cue, and how often lately it did. */
    private double expected = Double.NaN;
    private int obedient;

    AutoPlayer(Port port, int level, int speed, Controls controls, boolean neverBlack,
            double spin, Random random) {
        this.port = port;
        this.level = level;
        pace = PACE[speed];
        speedSetting = speed;
        this.controls = controls;
        slingshot = controls.zero == null;
        this.neverBlack = neverBlack;
        breaks = new Breaks(controls.breaks);
        steering = new Steering(controls.steering);
        game = controls.game;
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
            // A message over the table may hide balls; it soon goes.
            if (now != null && now.veiled && ++veils < 25) {
                later(120, () -> settle(null, looks, 0));
                return;
            }
            if (now != null && !now.veiled) veils = 0;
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

    private int oddLooks, veils;
    private boolean restarted;

    private int rest(Planner.Scene now) {
        return rest == null ? now.balls.size() : rest.balls.size();
    }

    private boolean newGame(Planner.Scene now) {
        return restarted || Planner.racked(now);
    }

    /** Whether any ball but the cue ball has moved or gone. */
    private static boolean disturbed(Planner.Scene a, Planner.Scene b) {
        for (double[] p : a.balls) {
            boolean there = false;
            for (double[] q : b.balls) there |= Math.hypot(p[0] - q[0], p[1] - q[1]) <= 0.25 * b.r;
            if (!there) return true;
        }
        return false;
    }

    /** Whether someone has played: that moves the cue ball and at least one other. */
    private static boolean played(Planner.Scene a, Planner.Scene b) {
        if (Math.hypot(a.cue[0] - b.cue[0], a.cue[1] - b.cue[1]) <= 0.25 * b.r) return false;
        return disturbed(a, b);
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
        if (ours && was != null && Planner.racked(was) && !Planner.racked(now)) {
            int down = was.balls.size() - now.balls.size();
            breaks.ended(was.black >= 0 && now.black < 0 ? -2 : down > 0 ? 1 + 0.15 * (down - 1) : 0);
            port.broke(breaks.toString());
        }
        if (was == null || now.stripe == null || was.stripe == null) return;
        if (newGame(now)) {
            ownGroup = 0;
            doubted.clear();
            suspects.clear();
            ghosts.clear();
            ghostChances = 0;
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
    /** Whether the game has shown us our balls during this game. */
    private boolean displayed;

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
        dropGhosts(now);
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
            // A real shot moves another ball, or the cue ball by more than pulling at it might. After a
            // foul the cue ball may be put back just where it was.
            boolean idle = Math.hypot(before.cue[0] - now.cue[0], before.cue[1] - now.cue[1]) <= (controls.zero == null ? 1.5 : 0.25) * now.r
                    && !disturbed(before, now) && !opponentPlayed;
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
                if (mismatch(now, shotAngle, 1) < 1.5 * now.r) patience = Math.max(1200, patience / 2);
            }
            if (forced) {
                forced = false;
                idleTable = null;
                if (!idle && mismatch(now, shotAngle, 1) < 1.5 * now.r) turnWrong = true;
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
                    dropGhosts(now);
                }
            } else if (tried < controls.others.size() && (!controls.sure || idleShots >= 3)) {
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
        boolean again = decided != null && repeats < 3 && ++repeats > 0 && shot != null && same(decided, now) && sameTargets(decided, now);
        // What the opponent moved says nothing about our own shot.
        Planner.Scene last = opponentPlayed && outcome == null ? null : before, ended = outcome == null ? now : outcome;
        boolean moved = idleShots == 0;
        outcome = null;
        opponentPlayed = false;
        before = now;
        now.neverBlack = neverBlack && !rules(now);
        if (game != null) now.game(game);
        now.spin = spin;
        long began = port.now();
        port.doing(Step.THINKING);
        port.compute(() -> {
            if (last != null && moved && shot != null) {
                if (!odd) learner.add(last, shotAngle, shotPower, shot.spinX, shot.spinY, ended);
                learner.fit(now, LEARN_MS);
            }
            // Nothing has changed, so neither does the decision.
            if (again) return shot;
            Planner.Shot best = choose(now);
            played = withError(now, best);
            return best;
        }, next -> {
            if (over) return;
            if (last != null) {
                game = now;
                spin = now.spin;
                port.learned(now);
            }
            shot = next;
            if (!again) {
                repeats = 0;
                port.show(now, next);
            }
            decided = now;
            double angle = played[0], power = played[1];
            // Time spent working the shot out counts as thinking, so the rhythm stays even.
            double wait = again ? 0 : THINK[level] * pace * (0.75 + 0.5 * random.nextDouble()) - (port.now() - began);
            later(Math.max(SHOW_MS[speedSetting], wait), () -> {
                port.doing(Step.AIMING);
                spin(now, () -> aim(now, angle, power, 0));
            });
        });
    }

    /** The table the present shot was chosen on, until it is played, and how often it was come back to. */
    private Planner.Scene decided;
    private int repeats;

    private static boolean sameTargets(Planner.Scene a, Planner.Scene b) {
        if (a.target == null || b.target == null) return a.target == b.target;
        for (int i = 0; i < a.balls.size(); i++) {
            for (int k = 0; k < b.balls.size(); k++) {
                double[] p = a.balls.get(i), q = b.balls.get(k);
                if (Math.hypot(p[0] - q[0], p[1] - q[1]) < 0.3 * a.r && a.target[i] != b.target[k]) return false;
            }
        }
        return true;
    }

    /** The best shot; on an open table, at the kind that is easier to clear if that offers one. */
    private Planner.Shot choose(Planner.Scene now) {
        int budget = BUDGET_MS[speedSetting];
        if (Planner.racked(now)) return breaks.choose(Planner.breaks(now, budget));
        boolean open = rules(now) && level > NATURAL && controls.mine == MINE_AUTO && ownGroup == 0
                && now.stripe != null && !Planner.racked(now);
        if (!open) return Planner.best(now, level, budget);
        boolean[] any = now.target, some = any.clone();
        int kind = Planner.better(now), n = 0;
        for (int i = 0; i < some.length; i++) if (some[i] &= now.stripe[i] == (kind == 2)) n++;
        if (n > 0) {
            now.target = some;
            Planner.Shot shot = Planner.best(now, level, budget / 2);
            if (shot.safety >= 0.75) return shot;
        }
        now.target = any;
        return Planner.best(now, level, n > 0 ? budget / 2 : budget);
    }

    /** Whether the last shot makes sense only if it went the opposite way from how the cue was read. */
    private void checkDirection(Planner.Scene now) {
        if (!aimSeen) return;
        double as = 1e9, opposite = 1e9;
        // How hard the game hits is not known yet at first.
        for (double hard : new double[] {1, 0.7, 0.85, 1.2, 1.45}) {
            as = Math.min(as, mismatch(now, shotAngle, hard));
            opposite = Math.min(opposite, mismatch(now, shotAngle + Math.PI, hard));
        }
        // Balls scatter by chance, but the first one in the way must have been moved.
        boolean missed = untouched(now, shotAngle), missedBehind = untouched(now, shotAngle + Math.PI);
        // What was missed may never have been a ball, unless another one the opposite way has gone.
        missed &= Planner.reaches(before, shotAngle + Math.PI, shotPower) >= 0;
        double lean = missed == missedBehind ? Math.log((as + 0.1 * now.r) / (opposite + 0.1 * now.r)) : missed ? 1.2 : -1.2;
        odd = lean > 0;
        // After shots that went as read, one that did not is chance; the cue has not turned round.
        straight = Math.min(3, straight - Math.max(-1.2, Math.min(1.2, lean)));
        if (straight < -1) {
            reversed = !reversed;
            straight = 0;
            learner.forget();
            steering.forget();
        }
    }

    /** How far, per ball, the table is from where this shot would have left it. */
    /** Whether a shot that way would have hit a ball that still lies where it was. */
    private boolean untouched(Planner.Scene now, double angle) {
        int first = Planner.reaches(before, angle, shotPower);
        if (first < 0) return false;
        double[] was = before.balls.get(first);
        for (double[] b : now.balls) if (Math.hypot(b[0] - was[0], b[1] - was[1]) < 0.12 * now.r) return true;
        return false;
    }

    private double mismatch(Planner.Scene now, double angle, double hard) {
        double[][] all = new double[before.balls.size() + 1][];
        all[0] = before.cue;
        for (int i = 1; i < all.length; i++) all[i] = before.balls.get(i - 1);
        List<Sim.Track> tracks = Sim.play(before.left, before.top, before.right, before.bottom, before.r, all,
                Math.cos(angle), Math.sin(angle), hard * before.speed(shotPower), shot.spinX * before.spin, shot.spinY * before.spin,
                false, before.physics).tracks;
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
        if (newGame(now)) {
            ownGroup = 0;
            displayed = false;
        }
        if (now.group != 0) {
            ownGroup = now.group;
            groupFromBreak = false;
        }
        // The display names our very balls, which is surer than telling stripes from solids.
        boolean[] named = rules && controls.mine == MINE_AUTO ? now.mine : null;
        if (named != null) {
            displayed = true;
            groupFromBreak = false;
            int striped = 0, n = 0;
            for (int i = 0; i < all; i++) {
                if (!named[i] || i == now.black) continue;
                n++;
                if (now.stripe[i]) striped++;
            }
            if (now.group == 0 && n > 0) ownGroup = 2 * striped > n ? 2 : 1;
        } else if (now.shown == 0 && !displayed && controls.mine == MINE_AUTO) {
            // Nobody has balls yet, so any may be played.
            ownGroup = 0;
        }
        int group = !rules ? 0 : controls.mine == MINE_AUTO ? ownGroup : controls.mine;
        // All of ours are gone from the display: whatever looks like one of them is not.
        boolean none = named == null && now.shown == 0 && displayed && rules && group != 0 && count(now, group == 2) <= 2;
        now.target = new boolean[all];
        int ours = 0, sure = 0;
        for (int i = 0; i < all; i++) {
            now.target[i] = i != now.black && !none && (named != null ? named[i] : group == 0 || now.stripe[i] == (group == 2));
            if (!now.target[i]) continue;
            ours++;
            if (!isDoubted(now, i)) sure++;
        }
        if (ours == 0 && rules && controls.mine == MINE_AUTO && now.shown > 0) {
            // The display still shows some of ours, so the black would lose the game: one of the others it must be.
            for (int i = 0; i < all; i++) {
                now.target[i] = i != now.black;
                if (!now.target[i]) continue;
                ours++;
                if (!isDoubted(now, i)) sure++;
            }
        }
        atBlack = rules && ours == 0;
        if (sure == 0) doubted.clear();
        else for (int i = 0; i < all; i++) now.target[i] &= !isDoubted(now, i);
        if (!rules && now.target != null && doubted.isEmpty()) now.target = null;
    }

    /** Takes out what has been aimed at twice and did not move: that is not a ball. */
    private void dropGhosts(Planner.Scene s) {
        int real = 0;
        for (int i = 0; i < s.balls.size(); i++) if (i != s.black && !isGhost(s, s.balls.get(i))) real++;
        if (real == 0 && ghosts.size() > 1 && ghostChances++ < 1) {
            // Nothing but these is left. So many is more than chance, so some may have been balls after all.
            ghosts.clear();
            suspects.clear();
        }
        for (int i = s.balls.size() - 1; i >= 0; i--) {
            double[] b = s.balls.get(i);
            if (!isGhost(s, b)) continue;
            s.balls.remove(i);
            if (s.stripe != null) {
                boolean[] kept = new boolean[s.balls.size()];
                for (int k = 0; k < kept.length; k++) kept[k] = s.stripe[k < i ? k : k + 1];
                s.stripe = kept;
            }
            if (s.black == i) s.black = -1;
            else if (s.black > i) s.black--;
        }
    }

    private int ghostChances;

    private boolean isGhost(Planner.Scene s, double[] b) {
        for (double[] g : ghosts) if (Math.hypot(b[0] - g[0], b[1] - g[1]) < 0.2 * s.r) return true;
        return false;
    }

    private void suspect(double[] at, double r) {
        for (double[] d : suspects) {
            if (Math.hypot(at[0] - d[0], at[1] - d[1]) >= 0.2 * r) continue;
            ghosts.add(at);
            return;
        }
        suspects.add(at);
        doubted.add(at);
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
                // Squarely aimed at, a ball would have moved for certain; one merely to be grazed may have been missed.
                double dx = b[0] - before.cue[0], dy = b[1] - before.cue[1];
                if (Math.abs(dx * Math.sin(shotAngle) - dy * Math.cos(shotAngle)) < 1.2 * now.r) ghosts.add(b);
                else suspect(b, now.r);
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
    private void aim(Planner.Scene s, double angle, double power, int tries) {
        if (slingshot) {
            shoot(angle, power);
            return;
        }
        boolean seen = s.aim != null;
        cueKnown |= seen;
        double at = seen ? Math.atan2(s.aim[1], s.aim[0]) : Double.isNaN(expected) ? angle - 0.3 : expected;
        double off = turn(angle - at);
        if (tries == 0) {
            strays.clear();
            reckoned = seen ? at : Double.NaN;
        }
        if (seen && !Double.isNaN(reckoned)) strays.add(turn(at - reckoned));
        if (seen && Math.abs(off) <= Math.toRadians(TOLERANCE[level])) {
            release(s, at, power);
            return;
        }
        // Where it points now may do just as well, which saves another touch.
        if (seen && level > NATURAL && Math.abs(off) < Math.toRadians(0.6)
                && Planner.pots(s, at, power, shot.spinX, shot.spinY)) {
            release(s, at, power);
            return;
        }
        if (!seen && cueKnown && tries == 0 && blinks == 0) {
            // Another look costs less than turning it from who knows where.
            blinks = 1;
            later(60, () -> look(next -> {
                if (next != null) s.aim = next.aim;
                aim(s, angle, power, 0);
            }));
            return;
        }
        if (tries >= (seen ? 2 : 1) && steering.proven() && (seen || blinks > 0) && settled(s, angle, power)) return;
        if (!seen && cueKnown && tries > 0) {
            // It has been seen before, so it will be again: never shoot without knowing where it points.
            if (++blinks < 3) {
                later(60, () -> look(next -> {
                    if (next != null) s.aim = next.aim;
                    aim(s, angle, power, tries);
                }));
            } else if (obedient >= 2 && Math.abs(turn(angle - expected)) < Math.toRadians(0.3)
                    && Planner.legal(s, angle, power, shot.spinX, shot.spinY)) {
                // Hidden here, perhaps behind balls, but it has gone exactly where it was turned to before.
                blinks = 0;
                aimSeen = false;
                shoot(angle, power);
            } else if (tries < MAX_AIM_TRIES) {
                blinks = 0;
                byFeel(s, angle, power, at, lostAims % 3);
            } else {
                retry();
            }
            return;
        }
        blinks = 0;
        if (seen && !Double.isNaN(expected)) {
            boolean there = Math.abs(turn(at - expected)) < Math.toRadians(0.4);
            obedient = there ? obedient + 1 : obedient / 2;
            expected = Double.NaN;
        }
        if (!seen && tries >= 2) {
            // This game's cue is not recognisable: trust the drag, which ended on the target line.
            aimSeen = false;
            shoot(angle, power);
            return;
        }
        if (tries >= 3 && confirmed > 0 && steering.sure() && obedient >= 2 && seen && Math.abs(off) < Math.toRadians(4) || tries >= 6 && confirmed > 0 && seen) {
            // Something by the line, such as a ball, spoils the reading there: no use correcting to and fro.
            byFeel(s, angle, power, at, lostAims % 3);
            return;
        }
        if (tries >= MAX_AIM_TRIES) {
            if (!steering.proven()) steering.forget();
            if (Math.abs(off) < Math.toRadians(1) && Planner.legal(s, at, power, shot.spinX, shot.spinY)) {
                release(s, at, power);
            } else if (++lostAims >= MAX_LOST_AIMS) {
                end(End.CANNOT_AIM);
            } else {
                aimSeen = false;
                // What is read does not follow the drags, so it is not the cue: trust a drag to the line.
                touch(steering.plan(s, angle - 0.3, angle).points, (int) (DRAG[level] * pace), () -> later(110, () -> shoot(angle, power)));
            }
            return;
        }
        Steering.Plan plan = steering.plan(s, at, angle);
        // Known only if the start was.
        expected = seen || !Double.isNaN(expected) ? plan.ends : Double.NaN;
        // Small corrections are quicker, so the cue seems to glide to a stop.
        double size = 0.35 + 0.65 * Math.min(1, Math.abs(off));
        reckoned += turn(plan.ends - at);
        touch(plan.points, (int) Math.max(130, DRAG[level] * pace * size), () -> later(pause(), () -> still(plan.ends, next -> {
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
            if (next.cue != null && Math.hypot(next.cue[0] - s.cue[0], next.cue[1] - s.cue[1]) > 1.5 * s.r) {
                // The cue shows that another ball is the cue ball, so all was planned from the wrong place.
                retry();
                return;
            }
            if (gone(s, next)) {
                // What was to be hit is not there any more, so it never was a ball: choose again.
                decided = null;
                before = null;
                settle(null, 0, 0);
                return;
            }
            // Positions are kept from the resting picture; only the cue has changed.
            s.aim = next.aim;
            if (next.aim != null) learn(s, plan, seen ? at : Double.NaN, Math.atan2(next.aim[1], next.aim[0]));
            aim(s, angle, power, tries + 1);
        })));
    }

    /** Where the cue should point by all drags since the first look at it, and how far each reading was from that. */
    private double reckoned = Double.NaN;
    private final List<Double> strays = new ArrayList<>();

    /**
     * When readings near the line differ, as where a ball lies by it, following each one would turn the cue
     * to and fro for ever. How it answers the finger is known, so all readings together tell where it points.
     */
    private boolean settled(Planner.Scene s, double angle, double power) {
        if (strays.isEmpty() || Double.isNaN(reckoned)) return false;
        double middle = median(strays);
        List<Double> far = new ArrayList<>();
        for (double x : strays) far.add(Math.abs(x - middle));
        if (median(far) > Math.toRadians(4) || Planner.reaches(s, angle, power) < 0) return false;
        double now = reckoned + middle;
        blinks = 0;
        if (Math.abs(turn(angle - now)) > Math.toRadians(0.2)) {
            finish(s, angle, power, now);
            return true;
        }
        lostAims = 0;
        aimSeen = true;
        shoot(angle, power);
        return true;
    }

    private static double median(List<Double> of) {
        List<Double> a = new ArrayList<>(of);
        java.util.Collections.sort(a);
        int n = a.size();
        return (a.get(n / 2) + a.get((n - 1) / 2)) / 2;
    }

    private double pause() {
        return Math.max(speedSetting == 2 ? 40 : 110, glides);
    }

    /**
     * Looks where the cue points after a drag. In many games it glides on for a while; if it is not yet
     * where it should be, that has to end first, or what is seen means nothing.
     */
    private void still(double wanted, Consumer<Planner.Scene> then) {
        look(next -> {
            double a = next == null || next.aim == null ? Double.NaN : Math.atan2(next.aim[1], next.aim[0]);
            if (Double.isNaN(a) || Math.abs(turn(a - wanted)) < Math.toRadians(0.3)) {
                // Perhaps it need not be given so long.
                glides *= 0.85;
                then.accept(next);
            }
            else glide(a, port.now(), port.now(), 0, then);
        });
    }

    private void glide(double was, long from, long last, int looks, Consumer<Planner.Scene> then) {
        later(50, () -> look(next -> {
            double a = next == null || next.aim == null ? Double.NaN : Math.atan2(next.aim[1], next.aim[0]);
            boolean moving = !Double.isNaN(a) && Math.abs(turn(a - was)) > Math.toRadians(0.15);
            if (moving && looks < 12) {
                glide(a, from, port.now(), looks + 1, then);
                return;
            }
            // Next time it is given that long at once.
            if (!moving && looks > 0) glides = Math.min(400, Math.max(glides, Math.min(glides + 150, pause() + last - from)));
            then.accept(next);
        }));
    }

    private void learn(Planner.Scene s, Steering.Plan plan, double from, double to) {
        steering.saw(s, plan, from, to);
        String how = steering.toString();
        if (!steering.sure() || how.equals(steered)) return;
        steered = how;
        port.steered(how);
    }

    private static final double[] ASIDE = {0.16, -0.14, 0.35, -0.3, 0.6, -0.55};

    /**
     * For a cue that is hidden or misread near the line: reads it at two places aside, and if it went from
     * one to the other just as told, turns it from there to the line by as much as is missing.
     */
    private void byFeel(Planner.Scene s, double angle, double power, double from, int round) {
        if (round + 1 >= ASIDE.length) {
            retry();
            return;
        }
        double first = angle + ASIDE[round];
        turnTo(s, from, first, a -> {
            if (Double.isNaN(a)) {
                byFeel(s, angle, power, first, round + 1);
                return;
            }
            if (obedient >= 2 && Math.abs(turn(a - first)) < Math.toRadians(0.4)) {
                // It went just as told, as it has before, so it will go to the line as well.
                finish(s, angle, power, a - turn(a - first) / 2);
                return;
            }
            double second = angle + ASIDE[round + 1];
            turnTo(s, a, second, b -> {
                double wrong = turn(b - second);
                if (Double.isNaN(b)) {
                    byFeel(s, angle, power, second, round + 1);
                } else if (Math.abs(wrong) > Math.toRadians(lostAims < 2 ? 0.35 : lostAims < 4 ? 0.8 : 2)) {
                    byFeel(s, angle, power, b, round + 1);
                } else if (Planner.reaches(s, angle, power) < 0) {
                    retry();
                } else {
                    // Both readings are about as good, so the truth is between them.
                    finish(s, angle, power, b - wrong / 2);
                }
            });
        });
    }

    /** From where the cue is known to point, turns it to the line and shoots. */
    private void finish(Planner.Scene s, double angle, double power, double now) {
        if (Planner.reaches(s, angle, power) < 0) {
            retry();
            return;
        }
        touch(steering.plan(s, now, angle).points, 130, () -> {
            lostAims = 0;
            expected = Double.NaN;
            aimSeen = true;
            later(Math.max(40, glides), () -> shoot(angle, power));
        });
    }

    /** Turns the cue and reads where it then points, NaN if that cannot be seen. */
    private void turnTo(Planner.Scene s, double from, double to, java.util.function.DoubleConsumer then) {
        Steering.Plan plan = steering.plan(s, from, to);
        touch(plan.points, 150, () -> later(pause(), () -> still(plan.ends, next -> {
            if (next != null && next.cue != null && Math.hypot(next.cue[0] - s.cue[0], next.cue[1] - s.cue[1]) > 1.5 * s.r) {
                retry();
                return;
            }
            if (next != null && next.aim != null) learn(s, plan, from, Math.atan2(next.aim[1], next.aim[0]));
            then.accept(next == null || next.aim == null ? Double.NaN : Math.atan2(next.aim[1], next.aim[0]));
        })));
    }

    /** Shoots, having seen that the cue points where it should. */
    private void release(Planner.Scene s, double at, double power) {
        // Shots at the lower level are off on purpose, but even those must hit something.
        boolean fine = Planner.racked(s) || Planner.legal(s, at, power, shot.spinX, shot.spinY)
                || (level == NATURAL || lostAims >= 2 ? Planner.reaches(s, at, power) >= 0 : !Planner.legal(s, played[0], played[1], shot.spinX, shot.spinY));
        if (!fine) {
            retry();
            return;
        }
        lostAims = 0;
        confirmed++;
        aimSeen = true;
        shoot(at, power);
    }

    /** Looks at the table afresh and plans again, rather than shooting on a guess. */
    private void retry() {
        blinks = 0;
        expected = Double.NaN;
        if (++lostAims >= 2 * MAX_LOST_AIMS) {
            end(End.CANNOT_AIM);
            return;
        }
        before = null;
        later(150, () -> settle(null, 0, 0));
    }

    /** Whether the ball to be hit is missing from pictures taken while aiming, when nothing has moved. */
    private boolean gone(Planner.Scene s, Planner.Scene next) {
        int hit = Planner.reaches(s, Math.atan2(Math.sin(played[0]), Math.cos(played[0])), played[1]);
        if (hit < 0 || next.cue == null || next.balls.isEmpty() || givenUp >= 2) return false;
        double[] b = s.balls.get(hit);
        for (double[] q : next.balls) {
            if (Math.hypot(b[0] - q[0], b[1] - q[1]) < 0.35 * s.r) {
                vanished = 0;
                return false;
            }
        }
        if (++vanished < 2) return false;
        vanished = 0;
        givenUp++;
        doubted.add(b);
        return true;
    }

    private static double turn(double a) {
        return Math.atan2(Math.sin(a), Math.cos(a));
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
        ourShot = true;
        decided = null;
        expected = Double.NaN;
        vanished = givenUp = 0;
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
