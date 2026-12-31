package com.fastclick.app;

/** One step of the plan. */
final class Step {
    static final int MAX_COUNT = 100_000, MAX_INTERVAL = 600_000, MAX_WAIT = 86_400_000;

    /** Press a place; wait for an image and press it; search until numbers suffice; wait out a loading screen. */
    static final int TAP = 0, IMAGE = 1, NUMBERS = 2, LOADING = 3;

    int type = TAP;
    /** IMAGE only: file name of the picture. */
    String image = "";
    /** IMAGE and LOADING: longest wait for it to appear, in ms, before going on; 0 means no limit. */
    int patience;
    /** IMAGE only: how long it must stay complete and still before it is pressed, in ms; 0 means not at all. */
    int steady = Steady.DEFAULT_MS;
    /** Centre on the screen, in pixels. */
    int x, y;
    /** Clicks in every round. */
    int count = 1;
    /** Milliseconds between clicks; 0 means the general speed. */
    int interval;
    /** Extra milliseconds to wait after this step, before the next one. */
    int wait;

    Step(int x, int y) {
        this.x = x;
        this.y = y;
    }

    static Step of(int type) {
        Step s = new Step(0, 0);
        s.type = type;
        if (type == LOADING) s.patience = 10_000;
        return s;
    }
}
