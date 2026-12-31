package com.fastclick.app;

/**
 * Tells when a picture on the screen is ready to be pressed: fully visible, in its own colours, and no longer
 * moving, growing or fading. Pure Java so it can be unit tested.
 */
final class Steady {
    /** Default time that a picture must stay unchanged, and the longest that can be asked for, in ms. */
    static final int DEFAULT_MS = 200, MAX_MS = 10_000;
    /** Mean colour difference above which the picture is still see-through, or behind something dark. */
    private static final int CLEAR = 20;
    private static final int SAME_PLACE = 1, SAME_COLOR = 4;
    private static final double SAME_SCORE = 0.02;
    /** A longer time than this between two changes is a pause, not lag. */
    private static final int LAG_MS = 1000;

    private final int needed;
    private ImageMatcher.Match first;
    private long since, gap;

    /** needed is how long the picture must stay unchanged; 0 accepts it right away. */
    Steady(int needed) {
        this.needed = needed;
    }

    /** Passes on what is on the screen at a time in ms (m is null when the picture isn't). True when it is ready. */
    boolean ready(ImageMatcher.Match m, long now) {
        if (m == null) {
            first = null;
            gap = 0;
            return false;
        }
        if (needed == 0) return true;
        if (first == null) {
            first = m;
            since = now;
        } else if (Math.abs(m.x - first.x) > SAME_PLACE || Math.abs(m.y - first.y) > SAME_PLACE
                || Math.abs(m.score - first.score) > SAME_SCORE || Math.abs(m.colorDiff - first.colorDiff) > SAME_COLOR) {
            gap = now - since;
            first = m;
            since = now;
        }
        // When the screen lags, a moving picture seems to stand still between two frames. Outwait that.
        long wait = gap > LAG_MS ? needed : Math.max(needed, 2 * gap);
        return m.colorDiff <= CLEAR && now - since >= wait;
    }
}
