package com.qaseda.billiards;

import android.content.Context;
import android.view.View;

import com.qaseda.engine.Match;

/** Lets the tests of the auto player run this project's game. */
public final class RealGame {
    private final GameView v;

    public RealGame(Context context) {
        v = new GameView(context);
    }

    public View view() {
        return v;
    }

    public void start(boolean practice, int guide) {
        v.start(practice, 0);
        v.guide = guide;
    }

    public void tick() {
        v.tick(0.016f);
    }

    public Match match() {
        return v.match;
    }

    /** Where the cue really points, or NaN while it is not our turn to aim. */
    public double angle() {
        return v.state == GameView.State.AIM ? v.shownAngle : Double.NaN;
    }

    public boolean over() {
        return v.state == GameView.State.OVER;
    }

    public boolean thinking() {
        return v.state == GameView.State.THINK;
    }
}
