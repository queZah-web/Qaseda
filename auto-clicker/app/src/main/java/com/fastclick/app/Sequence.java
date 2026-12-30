package com.fastclick.app;

import java.util.ArrayList;
import java.util.List;

/** Turns the buttons and rounds into timed taps. Pure Java so it can be unit tested. */
final class Sequence {
    static final class Tap {
        final int x, y;
        /** Start, in ms after the start of its batch. */
        final int at;
        /** How long the finger stays down, in ms. */
        final int press;

        Tap(int x, int y, int at, int press) {
            this.x = x;
            this.y = y;
            this.at = at;
            this.press = press;
        }
    }

    private final List<Step> steps;
    private final int rounds, generalInterval;
    private int step, click, round = 1;
    private boolean finished;
    private int duration;

    /** rounds = 0 repeats until stopped. */
    Sequence(List<Step> steps, int rounds, int generalInterval) {
        this.steps = steps;
        this.rounds = rounds;
        this.generalInterval = generalInterval;
        finished = steps.isEmpty();
    }

    boolean finished() { return finished; }

    /** The round that the next tap belongs to, starting at 1. */
    int round() { return round; }

    /** Milliseconds from the start of the last batch until the next one is due. */
    int duration() { return duration; }

    /** The taps that start within the next windowMs, at least one and at most max. */
    List<Tap> next(int windowMs, int max) {
        List<Tap> out = new ArrayList<>();
        int at = 0;
        while (!finished && out.size() < max && (out.isEmpty() || at < windowMs)) {
            Step s = steps.get(step);
            int interval = s.interval > 0 ? s.interval : generalInterval;
            out.add(new Tap(s.x, s.y, at, Math.max(1, Math.min(40, interval / 2))));
            at += interval;
            if (++click < s.count) continue;
            click = 0;
            at += s.wait;
            if (++step < steps.size()) continue;
            step = 0;
            if (rounds > 0 && round == rounds) finished = true;
            else round++;
        }
        duration = at;
        return out;
    }
}
