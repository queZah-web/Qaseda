package com.qaseda.aimline;

/**
 * Makes up for the time a picture takes to arrive and lines to be shown: while the cue turns steadily
 * it tells where it will be by then. A cue at rest is never led, and a slowing one less and less.
 */
final class Lead {
    private static final long MOST_MS = 80;
    private double angle, speed;
    private long at;

    /** The aim to draw at showAt for what was read from the picture taken at this time. */
    double next(double read, long taken, long showAt) {
        long dt = taken - at;
        double turned = Math.atan2(Math.sin(read - angle), Math.cos(read - angle));
        if (at != 0 && dt <= 0) return read;
        double now = at == 0 || dt > 120 || Math.abs(turned) > 0.3 ? 0 : turned / dt;
        boolean same = now * speed > 0;
        // Only what two steps in a row agree on, and no faster than the slower of them.
        double sure = same ? Math.signum(now) * Math.min(Math.abs(now), Math.abs(speed)) : 0;
        speed = now;
        angle = read;
        at = taken;
        return read + sure * Math.max(0, Math.min(MOST_MS, showAt - taken));
    }
}
