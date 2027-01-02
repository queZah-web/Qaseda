package com.qaseda.aimline;

import java.util.ArrayList;
import java.util.List;

/**
 * Remembers which balls are striped. Of two balls of one colour the whiter one is the stripe, which is
 * easy to see; once one of them is gone, the other is judged by what was seen of both before.
 */
final class Kinds {
    private static final class Known {
        double x, y, score;
        double[] hue;
    }

    /** What both balls of one colour looked like while both were there. */
    private static final class Pair {
        double[] hue;
        double solid, stripe;
        int n;
    }

    private List<Known> last = new ArrayList<>();
    private final List<Pair> pairs = new ArrayList<>();
    /** The balls last seen in our row of the display and in the other player's. */
    final List<Detector.Ball> ours = new ArrayList<>(), theirs = new ArrayList<>();
    /** How much has spoken for ours being the stripes in this game, less what spoke for the solids. */
    private double group;

    /** Corrects what one picture says, by all those before it. */
    void settle(Detector d, boolean[] stripes, double[] white) {
        int n = d.balls.size(), first = d.cueFound ? 1 : 0;
        // Something drawn over the table for a moment is not remembered.
        if (n - first > 15) return;
        if (n - first == 15 && last.size() < 12) {
            last.clear();
            group = 0;
            ours.clear();
            theirs.clear();
        }
        List<Known> now = new ArrayList<>();
        for (int i = first; i < n; i++) {
            Detector.Ball b = d.balls.get(i);
            if (b.black) continue;
            int twin = d.twin(i);
            double sure;
            if (twin >= 0) {
                double lead = white[i] - white[twin];
                sure = Math.max(-1, Math.min(1, 4 * lead));
                if (Math.abs(lead) > 0.15) learn(b.hue, Math.min(white[i], white[twin]), Math.max(white[i], white[twin]));
            } else {
                Pair p = pair(b.hue);
                sure = p == null ? stripes[i] ? 0.3 : -0.3
                        : Math.max(-0.8, Math.min(0.8, 3 * (white[i] - 0.6 * p.solid - 0.4 * p.stripe)));
            }
            if (b.caps > 0.06) sure = 1;
            Known k = new Known();
            k.x = b.x;
            k.y = b.y;
            k.hue = b.hue;
            // A ball that lies where it lay is the same ball, and was perhaps easier to tell before.
            for (Known o : last) {
                if (Math.hypot(o.x - b.x, o.y - b.y) < 0.15 * d.radius && Detector.apart(o.hue, b.hue) < 0.15) k.score = o.score;
            }
            // The same picture again is no new evidence: what told them apart best counts.
            if (Math.abs(sure) > Math.abs(k.score)) k.score = sure;
            stripes[i] = k.score > 0;
            now.add(k);
        }
        last = now;
    }

    private void learn(double[] hue, double solid, double stripe) {
        Pair p = pair(hue);
        if (p == null) {
            p = new Pair();
            p.hue = hue.clone();
            pairs.add(p);
        }
        // Balls roll, so the average over many pictures counts.
        p.n = Math.min(40, p.n + 1);
        p.solid += (solid - p.solid) / p.n;
        p.stripe += (stripe - p.stripe) / p.n;
    }

    private Pair pair(double[] hue) {
        Pair best = null;
        double near = 0.15;
        for (Pair p : pairs) {
            double d = Detector.apart(p.hue, hue);
            if (d < near) {
                near = d;
                best = p;
            }
        }
        return best;
    }

    /**
     * The group the display has shown to be ours so far in this game; one odd reading does not change it.
     * @param stripes how much this picture speaks for the stripes, below 0 for the solids
     */
    int group(double stripes) {
        // Groups never change during a game, and early on, with most balls still shown, it is plainest.
        double weight = Math.abs(group) < 6 ? 1 : 0.05;
        group = Math.max(-8, Math.min(8, group + weight * Math.max(-1.5, Math.min(1.5, stripes))));
        return group > 0 ? 2 : group < 0 ? 1 : 0;
    }
}
