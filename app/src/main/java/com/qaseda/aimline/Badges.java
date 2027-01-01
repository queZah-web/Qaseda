package com.qaseda.aimline;

import com.qaseda.engine.Planner;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads a player's row of little balls on the game's display: which balls that player has still to pot.
 * However many places there are, and however they are laid out, only the balls in them count.
 */
final class Badges {
    /** Colours further apart than this are not the same ball's. Little balls are drawn flatter than real ones. */
    private static final double SAME = 0.34;

    /** The balls shown inside this box, in no particular order; the black one is left out. */
    static List<Detector.Ball> read(int[] px, int w, int h, double x0, double y0, double x1, double y1) {
        int l = (int) Math.max(0, Math.min(x0, x1)), t = (int) Math.max(0, Math.min(y0, y1));
        int bw = (int) Math.min(w, Math.max(x0, x1)) - l, bh = (int) Math.min(h, Math.max(y0, y1)) - t;
        List<Detector.Ball> out = new ArrayList<>();
        if (bw < 12 || bh < 8) return out;
        int back = Detector.commonColor(px, w, l, t, l + bw, t + bh);
        boolean[] on = new boolean[bw * bh];
        for (int i = 0; i < on.length; i++) on[i] = ballLike(px[(t + i / bw) * w + l + i % bw], back);
        int[] stack = new int[on.length];
        List<int[]> found = new ArrayList<>();
        for (int i = 0; i < on.length; i++) {
            if (!on[i]) continue;
            int n = 0, size = 0, minX = bw, maxX = 0, minY = bh, maxY = 0;
            stack[n++] = i;
            on[i] = false;
            while (n > 0) {
                int k = stack[--n], x = k % bw, y = k / bw;
                size++;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                if (x > 0 && on[k - 1]) on[stack[n++] = k - 1] = false;
                if (x < bw - 1 && on[k + 1]) on[stack[n++] = k + 1] = false;
                if (y > 0 && on[k - bw]) on[stack[n++] = k - bw] = false;
                if (y < bh - 1 && on[k + bw]) on[stack[n++] = k + bw] = false;
            }
            int wide = maxX - minX + 1, high = maxY - minY + 1;
            // A ring or a frame is mostly hollow; a speck is nothing.
            if (Math.min(wide, high) < 7 || size < 0.45 * wide * high) continue;
            // Several that touch make one long patch.
            int across = Math.max(1, Math.round((float) wide / Math.min(wide, high)));
            int down = Math.max(1, Math.round((float) high / Math.min(wide, high)));
            for (int a = 0; a < across; a++) {
                for (int b = 0; b < down; b++) {
                    found.add(new int[] {l + minX + (2 * a + 1) * wide / (2 * across), t + minY + (2 * b + 1) * high / (2 * down),
                            Math.min(wide / across, high / down)});
                }
            }
        }
        int biggest = 0;
        for (int[] f : found) biggest = Math.max(biggest, f[2]);
        double brightest = 0;
        for (int[] f : found) {
            if (f[2] < 0.55 * biggest) continue;
            Detector.Ball b = Detector.look(px, w, h, f[0], f[1], f[2] / 2.0);
            if (b.hue == null || b.colored < 0.12) continue;
            brightest = Math.max(brightest, b.hue[3]);
            out.add(b);
        }
        // Places of balls already potted often stay, but faint.
        double least = 0.45 * brightest;
        out.removeIf(b -> b.hue[3] < least);
        return out;
    }

    private static boolean ballLike(int c, int back) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        if (Math.abs(r - (back >> 16 & 255)) + Math.abs(g - (back >> 8 & 255)) + Math.abs(b - (back & 255)) < 50) return false;
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        return max > 70 && max - min > 0.4 * max || min > 120;
    }

    /**
     * Puts what the display says into the scene: our group, and which balls are ours. Balls are in the
     * order of the detector's, from first on. Theirs is null if the other player's row is unknown.
     */
    static void apply(Planner.Scene s, Detector d, int first, List<Detector.Ball> ours, List<Detector.Ball> theirs, Kinds kinds) {
        s.shown = ours.size();
        int shownGroup = group(d, first, s.stripe, ours, theirs);
        s.group = kinds.group(shownGroup);
        if (ours.isEmpty() || s.group == 0) return;
        int n = s.stripe.length, known = 0, sure = 0;
        boolean[] mine = new boolean[n], odd = new boolean[n], lit = new boolean[n];
        for (int i = 0; i < n; i++) {
            Detector.Ball b = d.balls.get(first + i);
            if (i == s.black || b.hue == null) continue;
            lit[i] = near(b.hue, ours) < SAME && near(b.hue, ours) < nearestOther(b, d, first, ours);
        }
        for (int i = 0; i < n; i++) {
            if (i == s.black || !lit[i]) continue;
            int twin = d.twin(first + i) - first;
            // Of two alike the kind decides; one alone must be the one that is shown.
            boolean kind = s.stripe[i] == (s.group == 2);
            mine[i] = twin < 0 || !lit[twin] || kind;
            if (twin >= 0 && lit[twin] && s.stripe[i] == s.stripe[twin]) {
                kind = mine[i] = d.balls.get(first + i).pale > d.balls.get(first + twin).pale == (s.group == 2);
            }
            if (!mine[i]) continue;
            known++;
            odd[i] = !kind;
            if (kind) sure++;
        }
        // One that looks like the other kind may be its twin, with ours hidden: only if there is no other.
        if (sure > 0) for (int i = 0; i < n; i++) mine[i] &= !odd[i];
        // If what is shown is not on the table, the row shows potted balls, or was misread.
        if (known >= 0.6 * ours.size() && known <= ours.size() + 1) s.mine = mine;
    }

    /** A shown colour between two kinds of ball belongs to the nearer: whether another ball fits it better. */
    private static double nearestOther(Detector.Ball b, Detector d, int first, List<Detector.Ball> ours) {
        Detector.Ball shown = null;
        double near = 9;
        for (Detector.Ball o : ours) {
            double a = Detector.apart(b.hue, o.hue);
            if (a < near) {
                near = a;
                shown = o;
            }
        }
        if (shown == null) return 9;
        double other = 9;
        for (int i = first; i < d.balls.size(); i++) {
            Detector.Ball o = d.balls.get(i);
            if (o != b && !o.black && Detector.apart(o.hue, b.hue) > 0.2) other = Math.min(other, Detector.apart(o.hue, shown.hue));
        }
        return other;
    }

    private static double near(double[] hue, List<Detector.Ball> in) {
        double near = 9;
        for (Detector.Ball b : in) near = Math.min(near, Detector.apart(hue, b.hue));
        return near;
    }

    /** 1 if the row shows solids, 2 for stripes, 0 if there is nothing to tell by. */
    static int group(Detector d, int first, boolean[] stripe, List<Detector.Ball> ours, List<Detector.Ball> theirs) {
        if (ours.isEmpty() && (theirs == null || theirs.isEmpty())) return 0;
        if (theirs != null && !theirs.isEmpty() && !ours.isEmpty()) {
            // Numbers are white too, so compare the two sides.
            double a = white(ours), b = white(theirs);
            return a > 1.25 * b ? 2 : b > 1.25 * a ? 1 : 0;
        }
        List<Detector.Ball> shown = ours.isEmpty() ? theirs : ours;
        double lean = Math.max(-1, Math.min(1, 8 * (white(shown) - 0.3)));
        // Of each colour only one on the table: then its kind is the row's.
        for (Detector.Ball b : shown) {
            int at = -1, n = 0;
            for (int i = 0; i < stripe.length; i++) {
                if (Detector.apart(d.balls.get(first + i).hue, b.hue) > 0.2) continue;
                at = i;
                n++;
            }
            if (n == 1) lean += stripe[at] ? 0.3 : -0.3;
        }
        if (Math.abs(lean) < 0.15) return 0;
        return lean > 0 == (shown == ours) ? 2 : 1;
    }

    private static double white(List<Detector.Ball> in) {
        double sum = 0;
        for (Detector.Ball b : in) sum += b.light;
        return sum / in.size();
    }
}
