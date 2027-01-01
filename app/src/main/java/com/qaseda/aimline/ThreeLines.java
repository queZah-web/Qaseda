package com.qaseda.aimline;

import com.qaseda.engine.Sim;

import java.util.ArrayList;
import java.util.List;

/**
 * The few lines worth looking at while aiming: the cue ball up to the ball it hits, where that ball
 * goes, and where the cue ball goes after. What follows depends on more than a picture can tell.
 */
final class ThreeLines {
    private ThreeLines() {
    }

    /** What is left of a whole shot. Full keeps both balls' ways to where they stop, for a known power. */
    static List<Sim.Track> of(List<Sim.Track> all, double l, double t, double r, double b, double radius, boolean full) {
        List<Sim.Track> out = new ArrayList<>();
        if (all.isEmpty() || all.get(0).ball != 0) return all;
        join(all, radius);
        Sim.Track cue = all.get(0), hit = null;
        int at = -1;
        for (int i = 1; i < cue.points.size() && hit == null; i++) {
            for (Sim.Track o : all) {
                if (o == cue || far(o.points.get(0), cue.points.get(i)) > 2.06 * radius) continue;
                hit = o;
                at = i;
                break;
            }
        }
        double[] table = {l + 1.15 * radius, t + 1.15 * radius, r - 1.15 * radius, b - 1.15 * radius};
        out.add(full ? cue : cut(cue, at, table, hit == null ? 3 : 1));
        if (hit != null) out.add(full ? hit : cut(hit, 0, table, 2));
        return out;
    }

    /** Makes the cue ball's second point the first at which it turns or meets a ball. */
    static void join(List<Sim.Track> all, double radius) {
        if (all.isEmpty() || all.get(0).ball != 0) return;
        List<double[]> p = all.get(0).points;
        while (p.size() > 2) {
            double turn = Math.atan2(p.get(2)[1] - p.get(1)[1], p.get(2)[0] - p.get(1)[0])
                    - Math.atan2(p.get(1)[1] - p.get(0)[1], p.get(1)[0] - p.get(0)[0]);
            if (Math.abs(Math.atan2(Math.sin(turn), Math.cos(turn))) > 0.01) return;
            for (int i = 1; i < all.size(); i++) if (far(all.get(i).points.get(0), p.get(1)) < 2.06 * radius) return;
            p.remove(1);
        }
    }

    private static double far(double[] a, double[] b) {
        return Math.hypot(a[0] - b[0], a[1] - b[1]);
    }

    /** A track up to its so many-th cushion after this point, or to where another ball turns it aside. */
    private static Sim.Track cut(Sim.Track t, int from, double[] table, int cushions) {
        for (int i = Math.max(1, from + 1); i < t.points.size() - 1; i++) {
            double[] p = t.points.get(i), a = t.points.get(i - 1), b = t.points.get(i + 1);
            boolean rail = p[0] < table[0] || p[1] < table[1] || p[0] > table[2] || p[1] > table[3];
            double turn = Math.atan2(b[1] - p[1], b[0] - p[0]) - Math.atan2(p[1] - a[1], p[0] - a[0]);
            if (Math.abs(Math.atan2(Math.sin(turn), Math.cos(turn))) < 0.2) continue;
            if (rail && --cushions > 0) continue;
            return t.upTo(i);
        }
        return t;
    }
}
