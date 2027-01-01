package com.qaseda.engine;

import java.util.Random;

/** The computer player: decides where to place the cue ball and what to play. */
public final class Bot {
    public static final int NATURAL = 0, PRO = 1, PERFECT = 2;
    /** Aim error in degrees and relative power error, per level. */
    private static final double[] AIM_ERROR = {0.75, 0.25, 0}, POWER_ERROR = {0.08, 0.04, 0};

    public static final class Play {
        /** Where to put the cue ball first, or null to leave it. */
        public double[] place;
        public double angle, power, spinX, spinY;
    }

    private Bot() {
    }

    /** Does not change the match. Takes up to a second or so: call it off the UI thread. */
    public static Play choose(Match m, int level, Random random) {
        Planner.Scene s = m.scene();
        Play play = new Play();
        if (m.breaking) {
            play.place = new double[] {Match.WIDTH * 0.25, Match.HEIGHT * (0.38 + 0.24 * random.nextDouble())};
            play.angle = Math.atan2(m.pos[1][1] - play.place[1], m.pos[1][0] - play.place[0])
                    + Math.toRadians(0.4 * random.nextGaussian());
            play.power = 0.94 + 0.06 * random.nextDouble();
            return play;
        }
        if (m.ballInHand) s.cue = play.place = place(m, s, random);
        Planner.Shot shot = Planner.best(s, level);
        play.angle = shot.angle;
        play.power = shot.power;
        play.spinX = shot.spinX;
        play.spinY = shot.spinY;
        for (int i = 0; i < 12 && AIM_ERROR[level] > 0; i++) {
            double angle = shot.angle + Math.toRadians(AIM_ERROR[level] * random.nextGaussian());
            double power = Math.max(0.05, Math.min(1, shot.power * (1 + POWER_ERROR[level] * random.nextGaussian())));
            // People miss, but rarely in a way that throws the whole game.
            if (Planner.risksBlack(s, angle, power, shot.spinX, shot.spinY)) continue;
            play.angle = angle;
            play.power = power;
            break;
        }
        return play;
    }

    private static double[] place(Match m, Planner.Scene s, Random random) {
        double[] best = m.pos[0].clone();
        double most = -1;
        for (int i = 0; i < 400; i++) {
            double[] at = {Match.WIDTH * random.nextDouble(), Match.HEIGHT * random.nextDouble()};
            if (!m.free(at[0], at[1])) continue;
            s.cue = at;
            double ease = Planner.ease(s);
            if (ease > most) {
                most = ease;
                best = at;
            }
        }
        return best;
    }
}
