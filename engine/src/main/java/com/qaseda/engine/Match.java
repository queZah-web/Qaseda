package com.qaseda.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** A game of eight-ball, or solo practice: where the balls are, whose turn it is, and the rules. */
public final class Match {
    public static final double WIDTH = 1000, HEIGHT = 500, R = Sim.BALL * WIDTH, MAX_SPEED = 3.4;
    public static final int BLACK = 8, OPEN = 0, SOLIDS = 1, STRIPES = 2;

    /** What came of a shot, for telling the player. */
    public enum Call { NONE, POTTED, MISSED, SOLIDS, STRIPES, SCRATCH, NO_HIT, WRONG_BALL, NO_RAIL, BLACK_BACK, WON, LOST }

    /** A shot worked out to the end, with ball numbers rather than positions in a list. */
    public static final class Played {
        public Sim.Result result;
        /** Ball number for each ball index used in result. */
        public int[] ids;
    }

    /** By ball number, 0 being the cue ball; null once potted. */
    public final double[][] pos = new double[16][];
    /** Potted balls in order. */
    public final List<Integer> potted = new ArrayList<>();
    public final boolean practice;
    public int turn;
    public final int[] group = {OPEN, OPEN};
    public boolean breaking = true, ballInHand = true;
    /** The winner once the game is over, else -1. */
    public int winner = -1;

    public Match(boolean practice, int firstTurn, Random random) {
        this.practice = practice;
        turn = firstTurn;
        pos[0] = new double[] {WIDTH * 0.25, HEIGHT / 2};
        List<Integer> rest = new ArrayList<>(Arrays.asList(2, 3, 4, 5, 6, 7, 9, 10, 11, 12, 13, 14, 15));
        java.util.Collections.shuffle(rest, random);
        // One of each kind in the back corners, the black in the middle, 1 in front.
        int solid = rest.stream().filter(b -> b < 8).findFirst().get();
        int stripe = rest.stream().filter(b -> b > 8).findFirst().get();
        rest.remove((Integer) solid);
        rest.remove((Integer) stripe);
        boolean swap = random.nextBoolean();
        int spot = 0, next = 0;
        for (int row = 0; row < 5; row++) {
            for (int k = 0; k <= row; k++, spot++) {
                int ball = spot == 0 ? 1 : spot == 4 ? BLACK : spot == 10 ? (swap ? solid : stripe)
                        : spot == 14 ? (swap ? stripe : solid) : rest.get(next++);
                // A hair of looseness, as in any real rack, makes every break different.
                pos[ball] = new double[] {
                        WIDTH * 0.72 + row * R * 1.745 + 0.15 * random.nextDouble(),
                        HEIGHT / 2 + (k - row / 2.0) * R * 2.02 + 0.15 * random.nextDouble()};
            }
        }
    }

    private Match(Match m) {
        practice = m.practice;
        turn = m.turn;
        breaking = m.breaking;
        ballInHand = m.ballInHand;
        winner = m.winner;
        potted.addAll(m.potted);
        for (int i = 0; i < 2; i++) group[i] = m.group[i];
        for (int b = 0; b < 16; b++) pos[b] = m.pos[b] == null ? null : m.pos[b].clone();
    }

    /** A separate copy, for working on another thread. */
    public Match copy() {
        return new Match(this);
    }

    public static int groupOf(int ball) {
        return ball == 0 || ball == BLACK ? OPEN : ball < BLACK ? SOLIDS : STRIPES;
    }

    /** Whether the player to move may hit this ball first. */
    public boolean legal(int ball) {
        if (ball == 0 || pos[ball] == null) return false;
        if (practice) return ball != BLACK || remaining(OPEN) == 0;
        if (group[turn] == OPEN) return ball != BLACK;
        return ball == BLACK ? remaining(group[turn]) == 0 : groupOf(ball) == group[turn];
    }

    /** Balls of this kind still on the table; OPEN counts both kinds. The black never counts. */
    public int remaining(int kind) {
        int n = 0;
        for (int b = 1; b < 16; b++) {
            if (pos[b] != null && b != BLACK && (kind == OPEN || groupOf(b) == kind)) n++;
        }
        return n;
    }

    /** Whether the cue ball may be put down here. */
    public boolean free(double x, double y) {
        if (x < R || x > WIDTH - R || y < R || y > HEIGHT - R || breaking && x > WIDTH * 0.25) return false;
        double corner = Math.hypot(Math.min(x, WIDTH - x), Math.min(y, HEIGHT - y));
        if (corner < 2.6 * R || Math.hypot(x - WIDTH / 2, Math.min(y, HEIGHT - y)) < 2.3 * R) return false;
        for (int b = 1; b < 16; b++) {
            if (pos[b] != null && Math.hypot(pos[b][0] - x, pos[b][1] - y) < 2.05 * R) return false;
        }
        return true;
    }

    private int[] ids() {
        int[] ids = new int[16];
        int n = 0;
        for (int b = 0; b < 16; b++) if (pos[b] != null) ids[n++] = b;
        return Arrays.copyOf(ids, n);
    }

    /** Works a shot out without playing it. What is shown beforehand is exactly what will happen. */
    public Played simulate(double angle, double power, double spinX, double spinY, boolean detailed) {
        Played p = new Played();
        p.ids = ids();
        double[][] balls = new double[p.ids.length][];
        for (int i = 0; i < balls.length; i++) balls[i] = pos[p.ids[i]];
        p.result = Sim.play(0, 0, WIDTH, HEIGHT, R, balls, Math.cos(angle), Math.sin(angle),
                power * MAX_SPEED, spinX, spinY, detailed, physics());
        return p;
    }

    private static Sim.Physics physics() {
        Sim.Physics p = new Sim.Physics();
        p.pocket = Sim.POCKET;
        return p;
    }

    /** The table as the computer player sees it. */
    public Planner.Scene scene() {
        Planner.Scene s = new Planner.Scene();
        s.right = WIDTH;
        s.bottom = HEIGHT;
        s.r = R;
        s.maxSpeed = MAX_SPEED;
        s.physics = physics();
        s.spin = 1;
        s.cue = pos[0].clone();
        int[] ids = ids();
        s.target = new boolean[ids.length - 1];
        for (int i = 1; i < ids.length; i++) {
            s.balls.add(pos[ids[i]].clone());
            if (ids[i] == BLACK) s.black = i - 1;
            s.target[i - 1] = legal(ids[i]);
        }
        return s;
    }

    /** Plays a worked-out shot: moves the balls and applies the rules. */
    public Call apply(Played p) {
        List<Integer> down = new ArrayList<>();
        List<Sim.Track> drops = new ArrayList<>();
        boolean[] wasLegal = new boolean[16];
        for (int b = 1; b < 16; b++) wasLegal[b] = legal(b);
        for (Sim.Track t : p.result.tracks) {
            if (t.pocketed) drops.add(t);
            else pos[p.ids[t.ball]] = new double[] {t.end()[0], t.end()[1]};
        }
        drops.sort((a, b) -> Double.compare(a.end()[2], b.end()[2]));
        for (Sim.Track t : drops) {
            int ball = p.ids[t.ball];
            pos[ball] = null;
            down.add(ball);
            if (ball != 0) potted.add(ball);
        }
        boolean scratch = pos[0] == null, wasBreak = breaking;
        int first = p.result.firstHit < 0 ? -1 : p.ids[p.result.firstHit];
        breaking = false;
        ballInHand = false;
        if (scratch) respot(0, WIDTH * 0.25);

        if (practice) {
            if (remaining(OPEN) == 0 && pos[BLACK] == null) {
                winner = turn;
                return Call.WON;
            }
            ballInHand = scratch;
            return scratch ? Call.SCRATCH : down.isEmpty() ? Call.MISSED : Call.POTTED;
        }

        Call foul = scratch ? Call.SCRATCH : first < 0 ? Call.NO_HIT
                : !wasBreak && !wasLegal[first] ? Call.WRONG_BALL
                : down.isEmpty() && !p.result.railAfterHit ? Call.NO_RAIL : null;
        boolean blackBack = false;
        if (pos[BLACK] == null) {
            if (!wasBreak) {
                boolean won = wasLegal[BLACK] && foul == null;
                winner = won ? turn : 1 - turn;
                return won ? Call.WON : Call.LOST;
            }
            respot(BLACK, WIDTH * 0.72);
            potted.remove((Integer) BLACK);
            blackBack = true;
        }
        if (foul != null) {
            turn = 1 - turn;
            ballInHand = true;
            return foul;
        }
        Call call = Call.NONE;
        if (group[turn] == OPEN && !wasBreak) {
            for (int b : down) {
                if (groupOf(b) == OPEN) continue;
                group[turn] = groupOf(b);
                group[1 - turn] = SOLIDS + STRIPES - groupOf(b);
                call = group[turn] == SOLIDS ? Call.SOLIDS : Call.STRIPES;
                break;
            }
        }
        boolean again = blackBack;
        for (int b : down) again |= groupOf(b) != OPEN && (group[turn] == OPEN || groupOf(b) == group[turn]);
        if (!again) turn = 1 - turn;
        return blackBack ? Call.BLACK_BACK : call != Call.NONE ? call : again ? Call.POTTED : Call.MISSED;
    }

    private void respot(int ball, double x) {
        for (double d = 0; d < WIDTH; d += R / 2) {
            for (int side = -1; side <= 1; side += 2) {
                for (double y = HEIGHT / 2; y > 3 * R; y -= 2 * R) {
                    if (free(x + side * d, y) && (ball == 0 || pos[0] == null
                            || Math.hypot(pos[0][0] - x - side * d, pos[0][1] - y) > 2.05 * R)) {
                        pos[ball] = new double[] {x + side * d, y};
                        return;
                    }
                }
            }
        }
        throw new IllegalStateException("no room on the table");
    }
}
