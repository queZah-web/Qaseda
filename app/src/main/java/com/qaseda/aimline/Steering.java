package com.qaseda.aimline;

import com.qaseda.engine.Planner;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * How a finger turns the cue in this game. Games differ: the cue points at the finger or away from it,
 * turns along with it, or goes by how far it moves sideways or up. Every drag whose outcome was seen
 * tells them apart, so that soon a single one puts the cue just where it should point.
 */
final class Steering {
    enum Way { FOLLOW, AWAY, TURN, SIDEWAYS, UPDOWN, STROKE, SLING }

    /** A drag, and where it should leave the cue. */
    static final class Plan {
        double[][] points;
        double ends;
        /** Where the finger starts to do its work, after games that ignore the first bit have taken notice. */
        private int start;
    }

    private static final class Seen {
        /** Where the cue pointed before and after. */
        double before, after;
        /** What the finger did: how far it went round the cue ball, where it ended, and how it got there. */
        double swept, end, stroke, dx, dy;
    }

    private static final int KEPT = 12;
    private static final double RIGHT = Math.toRadians(1.5);
    private final List<Seen> seen = new ArrayList<>();
    private Way way = Way.FOLLOW, knownWay;
    private double by = 1, knownBy;
    private int deaf;

    Steering(String known) {
        try {
            String[] k = known.split(" ");
            way = knownWay = Way.valueOf(k[0]);
            by = knownBy = Double.parseDouble(k[1]);
        } catch (RuntimeException e) {
            // Nothing known yet.
            knownWay = null;
        }
    }

    @Override
    public String toString() {
        return way + " " + String.format(Locale.ROOT, "%.4f", by);
    }

    void forget() {
        seen.clear();
        knownWay = null;
        way = Way.FOLLOW;
        by = 1;
    }

    /** Whether the last drags that were seen did what they should. */
    boolean sure() {
        if (seen.size() < 2) return false;
        for (int i = seen.size() - 2; i < seen.size(); i++) if (off(seen.get(i), way, by) > RIGHT) return false;
        return true;
    }

    /** Whether most drags did what they should, so that an odd reading now and then is just that. */
    boolean proven() {
        int right = 0;
        for (Seen s : seen) if (off(s, way, by) <= RIGHT) right++;
        return right >= 3 && right >= 0.6 * seen.size();
    }

    /** Learns from a drag after which the cue was seen to have come to rest. */
    void saw(Planner.Scene s, Plan plan, double before, double after) {
        // A game that is not listening just then says nothing about how it listens.
        boolean ignored = Math.abs(turn(after - before)) < 0.002 && Math.abs(turn(plan.ends - before)) > 0.03;
        if (ignored && ++deaf < 2) return;
        if (!ignored) deaf = 0;
        double[][] p = plan.points;
        double[] a = p[plan.start], b = p[p.length - 1];
        Seen n = new Seen();
        n.before = before;
        n.after = after;
        for (int i = 1; i < p.length; i++) n.swept += turn(round(s, p[i]) - round(s, p[i - 1]));
        n.end = round(s, b);
        n.stroke = Math.atan2(b[1] - p[0][1], b[0] - p[0][0]);
        n.dx = b[0] - a[0];
        n.dy = b[1] - a[1];
        seen.add(n);
        if (seen.size() > KEPT) seen.remove(0);
        fit();
    }

    private void fit() {
        double best = 1e9;
        Way w = way;
        double k = by;
        for (Way v : Way.values()) {
            for (double c : rates(v)) {
                double cost = cost(v, c) + doubt(v, c);
                if (cost < best) {
                    best = cost;
                    w = v;
                    k = c;
                }
            }
        }
        way = w;
        by = refined(w, k);
    }

    /** The more unusual, the more it takes to believe it. */
    private double doubt(Way v, double k) {
        if (v == knownWay && Math.abs(k / knownBy - 1) < 0.1) return 0;
        switch (v) {
            case FOLLOW: return 0.002;
            case AWAY: case STROKE: case SLING: return 0.006;
            case TURN: return 0.01 + 0.01 * Math.abs(Math.log(Math.abs(k))) + (k < 0 ? 0.005 : 0);
            default: return 0.04;
        }
    }

    private static boolean rated(Way v) {
        return v == Way.TURN || v == Way.SIDEWAYS || v == Way.UPDOWN;
    }

    private static double moved(Seen s, Way v) {
        return v == Way.TURN ? s.swept : v == Way.SIDEWAYS ? s.dx : s.dy;
    }

    /** What the drags seen suggest for how much the cue turns. */
    private List<Double> rates(Way v) {
        List<Double> out = new ArrayList<>();
        if (!rated(v)) {
            out.add(1.0);
            return out;
        }
        if (v == knownWay) out.add(knownBy);
        if (v == Way.TURN) {
            out.add(1.0);
            out.add(-1.0);
        }
        for (Seen s : seen) {
            double m = moved(s, v);
            if (Double.isNaN(s.before) || Math.abs(m) < (v == Way.TURN ? 0.05 : 25)) continue;
            // It may have gone round the other way, or more than once.
            for (int i = -1; i <= 1; i++) {
                double k = (turn(s.after - s.before) + 2 * Math.PI * i) / m, size = Math.abs(k) * (v == Way.TURN ? 1 : 300);
                if (size > 0.08 && size < 5) out.add(k);
            }
        }
        return out;
    }

    private double refined(Way v, double k) {
        if (!rated(v)) return 1;
        double sum = 0, all = 0;
        for (Seen s : seen) {
            double m = moved(s, v);
            if (Double.isNaN(s.before) || off(s, v, k) > 2 * RIGHT) continue;
            sum += m * (k * m + turn(s.after - s.before - k * m));
            all += m * m;
        }
        return all < (v == Way.TURN ? 0.01 : 900) ? k : sum / all;
    }

    private double cost(Way v, double k) {
        double sum = 0, all = 0, weight = 1;
        for (int i = seen.size() - 1; i >= 0; i--, weight *= 0.85) {
            if (Double.isNaN(seen.get(i).before) && rated(v)) continue;
            // One odd reading is no worse than another.
            sum += weight * Math.min(0.5, off(seen.get(i), v, k));
            all += weight;
        }
        return all == 0 ? 0 : sum / all;
    }

    private static double off(Seen s, Way v, double k) {
        double to;
        switch (v) {
            case FOLLOW: to = s.end; break;
            case AWAY: to = s.end + Math.PI; break;
            case STROKE: to = s.stroke; break;
            case SLING: to = s.stroke + Math.PI; break;
            default: to = s.before + k * moved(s, v);
        }
        return Double.isNaN(to) ? 0 : Math.abs(turn(s.after - to));
    }

    /** The drag that turns the cue from one direction to another, or as far that way as one drag can. */
    Plan plan(Planner.Scene s, double from, double to) {
        switch (way) {
            case AWAY: return pointing(s, from, to, Math.PI);
            case TURN: return turning(s, from, to);
            case SIDEWAYS: case UPDOWN: return sliding(s, from, to);
            case STROKE: return stroke(s, to, 0);
            case SLING: return stroke(s, to, Math.PI);
            default: return pointing(s, from, to, 0);
        }
    }

    /** Around the cue ball with the cue, which also serves games that only go by the turn. */
    private static Plan pointing(Planner.Scene s, double from, double to, double aside) {
        double by = turn(to - from), end = from + by + aside;
        List<double[]> p = new ArrayList<>();
        int start = around(s, p, from + aside, by);
        p.set(p.size() - 1, best(s, p.get(p.size() - 1), end));
        return plan(p, start, to);
    }

    private Plan turning(Planner.Scene s, double from, double to) {
        double sweep = turn(to - from) / by, most = 1.7 * Math.PI;
        sweep = Math.max(-most, Math.min(most, sweep));
        // Where the finger starts makes no difference, so where there is most room, as far out is more exact.
        double base = from, room = -1;
        for (int i = 0; i < 24; i++) {
            double a = from + i * Math.PI / 12, least = Math.min(reach(s, a), Math.min(reach(s, a + sweep / 2), reach(s, a + sweep)));
            if (least > room * 1.1) {
                room = least;
                base = a;
            }
        }
        List<double[]> p = new ArrayList<>();
        int start = around(s, p, base, sweep);
        p.set(p.size() - 1, best(s, p.get(p.size() - 1), base + sweep));
        return plan(p, start, from + by * sweep);
    }

    private Plan sliding(Planner.Scene s, double from, double to) {
        boolean flat = way == Way.SIDEWAYS;
        double lo = flat ? s.left : s.top, hi = flat ? s.right : s.bottom, span = 0.86 * (hi - lo), go = turn(to - from) / by;
        go = Math.round(Math.max(-span, Math.min(span, go)));
        double middle = (lo + hi) / 2, a = Math.round(middle - go / 2), lead = lead(s);
        // Well off the cue ball, which some games let one pick up.
        double cue = flat ? s.cue[1] : s.cue[0], across = flat ? (s.top + s.bottom) / 2 : (s.left + s.right) / 2;
        double wide = flat ? s.bottom - s.top : s.right - s.left;
        across = Math.round(across + (cue > across ? -0.22 : 0.22) * wide);
        List<double[]> p = new ArrayList<>();
        int n = Math.max(8, (int) (Math.abs(go) / 12));
        for (int i = 0; i < 4; i++) p.add(flat ? new double[] {a, across - lead * (4 - i) / 4} : new double[] {across - lead * (4 - i) / 4, a});
        for (int i = 0; i <= n; i++) p.add(flat ? new double[] {a + go * i / n, across} : new double[] {across, a + go * i / n});
        return plan(p, 4, from + by * go);
    }

    private static Plan stroke(Planner.Scene s, double to, double aside) {
        double dx = Math.cos(to + aside), dy = Math.sin(to + aside);
        double length = Math.min(0.8 * (s.right - s.left) / Math.max(0.01, Math.abs(dx)), 0.8 * (s.bottom - s.top) / Math.max(0.01, Math.abs(dy)));
        length = Math.min(length, 24 * s.r);
        double x = Math.round((s.left + s.right - length * dx) / 2), y = Math.round((s.top + s.bottom - length * dy) / 2);
        List<double[]> p = new ArrayList<>();
        for (int i = 0; i <= 14; i++) p.add(new double[] {x + length * dx * i / 14, y + length * dy * i / 14});
        p.set(14, whole(x, y, p.get(14), to + aside));
        return plan(p, 0, to);
    }

    private static Plan plan(List<double[]> p, int start, double ends) {
        Plan out = new Plan();
        out.points = p.toArray(new double[0][]);
        out.start = start;
        out.ends = ends;
        return out;
    }

    /** Far enough for any game to take it for a drag. */
    private static double lead(Planner.Scene s) {
        return Math.max(44, 2 * s.r);
    }

    /** First straight outwards, which turns nothing, until the game has noticed the finger; then around. */
    private static int around(Planner.Scene s, List<double[]> p, double from, double by) {
        double lead = lead(s), out = radius(s, from);
        double in = Math.max(1.8 * s.r, out - lead);
        for (int i = 0; i < 4; i++) p.add(at(s, from, in + (out - in) * i / 4));
        int n = Math.max(6, (int) Math.ceil(Math.abs(by) / 0.03));
        for (int i = 0; i <= n; i++) p.add(at(s, from + by * i / n, radius(s, from + by * i / n)));
        return 4;
    }

    private static double radius(Planner.Scene s, double a) {
        return Math.max(4 * s.r, Math.min(20 * s.r, reach(s, a)));
    }

    private static double[] at(Planner.Scene s, double a, double radius) {
        return new double[] {s.cue[0] + radius * Math.cos(a), s.cue[1] + radius * Math.sin(a)};
    }

    /** Games may know whole pixels only: the one around here that lies best in this direction. */
    private static double[] best(Planner.Scene s, double[] p, double a) {
        return whole(s.cue[0], s.cue[1], p, a);
    }

    private static double[] whole(double x, double y, double[] p, double a) {
        double[] best = p;
        double least = 1e9;
        for (int i = -6; i <= 6; i++) {
            for (int k = -6; k <= 6; k++) {
                double u = Math.round(p[0]) + i, v = Math.round(p[1]) + k, off = Math.abs(turn(Math.atan2(v - y, u - x) - a));
                if (off >= least) continue;
                least = off;
                best = new double[] {u, v};
            }
        }
        return best;
    }

    private static double round(Planner.Scene s, double[] p) {
        return Math.atan2(p[1] - s.cue[1], p[0] - s.cue[0]);
    }

    static double turn(double a) {
        return Math.atan2(Math.sin(a), Math.cos(a));
    }

    static double reach(Planner.Scene s, double a) {
        double dx = Math.cos(a), dy = Math.sin(a);
        double tx = dx > 0 ? (s.right - s.cue[0]) / dx : dx < 0 ? (s.left - s.cue[0]) / dx : 1e9;
        double ty = dy > 0 ? (s.bottom - s.cue[1]) / dy : dy < 0 ? (s.top - s.cue[1]) / dy : 1e9;
        return Math.min(tx, ty);
    }
}
