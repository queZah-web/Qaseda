package com.qaseda.aimline;

import static org.junit.Assert.*;

import com.qaseda.engine.Bot;
import com.qaseda.engine.Match;
import com.qaseda.engine.Planner;

import org.junit.Test;

import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

public class MatchPlayTest {
    /** A whole match under eight-ball rules against the engine's own opponent. */
    private static final class MatchGame extends AutoPlayerTest.Game {
        final Match m;
        final boolean showGroup;
        final Random random;
        int waited, fouls;
        /** The display is always read as the opponent's turn. */
        boolean turnMisread;
        /** Nothing but the balls can be read. */
        boolean noDisplay;
        int early;

        MatchGame(long seed, boolean showGroup) {
            super(seed);
            random = new Random(seed);
            m = new Match(false, (int) (seed % 2), random);
            this.showGroup = showGroup;
            // The opponent is the one to break, as the first picture should be an ordinary table.
            m.turn = 1;
        }

        @Override Planner.Scene copy() {
            if (m.winner < 0 && m.turn == 1 && ++waited % 3 == 0) {
                Bot.Play p = Bot.choose(m, Bot.NATURAL, random);
                if (p.place != null) m.pos[0] = p.place;
                m.apply(m.simulate(p.angle, p.power, p.spinX, p.spinY, false));
            }
            Planner.Scene c = new Planner.Scene();
            c.right = Match.WIDTH;
            c.bottom = Match.HEIGHT;
            c.r = Match.R;
            c.maxSpeed = Match.MAX_SPEED;
            c.cue = m.pos[0] == null ? null : m.pos[0].clone();
            c.match = !noDisplay;
            c.myTurn = m.turn == 0 && !turnMisread && !noDisplay;
            c.group = !showGroup || m.group[0] == Match.OPEN ? 0 : m.group[0] == Match.SOLIDS ? 1 : 2;
            List<Boolean> stripes = new java.util.ArrayList<>();
            for (int b = 1; b < 16; b++) {
                if (m.pos[b] == null) continue;
                if (b == 8) c.black = c.balls.size();
                c.balls.add(m.pos[b].clone());
                stripes.add(b > 8);
            }
            c.stripe = new boolean[stripes.size()];
            for (int i = 0; i < c.stripe.length; i++) c.stripe[i] = stripes.get(i);
            c.aim = new double[] {Math.cos(aim), Math.sin(aim)};
            return c;
        }

        @Override double angle(double[] p) {
            return Math.atan2(p[1] - m.pos[0][1], p[0] - m.pos[0][0]);
        }

        @Override void hit(double power) {
            if (turnMisread && m.turn != 0) return;
            if (noDisplay && m.turn != 0) {
                early++;
                return;
            }
            assertEquals("played out of turn", 0, m.turn);
            assertEquals(-1, m.winner);
            shots++;
            Match.Call call = m.apply(m.simulate(aim, power, spinX, spinY, false));
            spinX = spinY = 0;
            if (call == Match.Call.WRONG_BALL || call == Match.Call.NO_HIT || call == Match.Call.SCRATCH) fouls++;
        }
    }

    private static void play(boolean shown) {
        play(shown, true);
    }

    private static void play(boolean shown, boolean display) {
        List<MatchGame> games = IntStream.range(0, 6).parallel().mapToObj(i -> {
            MatchGame g = new MatchGame(i, shown);
            g.noDisplay = !display;
            AutoPlayer.Controls c = g.controls();
            c.sure = true;
            new AutoPlayer(g, AutoPlayer.PERFECT, 2, c, true, 1, new Random(i)).start();
            for (int k = 0; k < 20000 && g.end == null && g.m.winner < 0; k++) g.queue.poll().run();
            return g;
        }).collect(Collectors.toList());
        long won = games.stream().filter(g -> g.m.winner == 0).count();
        int shots = games.stream().mapToInt(g -> g.shots).sum(), fouls = games.stream().mapToInt(g -> g.fouls).sum();
        System.out.printf("match, group %s: won %d/6, %d shots, %d fouls, %d too early%n", display ? shown ? "shown" : "hidden" : "and turn hidden", won, shots, fouls, games.stream().mapToInt(g -> g.early).sum());
        for (MatchGame g : games) assertTrue("ended " + g.end, g.m.winner >= 0);
        assertTrue(won >= 5);
        // Without the display, groups settled by the opponent's shots are only guessed at.
        assertTrue(fouls <= shots / (shown ? 20.0 : 5.0));
    }

    @Test public void playsEvenIfTheTurnIsAlwaysMisread() {
        MatchGame g = new MatchGame(2, true);
        g.turnMisread = true;
        new AutoPlayer(g, AutoPlayer.PERFECT, 2, g.controls(), true, 1, new Random(2)).start();
        for (int k = 0; k < 20000 && g.end == null && g.m.winner < 0; k++) g.queue.poll().run();
        assertTrue("ended " + g.end + " after " + g.shots, g.m.winner >= 0 && g.shots > 2);
    }

    @Test public void playsMatchesByTheRules() {
        play(true);
    }

    @Test public void managesWithoutAnyDisplay() {
        play(false, false);
    }

    @Test public void managesWithoutTheGroupDisplay() {
        play(false);
    }
}
