package com.fastclick.app;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

/**
 * Decides where to put troops down. Every game marks its allowed ground differently, so this relies on the one
 * thing they share: the number left goes down only when a troop really landed. Pure Java, unit tested.
 */
final class Landing {
    /** Places tried together, and troops sent together once a good place is known. */
    static final int TRY = 4, SEND = 10;
    /** Pixels between places at least; closer ones are the same to a game. */
    private static final int APART = 20;
    private static final int COLUMNS = 8;

    private final List<int[]> ground;
    private final int wanted;
    private final Deque<List<int[]>> untried = new ArrayDeque<>();
    private final List<int[]> good = new ArrayList<>();
    private List<int[]> sent = Collections.emptyList();
    private boolean trying, restarted;
    private int next, misses, extraMisses;
    /** After only some of a group landed: the ones still to tell apart, and how many of them are good. */
    private final Deque<int[]> mixed = new ArrayDeque<>();
    private int goodInMixed;

    /** ground is in the order to try; known are places that worked for the troop before; wanted is how many to use. */
    Landing(List<int[]> ground, List<int[]> known, int wanted) {
        this.ground = ground;
        this.wanted = Math.max(1, wanted);
        good.addAll(known.subList(0, Math.min(known.size(), this.wanted)));
        refill();
    }

    /** Places spread over an area, the outer ones first: the middle is usually where the enemy is. */
    static List<int[]> ground(int left, int top, int right, int bottom) {
        int w = right - left, h = bottom - top;
        int most = Math.max(3, Math.min(COLUMNS, Math.max(w, h) / APART)); // fewer in a tiny area
        int columns = w >= h ? most : Math.max(3, Math.round((float) most * w / h));
        int rows = h >= w ? most : Math.max(3, Math.round((float) most * h / w));
        List<int[]> out = new ArrayList<>();
        for (int ring = 0; ring * 2 < Math.min(columns, rows); ring++) {
            int r = ring, x1 = columns - 1 - ring, y1 = rows - 1 - ring;
            List<int[]> around = new ArrayList<>();
            for (int x = r; x <= x1; x++) around.add(new int[] {x, r});
            for (int y = r + 1; y <= y1; y++) around.add(new int[] {x1, y});
            if (y1 > r) for (int x = x1 - 1; x >= r; x--) around.add(new int[] {x, y1});
            if (x1 > r) for (int y = y1 - 1; y > r; y--) around.add(new int[] {r, y});
            // Neighbours are usually both allowed or both not, so go around in big steps.
            int step = Math.max(1, (around.size() + TRY - 1) / TRY);
            for (int from = 0; from < step; from++) {
                for (int i = from; i < around.size(); i += step) {
                    int[] c = around.get(i);
                    out.add(new int[] {left + (2 * c[0] + 1) * w / (2 * columns), top + (2 * c[1] + 1) * h / (2 * rows)});
                }
            }
        }
        return out;
    }

    private void refill() {
        untried.clear();
        List<int[]> rest = new ArrayList<>();
        for (int[] p : ground) if (!contains(good, p)) rest.add(p);
        for (int i = 0; i < rest.size(); i += TRY) untried.add(new ArrayList<>(rest.subList(i, Math.min(rest.size(), i + TRY))));
    }

    private static boolean contains(List<int[]> all, int[] p) {
        for (int[] q : all) if (q[0] == p[0] && q[1] == p[1]) return true;
        return false;
    }

    /** The places to press now, never more than are left. Empty when no place works. */
    List<int[]> next(long left) {
        int most = (int) Math.min(left, SEND);
        if (!mixed.isEmpty()) {
            trying = true;
            return sent = Collections.singletonList(mixed.poll());
        }
        // With one good place already, looking for more must not hold up the battle.
        trying = !untried.isEmpty() && good.size() < wanted && (good.isEmpty() || extraMisses < 3);
        if (trying) {
            List<int[]> group = untried.poll();
            int many = Math.min(most, good.isEmpty() ? TRY : Math.min(TRY, wanted - good.size()));
            if (group.size() > many) {
                untried.addFirst(new ArrayList<>(group.subList(many, group.size())));
                group = new ArrayList<>(group.subList(0, many));
            }
            return sent = group;
        }
        sent = new ArrayList<>();
        for (int i = 0; i < most && !good.isEmpty(); i++) sent.add(good.get(next++ % good.size()));
        return sent;
    }

    /** Learns from how much the number went down after pressing the places from next. */
    void landed(long fewer) {
        if (sent.isEmpty()) return;
        if (!trying) {
            misses = fewer > 0 ? 0 : misses + 1;
            if (misses < 2) return;
            misses = 0; // these places don't work any more
            good.clear();
            refill();
        } else if (fewer >= sent.size()) {
            good.addAll(sent);
        } else if (fewer <= 0) {
            if (!good.isEmpty()) extraMisses++;
        } else {
            mixed.addAll(sent);
            goodInMixed = (int) fewer;
            settle();
            return;
        }
        if (trying && goodInMixed > 0) {
            if (fewer > 0) goodInMixed--;
            settle();
        }
    }

    /** Stops telling a group apart as soon as the count alone says what the rest are. */
    private void settle() {
        if (goodInMixed >= mixed.size()) good.addAll(mixed);
        else if (goodInMixed > 0) return;
        mixed.clear();
        goodInMixed = 0;
    }

    /** Goes over all the ground once more; false when that was done already. */
    boolean restart() {
        if (restarted) return false;
        restarted = true;
        refill();
        return true;
    }

    List<int[]> good() {
        return good;
    }

    /** Follows the number while some troops are on their way down. */
    static final class Count {
        private final long left, least;
        private long last = Numbers.NONE, agreed = Numbers.NONE, odd = Numbers.NONE;
        private int gone, odds;

        Count(long left, int sent) {
            this.left = left;
            least = Math.max(0, left - sent);
        }

        /** Takes a reading. True once nothing more can change. */
        boolean read(long v) {
            if (v == Numbers.NONE) {
                // Many games take the number away together with the last troop.
                if (least == 0 && ++gone >= 3) agreed = 0;
                return agreed == 0;
            }
            gone = 0;
            if (v > left || v < least) { // misread; or, when it stays like this, the number before was
                odds = v == odd ? odds + 1 : 1;
                odd = v;
                if (odds >= 4) agreed = v;
                return odds >= 4;
            }
            odds = 0;
            if (v == last) agreed = v;
            last = v;
            return agreed == least;
        }

        /** The number now, or NONE when it could not be read. */
        long value() {
            return agreed;
        }
    }
}
