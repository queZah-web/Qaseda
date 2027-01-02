package com.qaseda.aimline;

/**
 * Makes up for the time a picture takes to arrive and lines to be shown: while the cue turns it tells
 * where it will be at any moment until the next picture. A cue at rest is never led, and one that
 * slows down less and less.
 */
final class Lead {
    /** Further ahead than this nothing can be told. */
    static final long MOST_MS = 80;
    /** Turning slower than this, in radians a millisecond, is as good as resting. */
    private static final double REST = 9e-5;
    private double angle, speed, gain, step;
    private long at;
    private boolean turning;

    /** The aim to draw at showAt for what was read from the picture taken at this time. */
    synchronized double next(double read, long taken, long showAt) {
        long dt = taken - at;
        if (at != 0 && dt <= 0) return read;
        double turned = Math.atan2(Math.sin(read - angle), Math.cos(read - angle));
        double now = at == 0 || dt > 120 || Math.abs(turned) > 0.3 ? 0 : turned / dt;
        // Only what two steps in a row agree on.
        turning = now * speed > 0 && Math.abs(now) > REST;
        gain = turning ? (now - speed) / ((dt + step) / 2) : 0;
        speed = now;
        step = dt;
        angle = read;
        at = taken;
        return at(showAt);
    }

    /** The aim to draw at this time, going by the last picture. */
    synchronized double at(long showAt) {
        if (!turning) return angle;
        double ahead = Math.max(0, Math.min(MOST_MS, showAt - at));
        // Half of any change in speed is taken to last. It may slow down, but is never led faster than it goes.
        double mean = speed + 0.5 * gain * (step + ahead) / 2;
        if (mean * speed <= 0) return angle;
        return angle + ahead * Math.signum(speed) * Math.min(Math.abs(mean), Math.abs(speed));
    }

    synchronized boolean turning() {
        return turning;
    }

    /** No picture has come for too long: the cue has most likely stopped where it was last seen. */
    synchronized double stop() {
        turning = false;
        return angle;
    }
}
