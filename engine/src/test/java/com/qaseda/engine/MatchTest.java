package com.qaseda.engine;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.Random;
import java.util.stream.IntStream;

public class MatchTest {
    private static Match table(int turnGroup, double[][] balls) {
        Match m = new Match(false, 0, new Random(1));
        m.breaking = m.ballInHand = false;
        java.util.Arrays.fill(m.pos, null);
        for (double[] b : balls) m.pos[(int) b[0]] = new double[] {b[1], b[2]};
        m.group[0] = turnGroup;
        m.group[1] = turnGroup == 0 ? 0 : 3 - turnGroup;
        return m;
    }

    private static Match.Call shoot(Match m, double dx, double dy, double power) {
        return m.apply(m.simulate(Math.atan2(dy, dx), power, 0, 0, false));
    }

    @Test public void rackIsLegal() {
        for (int seed = 0; seed < 50; seed++) {
            Match m = new Match(false, 0, new Random(seed));
            for (int a = 0; a < 16; a++) {
                assertNotNull(m.pos[a]);
                for (int b = 0; b < a; b++) {
                    assertTrue(Math.hypot(m.pos[a][0] - m.pos[b][0], m.pos[a][1] - m.pos[b][1]) >= 2 * Match.R);
                }
            }
        }
    }

    @Test public void firstPotDecidesTheGroups() {
        Match m = table(Match.OPEN, new double[][] {{0, 800, 300}, {3, 900, 400}, {12, 100, 100}, {8, 300, 300}});
        assertEquals(Match.Call.SOLIDS, shoot(m, 1, 1, 0.3));
        assertEquals(Match.SOLIDS, m.group[0]);
        assertEquals(Match.STRIPES, m.group[1]);
        assertEquals(0, m.turn);
        assertTrue(m.legal(8) && !m.legal(12));
    }

    @Test public void fouls() {
        double[][] balls = {{0, 400, 230}, {12, 600, 230}, {3, 100, 100}, {8, 300, 400}};
        Match m = table(Match.SOLIDS, balls);
        assertEquals(Match.Call.WRONG_BALL, shoot(m, 1, 0, 0.3));
        assertTrue(m.ballInHand && m.turn == 1);
        assertEquals(Match.Call.NO_HIT, shoot(table(Match.SOLIDS, balls), 0.3, -1, 0.1));
        assertEquals(Match.Call.NO_RAIL, shoot(table(Match.STRIPES, balls), 1, 0, 0.2));
        assertEquals(Match.Call.MISSED, shoot(table(Match.STRIPES, balls), 1, 0, 0.4));
        m = table(Match.SOLIDS, new double[][] {{0, 200, 200}, {3, 700, 230}, {12, 800, 100}, {8, 600, 300}});
        assertEquals(Match.Call.SCRATCH, shoot(m, -1, -1, 0.3));
        assertNotNull(m.pos[0]);
    }

    @Test public void blackWinsOnlyAfterOwnGroup() {
        double[][] early = {{0, 800, 300}, {8, 900, 400}, {3, 100, 100}, {12, 300, 100}};
        Match m = table(Match.SOLIDS, early);
        assertEquals(Match.Call.LOST, shoot(m, 1, 1, 0.3));
        assertEquals(1, m.winner);
        m = table(Match.SOLIDS, new double[][] {{0, 800, 300}, {8, 900, 400}, {12, 300, 100}});
        assertEquals(Match.Call.WON, shoot(m, 1, 1, 0.3));
        assertEquals(0, m.winner);
    }

    /** Plays a whole game and returns {winner, turns, games lost by the black, fouls by the winner}. */
    private static int[] game(int a, int b, int seed) {
        Random random = new Random(seed);
        Match m = new Match(false, seed % 2, random);
        int[] level = {a, b};
        int shots = 0, blunders = 0, fouls = 0;
        while (m.winner < 0) {
            assertTrue("game does not end", ++shots < 200);
            int who = m.turn;
            Bot.Play p = Bot.choose(m, level[who], random);
            if (p.place != null) {
                assertTrue(m.ballInHand && m.free(p.place[0], p.place[1]));
                m.pos[0] = p.place;
            }
            switch (m.apply(m.simulate(p.angle, p.power, p.spinX, p.spinY, false))) {
                case LOST: blunders++; break;
                case SCRATCH: case NO_HIT: case WRONG_BALL: case NO_RAIL: if (level[who] == a) fouls++; break;
                default:
            }
        }
        return new int[] {m.winner, shots, blunders, fouls};
    }

    private static int wins(String name, int a, int b, int n) {
        int[][] all = IntStream.range(0, n).parallel().mapToObj(i -> game(a, b, i)).toArray(int[][]::new);
        int won = 0, shots = 0, blunders = 0, fouls = 0;
        for (int[] g : all) {
            won += g[0] == 0 ? 1 : 0;
            shots += g[1];
            blunders += g[2];
            fouls += g[3];
        }
        System.out.printf("%s: first wins %d/%d, %.1f shots/game, %d lost on the black, %d fouls by first%n",
                name, won, n, (double) shots / n, blunders, fouls);
        return won;
    }

    @Test public void strongerBotsWin() {
        assertTrue(wins("perfect v natural", Bot.PERFECT, Bot.NATURAL, 12) >= 9);
        assertTrue(wins("pro v natural", Bot.PRO, Bot.NATURAL, 20) >= 11);
    }

    @Test public void practiceEndsWhenTheTableIsClear() {
        Random random = new Random(4);
        Match m = new Match(true, 0, random);
        for (int i = 0; m.winner < 0; i++) {
            assertTrue(i < 80);
            Bot.Play p = Bot.choose(m, Bot.PRO, random);
            if (p.place != null) m.pos[0] = p.place;
            m.apply(m.simulate(p.angle, p.power, p.spinX, p.spinY, false));
        }
        assertEquals(15, m.potted.size());
        assertEquals(8, (int) m.potted.get(14));
    }
}
