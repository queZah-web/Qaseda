package com.fastclick.app;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.junit.Test;

public class LandingTest {
    private static final List<int[]> NONE = new ArrayList<>();
    private int groups, wasted;

    /** Plays a battle and returns how many troops are left. */
    private long fight(Landing l, long left, Predicate<int[]> allowed) {
        groups = wasted = 0;
        while (left > 0 && groups < 200) {
            List<int[]> places = l.next(left);
            if (places.isEmpty()) {
                if (!l.restart()) break;
                continue;
            }
            assertTrue("sent more than are left", places.size() <= left);
            groups++;
            long fewer = places.stream().filter(allowed).count();
            wasted += places.size() - fewer;
            l.landed(fewer);
            left -= fewer;
        }
        return left;
    }

    @Test
    public void groundIsInsideSpreadAndStartsOutside() {
        for (int[] z : new int[][] {{0, 100, 540, 900}, {100, 0, 2000, 900}, {10, 10, 60, 60}}) {
            List<int[]> g = Landing.ground(z[0], z[1], z[2], z[3]);
            assertTrue(g.size() >= (z[2] - z[0] < 100 ? 9 : 20) && g.size() <= 64);
            assertEquals(g.size(), g.stream().map(p -> p[0] + "," + p[1]).distinct().count());
            for (int[] p : g) assertTrue(p[0] >= z[0] && p[0] < z[2] && p[1] >= z[1] && p[1] < z[3]);
            int[] first = g.get(0), last = g.get(g.size() - 1);
            assertTrue(first[0] - z[0] < (z[2] - z[0]) / 4);
            // The middle of a long area is a line, not a point.
            assertTrue(Math.abs(last[0] - (z[0] + z[2]) / 2) <= (z[2] - z[0]) / 4
                    && Math.abs(last[1] - (z[1] + z[3]) / 2) <= (z[3] - z[1]) / 4
                    || z[2] - z[0] > 2 * (z[3] - z[1]) && Math.abs(last[1] - (z[1] + z[3]) / 2) <= (z[3] - z[1]) / 6);
        }
    }

    @Test
    public void putsAllDownAroundABase() {
        List<int[]> g = Landing.ground(0, 0, 800, 800);
        Landing l = new Landing(g, NONE, 3);
        assertEquals(0, fight(l, 30, p -> p[0] < 100 || p[1] < 100 || p[0] > 700 || p[1] > 700));
        assertTrue("groups " + groups, groups <= 6);
        assertEquals(3, Math.min(3, l.good().size()));
    }

    @Test
    public void findsASmallAllowedCorner() {
        Landing l = new Landing(Landing.ground(0, 0, 800, 800), NONE, 3);
        assertEquals(0, fight(l, 30, p -> p[0] > 400 && p[0] < 500 && p[1] > 400 && p[1] < 500));
        assertEquals(1, l.good().size());
    }

    @Test
    public void stopsTellingApartOnceTheCountIsEnough() {
        List<int[]> g = Landing.ground(0, 0, 800, 800);
        int[] second = g.get(1);
        // Four together, then the first and the second alone; the count says that the other two are bad.
        Landing l = new Landing(g, NONE, 1);
        l.landed(l.next(30).stream().filter(p -> p == second).count());
        for (int i = 0; i < 2; i++) l.landed(l.next(29).get(0) == second ? 1 : 0);
        assertEquals(1, l.good().size());
        assertEquals(Landing.SEND, l.next(28).size());
        // Three of four: when the first turns out bad, the others must be good.
        Landing m = new Landing(g, NONE, 3);
        int[] first = g.get(0);
        m.landed(m.next(30).stream().filter(p -> p != first).count());
        m.landed(m.next(27).get(0) == first ? 0 : 1);
        assertEquals(3, m.good().size());
    }

    @Test
    public void triesFewerPlacesInATinyArea() {
        assertEquals(9, Landing.ground(100, 100, 145, 145).size());
        assertEquals(64, Landing.ground(0, 0, 800, 800).size());
    }

    @Test
    public void givesUpWhenNothingIsAllowed() {
        assertEquals(30, fight(new Landing(Landing.ground(0, 0, 800, 800), NONE, 3), 30, p -> false));
        assertTrue(groups <= 40);
    }

    @Test
    public void nextTroopStartsWhereTheLastOneLanded() {
        List<int[]> g = Landing.ground(0, 0, 800, 800);
        Landing first = new Landing(g, NONE, 2);
        fight(first, 10, p -> p[1] > 600);
        assertEquals(0, fight(new Landing(g, first.good(), 2), 20, p -> p[1] > 600));
        assertEquals(0, wasted);
        assertEquals(2, groups);
    }

    @Test
    public void movesOnWhenAPlaceStopsWorking() {
        List<int[]> g = Landing.ground(0, 0, 800, 800), old = new ArrayList<>();
        old.add(new int[] {50, 50});
        assertEquals(0, fight(new Landing(g, old, 1), 25, p -> p[0] > 600));
    }

    @Test
    public void countNeedsTwoReadings() {
        Landing.Count c = new Landing.Count(30, 4);
        assertFalse(c.read(26));
        assertTrue(c.read(26));
        assertEquals(26, c.value());
    }

    @Test
    public void countIgnoresMisreadings() {
        Landing.Count c = new Landing.Count(30, 4);
        assertFalse(c.read(3));
        assertFalse(c.read(80));
        assertFalse(c.read(30));
        assertFalse(c.read(Numbers.NONE));
        assertFalse(c.read(30));
        assertEquals(30, c.value());
    }

    @Test
    public void countCorrectsAWrongStart() {
        Landing.Count c = new Landing.Count(3, 3);
        for (int i = 0; i < 3; i++) assertFalse(c.read(27));
        assertTrue(c.read(27));
        assertEquals(27, c.value());
    }

    @Test
    public void missingNumberMeansNoneLeftOnlyAfterTheLastWereSent() {
        Landing.Count c = new Landing.Count(3, 3), more = new Landing.Count(9, 3);
        boolean done = false;
        for (int i = 0; i < 5; i++) {
            done = c.read(Numbers.NONE);
            assertFalse(more.read(Numbers.NONE));
        }
        assertTrue(done);
        assertEquals(0, c.value());
        assertEquals(Numbers.NONE, more.value());
    }

    @Test
    public void readsAmounts() {
        String[] text = {"x30", "X5", "×12", "30", "xl", "xO", "x1O", "O", "l", "x 7", "30x"};
        long[] value = {30, 5, 12, 30, 1, 0, 10, 0, 1, 7, 30};
        for (int i = 0; i < text.length; i++) assertEquals(text[i], value[i], Numbers.count(text[i]));
        for (String none : new String[] {"", "Archer", "xyz", "-"}) assertEquals(none, Numbers.NONE, Numbers.count(none));
        assertTrue(Numbers.marked("x30"));
        assertFalse(Numbers.marked("30"));
    }
}
