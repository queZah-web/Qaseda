package com.qaseda.aimline;

import java.util.Arrays;
import java.util.List;

/**
 * Follows the game picture by picture while our own lines lie over it: paints them out, finds the balls
 * again only when something has moved, and reads aim, power and spin as they change.
 */
final class LiveReader {
    /** What one picture shows. */
    static final class Reading {
        /** Balls and aim; null if no table was made out. */
        Detector seen;
        /** For each ball what to mark it as, see {@link LinesView}. */
        int[] kinds;
        /** Whether balls are rolling. */
        boolean moving;
        /** How far the power control is pulled, 0..1, or -1 if that cannot be told. */
        double power = -1;
        /** Where the dot on the spin ball is, each -1..1 with up as positive, or null. */
        double[] spin;
    }

    private static final int STEPS = 96;
    private final Model model;
    private int w, h;
    /** The last picture without our lines: what lay under them is taken from here. */
    private int[] clean;
    private Detector last;
    private double[] lastAim;
    /** Where the power control may be, each {from, to}, and how each looks at rest. */
    private final List<double[][]> bars;
    private final double[][][] rest;
    private boolean moving;
    private int[] kinds;

    LiveReader(Model model, List<double[][]> bars) {
        this.model = model;
        this.bars = bars;
        rest = new double[bars.size()][][];
    }

    /**
     * Reads a picture, which is changed in the process. Covered tells for every block of scale by scale
     * pixels whether we have drawn there; null if nothing was.
     */
    Reading read(int[] px, int pw, int ph, boolean[] covered, int scale) {
        if (clean == null || pw != w || ph != h) {
            w = pw;
            h = ph;
            clean = null;
            last = null;
            Arrays.fill(rest, null);
        }
        boolean[] still = last == null ? null : still(px, covered, scale);
        uncover(px, covered, scale);
        Reading r = new Reading();
        boolean allStill = still != null;
        if (still != null) for (boolean s : still) allStill &= s;
        Detector d;
        if (allStill) {
            d = Detector.again(px, last);
        } else {
            Layout l = model.players(px, w, h);
            d = model.detect(px, w, h, l.turn != Layout.UNKNOWN);
            if (last != null) keepHidden(px, d, still);
            kinds = kinds(d, model.scene(d, l, px, w, h));
        }
        moving = last != null && !allStill && moved(last, d);
        // Balls that lie still are not to tremble with every reading.
        if (last != null && !allStill && !moving) settle(last, d);
        if (d.aim != null && lastAim != null && !moving) {
            double turn = Math.abs(d.aim[0] * lastAim[1] - d.aim[1] * lastAim[0]);
            if (turn < 0.0012 && d.aim[0] * lastAim[0] + d.aim[1] * lastAim[1] > 0) {
                double x = 0.7 * lastAim[0] + 0.3 * d.aim[0], y = 0.7 * lastAim[1] + 0.3 * d.aim[1], n = Math.hypot(x, y);
                d.aim = new double[] {x / n, y / n};
            }
        }
        // The game's own line may be just what ours covers: then it still points the same way.
        if (d.aim == null && !moving && lastAim != null && covered != null) d.aim = lastAim;
        lastAim = moving ? null : d.aim;
        last = d.balls.isEmpty() ? null : d;
        clean = px;
        r.seen = last;
        r.moving = moving;
        r.kinds = kinds;
        for (int i = 0; i < rest.length; i++) {
            double p = bars.get(i) == Model.PULL ? -1 : readPower(px, i);
            // The likeliest place comes first; the rest only matter if nothing happens there.
            if (r.power <= 0) r.power = Math.max(r.power, p);
        }
        if (spinAt == null && !searched) findSpin(px);
        searched = true;
        if (spinAt != null) r.spin = readSpin(px, spinAt[0], spinAt[1]);
        return r;
    }

    /** The whole scene at once, for the auto player, which looks only now and then. */
    com.qaseda.engine.Planner.Scene scene(int[] px, int pw, int ph, boolean[] covered, int scale) {
        if (pw != w || ph != h) {
            w = pw;
            h = ph;
            clean = null;
            last = null;
        }
        uncover(px, covered, scale);
        Layout l = model.players(px, w, h);
        Detector d = model.detect(px, w, h, l.turn != Layout.UNKNOWN);
        last = d.balls.isEmpty() ? null : d;
        clean = px;
        return model.scene(d, l, px, w, h);
    }

    private static int[] kinds(Detector d, com.qaseda.engine.Planner.Scene s) {
        int[] out = new int[d.balls.size()];
        int first = d.cueFound ? 1 : 0;
        for (int i = 0; i < out.length; i++) {
            int k = i - first;
            out[i] = k < 0 ? LinesView.WHITE : d.balls.get(i).black ? LinesView.BLACK
                    : s.mine != null && s.mine[k] || s.mine == null && s.group != 0 && s.stripe[k] == (s.group == 2) ? LinesView.OURS
                    : s.stripe[k] ? LinesView.STRIPE : LinesView.BALL;
        }
        return out;
    }

    private void uncover(int[] px, boolean[] covered, int scale) {
        if (covered == null) return;
        int cw = (w + scale - 1) / scale;
        double reach = last == null ? 0 : 1.08 * last.radius;
        double l = model.left() * w, t = model.top() * h, r = model.right() * w, b = model.bottom() * h;
        for (int by = 0; by * scale < h; by++) {
            for (int bx = 0; bx < cw; bx++) {
                if (!covered[by * cw + bx]) continue;
                for (int y = by * scale; y < Math.min(h, (by + 1) * scale); y++) {
                    for (int x = bx * scale; x < Math.min(w, (bx + 1) * scale); x++) {
                        int i = y * w + x;
                        boolean cloth = last != null && x > l && x < r && y > t && y < b;
                        for (int k = 0; cloth && k < last.balls.size(); k++) {
                            Detector.Ball o = last.balls.get(k);
                            cloth = Math.abs(o.x - x) > reach || Math.abs(o.y - y) > reach || Math.hypot(o.x - x, o.y - y) > reach;
                        }
                        // On the bare cloth an old aiming line may have been, so that is not trusted.
                        if (cloth) px[i] = 0xFF000000 | (model.looks != null && model.known(w, h) && model.looks.inside(x, y) ? model.looks.near(x, y) : last.cloth());
                        else if (clean != null) px[i] = clean[i];
                    }
                }
            }
        }
    }

    /** For each ball, whether the picture is unchanged there. What we cover says nothing. */
    private boolean[] still(int[] px, boolean[] covered, int scale) {
        int cw = (w + scale - 1) / scale, n = last.balls.size();
        boolean[] out = new boolean[n];
        for (int k = 0; k < n; k++) {
            Detector.Ball b = last.balls.get(k);
            int changed = 0, all = 0;
            for (int i = 0; i < 48; i++) {
                double a = i * 2.39996, r = 1.02 * b.r * Math.sqrt((i + 0.5) / 48);
                int x = (int) Math.round(b.x + r * Math.cos(a)), y = (int) Math.round(b.y + r * Math.sin(a));
                if (x < 0 || y < 0 || x >= w || y >= h || covered != null && covered[y / scale * cw + x / scale]) continue;
                all++;
                if (differ(px[y * w + x], clean[y * w + x]) > 45) changed++;
            }
            out[k] = changed <= 0.06 * all;
        }
        return out;
    }

    private static int differ(int a, int b) {
        return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255)) + Math.abs((a & 255) - (b & 255));
    }

    private static Detector.Ball near(Detector d, Detector.Ball b, double within) {
        Detector.Ball best = null;
        for (Detector.Ball o : d.balls) {
            double far = Math.hypot(o.x - b.x, o.y - b.y);
            if (far >= within) continue;
            within = far;
            best = o;
        }
        return best;
    }

    /** A ball the cue passes over is still there if nothing else has moved. */
    private void keepHidden(int[] px, Detector d, boolean[] still) {
        Detector.Ball gone = null;
        int lost = 0;
        for (Detector.Ball b : last.balls) {
            if (near(d, b, 0.25 * b.r) != null) continue;
            lost++;
            gone = b;
        }
        if (lost != 1 || d.balls.size() != last.balls.size() - 1) return;
        int bare = 0, all = 0;
        for (int i = 0; i < 48; i++) {
            double a = i * 2.39996, r = 0.9 * gone.r * Math.sqrt((i + 0.5) / 48);
            int x = (int) Math.round(gone.x + r * Math.cos(a)), y = (int) Math.round(gone.y + r * Math.sin(a));
            all++;
            if (Detector.likeCloth(px[y * w + x], last.cloth())) bare++;
        }
        if (bare < 0.6 * all) d.balls.add(gone);
    }

    private static boolean moved(Detector a, Detector b) {
        int off = 0;
        for (Detector.Ball o : a.balls) if (near(b, o, 0.18 * o.r) == null) off++;
        for (Detector.Ball o : b.balls) if (near(a, o, 0.18 * o.r) == null) off++;
        return off > 0;
    }

    private static void settle(Detector was, Detector now) {
        for (Detector.Ball b : now.balls) {
            Detector.Ball o = near(was, b, 0.18 * b.r);
            if (o == null) continue;
            b.x = o.x;
            b.y = o.y;
            b.color = o.color;
        }
    }

    /** Average colours across the control at each step from rest to full. */
    private double[][] strip(int[] px, double[][] bar) {
        double x0 = bar[0][0], y0 = bar[0][1], x1 = bar[1][0], y1 = bar[1][1];
        double length = Math.hypot(x1 - x0, y1 - y0);
        if (length < 40) return null;
        double dx = (x1 - x0) / length, dy = (y1 - y0) / length;
        double[][] out = new double[STEPS][3];
        for (int i = 0; i < STEPS; i++) {
            double t = (i + 0.5) * length / STEPS;
            int n = 0;
            for (int o = -8; o <= 8; o += 2) {
                int x = (int) Math.round(x0 + t * dx - o * dy), y = (int) Math.round(y0 + t * dy + o * dx);
                if (x < 0 || y < 0 || x >= w || y >= h) continue;
                int c = px[y * w + x];
                out[i][0] += c >> 16 & 255;
                out[i][1] += c >> 8 & 255;
                out[i][2] += c & 255;
                n++;
            }
            for (int k = 0; k < 3; k++) out[i][k] /= Math.max(1, n);
        }
        return out;
    }

    private static double apart(double[] a, double[] b) {
        return Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) + Math.abs(a[2] - b[2]);
    }

    /** Compares the control with how it looks at rest: either it fills up, or a handle slides along it. */
    private double readPower(int[] px, int bar) {
        double[][] now = strip(px, bars.get(bar)), rest = this.rest[bar];
        if (now == null) return -1;
        // It is let go for the balls to roll, so right after that it is at rest.
        if (rest == null || moving) {
            this.rest[bar] = now;
            return -1;
        }
        int end = -1, changed = 0;
        for (int i = 0; i < STEPS; i++) {
            if (apart(now[i], rest[i]) < 40) continue;
            changed++;
            end = i;
        }
        if (changed < 2) return 0;
        double plain = 0;
        for (int i = 0; i < STEPS; i++) plain += Math.min(200, apart(now[i], rest[i]));
        double best = plain;
        int slid = 0;
        for (int p = 2; p < STEPS - 6; p++) {
            double cost = 0;
            for (int i = p; i < STEPS; i++) cost += Math.min(200, apart(now[i], rest[i - p]));
            cost *= (double) STEPS / (STEPS - p);
            if (cost < best) {
                best = cost;
                slid = p;
            }
        }
        return Math.min(1, (best < 0.25 * plain ? slid : end + 1) / (double) STEPS);
    }

    private int[] spinAt;
    private boolean searched;

    /** Looks where the spin control was shown to be, then all around the table. */
    private void findSpin(int[] px) {
        int x = Math.round(model.x[Model.SPIN_OPEN] * w), y = Math.round(model.y[Model.SPIN_OPEN] * h);
        if (readSpin(px, x, y) != null) {
            spinAt = new int[] {x, y};
            return;
        }
        int step = w / 60;
        for (y = step; y < h && spinAt == null; y += step) {
            for (x = step; x < w; x += step) {
                boolean table = x > model.left() * w && x < model.right() * w && y > model.top() * h && y < model.bottom() * h;
                if (table || !pale(px, x, y) || readSpin(px, x, y) == null) continue;
                spinAt = new int[] {x, y};
                break;
            }
        }
    }

    /** The dot on a white ball beside the table, if the game shows one where its spin control is. */
    private double[] readSpin(int[] px, int cx, int cy) {
        int reach = (int) (0.06 * w);
        // The ball's extent, from the rows and columns of white around the mark.
        int[] across = new int[2 * reach + 1], down = new int[2 * reach + 1];
        for (int y = -reach; y <= reach; y++) {
            for (int x = -reach; x <= reach; x++) {
                if (!pale(px, cx + x, cy + y)) continue;
                across[x + reach]++;
                down[y + reach]++;
            }
        }
        int[] xs = span(across, reach), ys = span(down, reach);
        if (xs == null || ys == null) return null;
        double bw = xs[1] - xs[0] + 1, bh = ys[1] - ys[0] + 1, r = (bw + bh) / 4;
        if (r < 0.008 * w || bw / bh < 0.8 || bw / bh > 1.25) return null;
        double mx = cx - reach + (xs[0] + xs[1]) / 2.0, my = cy - reach + (ys[0] + ys[1]) / 2.0, sx = 0, sy = 0;
        int n = 0, white = 0, all = 0;
        for (int y = (int) -r; y <= r; y++) {
            for (int x = (int) -r; x <= r; x++) {
                if (x * x + y * y > 0.85 * r * r) continue;
                all++;
                int qx = (int) Math.round(mx + x), qy = (int) Math.round(my + y);
                if (qx < 0 || qy < 0 || qx >= w || qy >= h) continue;
                int c = px[qy * w + qx], red = c >> 16 & 255, green = c >> 8 & 255, blue = c & 255;
                int max = Math.max(red, Math.max(green, blue)), min = Math.min(red, Math.min(green, blue));
                if (max > 110 && max - min > 0.55 * max) {
                    sx += x;
                    sy += y;
                    n++;
                } else if (min > 150) {
                    white++;
                }
            }
        }
        // One dot on a white ball, and nothing else.
        if (white < 0.6 * all || n < 0.006 * all || n > 0.25 * all) return null;
        double x = sx / n / (0.7 * r), y = -sy / n / (0.7 * r), size = Math.hypot(x, y);
        if (size < 0.07) return new double[2];
        return new double[] {x / Math.max(1, size), y / Math.max(1, size)};
    }

    private boolean pale(int[] px, int x, int y) {
        if (x < 0 || y < 0 || x >= w || y >= h) return false;
        int c = px[y * w + x];
        return Math.min(c >> 16 & 255, Math.min(c >> 8 & 255, c & 255)) > 140;
    }

    private static int[] span(int[] count, int middle) {
        int most = Arrays.stream(count).max().orElse(0), lo = -1, hi = -1;
        if (most < 8) return null;
        for (int i = 0; i < count.length; i++) {
            if (count[i] < 0.2 * most) continue;
            if (lo < 0) lo = i;
            hi = i;
        }
        // All within reach, or it is something else.
        return lo <= 1 || hi >= count.length - 2 ? null : new int[] {lo, hi};
    }
}
