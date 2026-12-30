package com.fastclick.app;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class SequenceTest {
    static Step step(int x, int count, int interval, int wait) {
        Step s = new Step(x, x);
        s.count = count;
        s.interval = interval;
        s.wait = wait;
        return s;
    }

    /** Plays a sequence and returns "x@time" for every tap. */
    static List<String> play(Sequence q, int window, int max, int limit) {
        List<String> out = new ArrayList<>();
        long now = 0;
        while (!q.finished() && out.size() < limit) {
            List<Sequence.Tap> batch = q.next(window, max);
            assertTrue(!batch.isEmpty() && batch.size() <= max);
            for (int i = 0; i < batch.size(); i++) {
                Sequence.Tap t = batch.get(i);
                if (i > 0) assertTrue(t.at >= batch.get(i - 1).at + batch.get(i - 1).press);
                out.add(t.x + "@" + (now + t.at));
            }
            now += q.duration();
        }
        return out;
    }

    @Test public void usesEachButtonsCountSpeedAndWait() {
        Sequence q = new Sequence(Arrays.asList(step(1, 3, 20, 500), step(2, 1, 0, 1000)), 2, 50);
        assertEquals(Arrays.asList("1@0", "1@20", "1@40", "2@560", "1@1610", "1@1630", "1@1650", "2@2170"),
                play(q, 100, 10, 99));
        assertEquals(2, q.round());
    }

    @Test public void batchingNeverChangesTheTiming() {
        List<Step> s = Arrays.asList(step(1, 7, 10, 35), step(2, 2, 130, 0), step(3, 5, 0, 5));
        assertEquals(play(new Sequence(s, 4, 15), 1, 1, 999), play(new Sequence(s, 4, 15), 100, 10, 999));
        assertEquals(4 * 14, play(new Sequence(s, 4, 15), 100, 10, 999).size());
    }

    @Test public void zeroRoundsNeverFinishes() {
        Sequence q = new Sequence(Arrays.asList(step(1, 1, 0, 0)), 0, 10);
        assertTrue(play(q, 100, 10, 5000).size() >= 5000);
        assertFalse(q.finished());
    }

    @Test public void emptySequenceIsFinished() {
        assertTrue(new Sequence(new ArrayList<>(), 0, 50).finished());
    }
}
