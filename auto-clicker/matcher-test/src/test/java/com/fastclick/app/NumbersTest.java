package com.fastclick.app;

import static com.fastclick.app.Numbers.NONE;
import static org.junit.Assert.*;

import org.junit.Test;

public class NumbersTest {
    static void reads(long expected, String... texts) {
        for (String t : texts) assertEquals(t, expected, Numbers.parse(t));
    }

    @Test public void readsGroupedNumbers() {
        reads(1_000_000, "1,000,000", "1 000 000", "1.000.000", "1, 000, 000", "Gold: 1,000,000", "1000000", "+1,000,000!");
        reads(2_345_678, "2,345,678", "2.345,678", "2'345'678");
        reads(10_000, "10,000", "10 000", "10.000", "10000", "10K", "10 k");
        reads(999, "999");
        reads(0, "0");
    }

    @Test public void readsUnits() {
        reads(1_200_000, "1.2M", "1,2M", "1.20 M", "1200K");
        reads(3_000_000_000L, "3B");
        reads(12, "12.5", "12 Members");
    }

    @Test public void correctsLettersThatLookLikeDigits() {
        reads(1_000_000, "1,OOO,OOO", "l,000,000", "I,0O0,000", "1,000,00O");
        reads(1_500_000, "1,S00,000");
        reads(1_000_000, "١,٠٠٠,٠٠٠", "۱٬۰۰۰٬۰۰۰");
    }

    @Test public void ignoresTextWithoutNumbers() {
        reads(NONE, "", "Loot", "Solo", "—");
        reads(1_234_567, "0 1 234 567", "Lv\n1 234 567\n12");
    }

    @Test public void toleratesMissedSeparators() {
        reads(2_000_000, "2000 000", "2 000000", "2000,000");
        reads(1_999_999, "1999 999");
    }

    @Test public void neverInflatesPartialGroups() {
        reads(1234, "1234 56");
        reads(100_000, "100,000");
        reads(NONE, "Bills");
    }

    static final long[] MIN = {1_000_000, 2_000_000, 10_000};

    @Test public void needsEveryNumberToReachItsMinimum() {
        assertEquals(1, Numbers.decide(new long[] {1_000_000, 2_000_000, 10_000}, MIN, false, false));
        assertEquals(1, Numbers.decide(new long[] {9_000_000, 2_000_001, 99_000}, MIN, false, false));
        assertEquals(-1, Numbers.decide(new long[] {9_000_000, 1_999_999, 99_000}, MIN, false, false));
        assertEquals(-1, Numbers.decide(new long[] {999_999, NONE, NONE}, MIN, false, false));
        assertEquals(0, Numbers.decide(new long[] {1_000_000, NONE, 10_000}, MIN, false, false));
        assertEquals(-1, Numbers.decide(new long[] {1_000_000, NONE, 10_000}, MIN, false, true));
    }

    @Test public void anyNumberCanBeEnough() {
        assertEquals(1, Numbers.decide(new long[] {5, NONE, 10_000}, MIN, true, false));
        assertEquals(0, Numbers.decide(new long[] {5, NONE, 5}, MIN, true, false));
        assertEquals(-1, Numbers.decide(new long[] {5, 5, 5}, MIN, true, false));
        assertEquals(-1, Numbers.decide(new long[] {NONE, NONE, NONE}, MIN, true, true));
    }

    @Test public void trustsOnlyRepeatedReadings() {
        assertArrayEquals(new long[] {5, NONE}, Numbers.stable(new long[] {5, 7}, new long[] {5, 6}, null));
        assertArrayEquals(new long[] {5, 7}, Numbers.stable(new long[] {5, 7}, new long[] {4, 6}, new long[] {5, 7}));
        assertArrayEquals(new long[] {NONE}, Numbers.stable(new long[] {5}, null, null));
    }
}
