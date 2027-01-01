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

    /** Spreads the balls out, so that no neighbour shows at a ball's edge. */
    public void scatter() {
        try {
            java.lang.reflect.Field f = GameView.class.getDeclaredField("drawn");
            f.setAccessible(true);
            double[][] drawn = (double[][]) f.get(v);
            for (int b = 1; b < 16; b++) {
                v.match.pos[b] = new double[] {330 + 120 * (b % 5), 80 + 90 * (b / 5)};
                drawn[b] = v.match.pos[b].clone();
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** Rolls every ball over at random where it lies. */
    public void tumble(java.util.Random r) {
        try {
            java.lang.reflect.Field f = GameView.class.getDeclaredField("balls");
            f.setAccessible(true);
            BallArt art = (BallArt) f.get(v);
            for (int b = 1; b < 16; b++) for (int i = 0; i < 3; i++) art.rotate(b, 3 * r.nextFloat(), 3 * r.nextFloat());
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        v.invalidate();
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

    public double power() {
        return v.power;
    }

    public void spin(double x, double y) {
        v.spinX = x;
        v.spinY = y;
        v.invalidate();
    }

    /** A finger on the game's own view. */
    public void touch(int action, double x, double y) {
        v.onTouchEvent(android.view.MotionEvent.obtain(0, 0, action, (float) x, (float) y, 0));
    }

    public boolean over() {
        return v.state == GameView.State.OVER;
    }

    public boolean thinking() {
        return v.state == GameView.State.THINK;
    }
}
