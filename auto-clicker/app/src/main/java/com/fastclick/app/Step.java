package com.fastclick.app;

/** One numbered button of the click sequence. */
final class Step {
    static final int MAX_COUNT = 100_000, MAX_INTERVAL = 600_000, MAX_WAIT = 86_400_000;

    /** Centre on the screen, in pixels. */
    int x, y;
    /** Clicks on this button in every round. */
    int count = 1;
    /** Milliseconds between clicks; 0 means the general speed. */
    int interval;
    /** Extra milliseconds to wait after this button, before the next one. */
    int wait;

    Step(int x, int y) {
        this.x = x;
        this.y = y;
    }
}
