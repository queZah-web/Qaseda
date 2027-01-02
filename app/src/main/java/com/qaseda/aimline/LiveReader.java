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
        /** Whether something lies over the table, such as the spin control. */
        boolean veiled;
        /** Whether the game itself draws the line from the cue ball to what it hits. */
        boolean guide;
        /** The radius balls touch each other with as the game's own ring shows it, in table widths; 0 if not seen yet. */
        double touch;
        /** The spin ball lying over the table, {x, y, radius}, or null. */
        double[] over;
        /** Once the balls rest after a shot: how they lay, {angle, power, side, top}, and how they lie. */
        com.qaseda.engine.Planner.Scene before, after;
        double[] played;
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

    /** A picture this size to fill and read next; not the one still needed for comparing. */
    int[] buffer(int size) {
        for (int i = 0; i < 2; i++) {
            if (buffers[i] == null || buffers[i].length != size) buffers[i] = new int[size];
            if (buffers[i] != clean) return buffers[i];
        }
        return new int[size];
    }

    /**
     * Reads a picture, which is changed in the process. Covered tells for every block of scale by scale
     * pixels whether we have drawn there; null if nothing was. At is when it was taken, in milliseconds.
     */
    Reading read(int[] px, int pw, int ph, boolean[] covered, int scale, long at) {
        if (clean == null || pw != w || ph != h) {
            w = pw;
            h = ph;
            clean = null;
            last = null;
            popupAt = null;
            held = null;
            Arrays.fill(rest, null);
        }
        Reading r = new Reading();
        if (last != null && !moving && veiled(px, covered, scale)) {
            if (veiledSince == 0) veiledSince = at;
            double[] dot = popup(px);
            if (dot != null) {
                popupSpin = steady(popupSpin, new double[] {dot[0] * popupScale, dot[1] * popupScale});
                popupRaw = Math.hypot(dot[0], dot[1]);
                veiledSince = at;
            }
            if (at - veiledSince < 6000) {
                // Something lies over the table, such as the spin control: the balls wait beneath it.
                r.seen = last;
                r.kinds = kinds;
                r.spin = popupSpin;
                r.veiled = true;
                r.guide = guide;
                r.over = popupBall;
                return r;
            }
            // It stays, so this is how the table looks now.
            last = null;
            held = null;
        }
        veiledSince = 0;
        boolean[] still = last == null ? null : still(px, covered, scale);
        boolean allStill = still != null;
        if (still != null) for (boolean s : still) allStill &= s;
        boolean same = allStill && !moving && lastAim != null && unchanged(px, covered, scale);
        uncover(px, covered, scale);
        Detector d;
        if (same) {
            d = last;
        } else if (allStill) {
            d = Detector.again(px, last, lastAim);
        } else {
            Layout l = model.players(px, w, h);
            d = model.detect(px, w, h, l.turn != Layout.UNKNOWN);
            centre(px, d, covered, scale);
            if (last != null) keepHidden(px, d, still);
            // Balls do not come out of nothing: words lie over the table, and are soon gone.
            if (last != null && !moving && last.cueFound && (d.veil != null || d.balls.size() > last.balls.size())) {
                if (strangeSince == 0) strangeSince = at;
                if (at - strangeSince < 4000) {
                    r.seen = last;
                    r.kinds = kinds;
                    r.spin = spin != null ? spin : popupSpin;
                    r.veiled = true;
                    r.guide = guide;
                    return r;
                }
            }
            strangeSince = 0;
            kinds = kinds(d, model.scene(d, l, px, w, h));
        }
        boolean rolled = moving;
        moving = last != null && !allStill && moved(last, d);
        // Balls that lie still are not to tremble with every reading.
        if (last != null && !allStill && !moving) settle(last, d);
        if (d.aim != null && !moving && !same && d.cueFound) followGuide(px, d, covered, scale);
        if (d.aim != null && lastAim != null && !moving && !same) {
            double turn = Math.abs(d.aim[0] * lastAim[1] - d.aim[1] * lastAim[0]);
            if (turn < 0.0004 && d.aim[0] * lastAim[0] + d.aim[1] * lastAim[1] > 0) d.aim = lastAim;
        }
        // The game's own line may be just what ours covers: then it still points the same way.
        if (d.aim == null && !moving && lastAim != null && covered != null) d.aim = lastAim;
        lastAim = moving ? null : d.aim;
        last = d.balls.isEmpty() ? null : d;
        clean = px;
        if (moving || d.aim == null || last == null) held = null;
        else if (!same) hold(px, covered, scale);
        r.seen = last;
        r.moving = moving;
        r.kinds = kinds;
        r.guide = guide;
        r.touch = touch;
        for (int i = 0; i < rest.length; i++) {
            double p = bars.get(i) == Model.PULL ? -1 : readPower(px, i);
            // The likeliest place comes first; the rest only matter if nothing happens there.
            if (r.power <= 0) r.power = Math.max(r.power, p);
        }
        if (spinAt == null && !searched) findSpin(px);
        searched = true;
        if (spinAt != null) {
            double[] dot = readSpin(px, spinAt[0], spinAt[1], (int) (0.06 * w));
            if (dot != null) {
                spin = steady(spin, dot);
                // Both show the same spin, so the small ball tells how far the big one's dot can go.
                double size = Math.hypot(dot[0], dot[1]);
                if (popupSpin != null && popupRaw > 0.3 && popupRaw < 0.97 && size > 0.2 && size < 0.97) {
                    popupScale = Math.max(0.6, Math.min(1.4, size / popupRaw));
                }
                popupSpin = null;
            }
            r.spin = dot == null ? null : spin;
        }
        // Without a dot beside the table, what was set in the popup holds for one shot.
        if (r.spin == null && popupSpin != null) {
            if (moving) popupSpin = new double[2];
            r.spin = popupSpin;
        }
        learn(r, rolled, at);
        return r;
    }

    /** Until it is known, nothing is drawn where it would be, as that would hide it for good. */
    private boolean guide = true;
    private final double[] touches = new double[9];
    private int touchesSeen;
    private double touch;

    /**
     * Most games show the cue ball's way to the first ball, and a ring where it will touch it. Being
     * the game's own, they are exact: the line need not be drawn again, and the ring puts the aim right
     * to a fraction of a pixel, which the far end of a long line needs.
     */
    private void followGuide(int[] px, Detector d, boolean[] covered, int scale) {
        Detector.Ball c = d.balls.get(0);
        double seenR = d.radius, r = model.touch(w, h), way = 1e9;
        Detector.Ball hit = null;
        for (int i = 1; i < d.balls.size(); i++) {
            Detector.Ball b = d.balls.get(i);
            double x = b.x - c.x, y = b.y - c.y, along = x * d.aim[0] + y * d.aim[1], off = Math.abs(x * d.aim[1] - y * d.aim[0]);
            if (along <= 0 || off >= 2 * r || along - Math.sqrt(4 * r * r - off * off) >= way) continue;
            way = along - Math.sqrt(4 * r * r - off * off);
            hit = b;
        }
        double l = model.left() * w + r, t = model.top() * h + r, right = model.right() * w - r, b = model.bottom() * h - r;
        if (d.aim[0] != 0) way = Math.min(way, ((d.aim[0] > 0 ? right : l) - c.x) / d.aim[0]);
        if (d.aim[1] != 0) way = Math.min(way, ((d.aim[1] > 0 ? b : t) - c.y) / d.aim[1]);
        int white = 0, seen = 0;
        for (double s = 1.6 * r; s < way - 1.3 * r; s += 2) {
            double x = c.x + s * d.aim[0], y = c.y + s * d.aim[1];
            if (hidden(x, y, covered, scale)) continue;
            seen++;
            double most = 0;
            for (double o = -2; o <= 2; o++) most = Math.max(most, white(px, x - o * d.aim[1], y + o * d.aim[0]));
            if (most > 0.35) white++;
        }
        if (seen >= 8) guide = white > 0.75 * seen;
        if (hit == null || way < Math.hypot(hit.x - c.x, hit.y - c.y) - 2.5 * r || way < 2.6 * r) return;
        // The ring may lie as far as the measures used say, or as the balls look.
        if (!ring(px, d, c, hit, r, covered, scale) && Math.abs(r - seenR) > 1) ring(px, d, c, hit, seenR, covered, scale);
    }

    /** Aims by the game's ring where balls of this radius would touch; false if there is none. */
    private boolean ring(int[] px, Detector d, Detector.Ball c, Detector.Ball hit, double touching, boolean[] covered, int scale) {
        double r = d.radius, bx = hit.x - c.x, by0 = hit.y - c.y, off = bx * d.aim[1] - by0 * d.aim[0];
        if (Math.abs(off) >= 2 * touching) return false;
        double way = bx * d.aim[0] + by0 * d.aim[1] - Math.sqrt(4 * touching * touching - off * off);
        double gx = c.x + way * d.aim[0], gy = c.y + way * d.aim[1];
        int rays = 72, n = 0;
        double[] cos = new double[rays], sin = new double[rays], edge = new double[rays];
        for (int i = 0; i < rays; i++) {
            double cx = Math.cos(i * 2 * Math.PI / rays), sx = Math.sin(i * 2 * Math.PI / rays), sum = 0, at = 0;
            boolean open = true;
            for (double q = 0.7 * r; q < 1.35 * r && open; q += 0.5) {
                double x = gx + q * cx, y = gy + q * sx;
                open = !hidden(x, y, covered, scale);
                double k = open ? white(px, x, y) : 0;
                sum += k;
                at += k * q;
            }
            // A thin stroke, not a ball's white side nor a line running outwards.
            if (!open || sum < 1 || sum > 12) continue;
            cos[n] = cx;
            sin[n] = sx;
            edge[n++] = at / sum;
        }
        double[] by = circle(cos, sin, edge, n, r, 20);
        if (by == null || Math.hypot(by[0], by[1]) > 0.3 * r || Math.abs(by[2]) > 0.25 * r) return false;
        double x = gx + by[0] - c.x, y = gy + by[1] - c.y, far = Math.hypot(x, y);
        // The ring is where the cue ball touches, so it tells how big balls really are for the game.
        double apart = Math.hypot(gx + by[0] - hit.x, gy + by[1] - hit.y) / 2;
        double wide = Math.max((model.right() - model.left()) * w, (model.bottom() - model.top()) * h);
        if (apart > 0.6 * r && apart < 1.4 * r) touches[touchesSeen++ % touches.length] = apart / wide;
        if (touchesSeen >= touches.length) {
            double[] sorted = touches.clone();
            Arrays.sort(sorted);
            touch = sorted[sorted.length / 2];
        }
        d.aim = new double[] {x / far, y / far};
        return true;
    }

    /**
     * Puts each ball's middle where its edge says. Lines, rings and other balls that touch it hide part
     * of the edge, so only the points that agree on one circle count.
     */
    private void centre(int[] px, Detector d, boolean[] covered, int scale) {
        boolean looks = model.looks != null && model.known(w, h);
        int rays = 72;
        for (Detector.Ball b : d.balls) {
            int cloth = looks && model.looks.inside(b.x, b.y) ? model.looks.near((int) b.x, (int) b.y) : d.cloth();
            double r = d.radius;
            double[] cos = new double[rays], sin = new double[rays], edge = new double[rays];
            int n = 0;
            for (int i = 0; i < rays; i++) {
                double c = Math.cos(i * 2 * Math.PI / rays), s = Math.sin(i * 2 * Math.PI / rays), before = -1;
                for (double t = 1.3 * r; t > 0.7 * r; t -= 0.5) {
                    double x = b.x + t * c, y = b.y + t * s;
                    if (hidden(x, y, covered, scale)) break;
                    double off = unlike(px, x, y, cloth);
                    // It has to be cloth outside, or something lies against the ball here.
                    if (before < 0 && off > 90) break;
                    if (off > 90) {
                        cos[n] = c;
                        sin[n] = s;
                        edge[n++] = t + 0.5 * (off - 90) / Math.max(1, off - before);
                        break;
                    }
                    before = off;
                }
            }
            double[] by = circle(cos, sin, edge, n, r, 24);
            if (by == null || Math.hypot(by[0], by[1]) > 0.2 * r) continue;
            b.x += by[0];
            b.y += by[1];
        }
    }

    /** How far a circle's middle lies from where these rays start, {x, y, more radius}, or null if too few of them agree. */
    private static double[] circle(double[] cos, double[] sin, double[] edge, int n, double r, int enough) {
        double dx = 0, dy = 0, dr = 0;
        for (double limit : new double[] {4, 2, 1, 0.7, 0.7}) {
            double[][] m = new double[3][4];
            int used = 0;
            for (int i = 0; i < n; i++) {
                double e = edge[i] - r;
                if (Math.abs(e - dx * cos[i] - dy * sin[i] - dr) > limit) continue;
                used++;
                double[] v = {cos[i], sin[i], 1, e};
                for (int p = 0; p < 3; p++) for (int q = 0; q < 4; q++) m[p][q] += v[p] * v[q];
            }
            double[] at = used < enough ? null : solve(m);
            if (at == null) return null;
            dx = at[0];
            dy = at[1];
            dr = at[2];
        }
        return new double[] {dx, dy, dr};
    }

    private static double[] solve(double[][] m) {
        for (int i = 0; i < 3; i++) {
            if (Math.abs(m[i][i]) < 1e-3) return null;
            for (int j = 0; j < 3; j++) {
                if (j == i) continue;
                double f = m[j][i] / m[i][i];
                for (int k = i; k < 4; k++) m[j][k] -= f * m[i][k];
            }
        }
        return new double[] {m[0][3] / m[0][0], m[1][3] / m[1][1], m[2][3] / m[2][2]};
    }

    /** How far the colour between these pixels is from the cloth's. */
    private double unlike(int[] px, double x, double y, int cloth) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        double fx = x - ix, fy = y - iy, sum = 0;
        for (int i = 0; i < 4; i++) {
            sum += ((i & 1) == 0 ? 1 - fx : fx) * (i < 2 ? 1 - fy : fy) * differ(px[(iy + (i >> 1)) * w + ix + (i & 1)], cloth);
        }
        return sum;
    }

    private boolean hidden(double x, double y, boolean[] covered, int scale) {
        int ix = (int) Math.round(x), iy = (int) Math.round(y);
        return ix < 1 || iy < 1 || ix >= w - 1 || iy >= h - 1 || covered != null && covered[iy / scale * ((w + scale - 1) / scale) + ix / scale];
    }

    private double white(int[] px, double x, double y) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        if (ix < 0 || iy < 0 || ix >= w - 1 || iy >= h - 1) return 0;
        double fx = x - ix, fy = y - iy, sum = 0;
        for (int i = 0; i < 4; i++) {
            int c = px[(iy + (i >> 1)) * w + ix + (i & 1)], least = Math.min(c >> 16 & 255, Math.min(c >> 8 & 255, c & 255));
            sum += ((i & 1) == 0 ? 1 - fx : fx) * (i < 2 ? 1 - fy : fy) * Math.max(0, least - 110) / 145.0;
        }
        return sum;
    }

    private final int[][] buffers = new int[2][];
    private double[] spin, popupSpin;
    private int[] popupAt;
    private double[] popupBall, disc;
    private long veiledSince, strangeSince;
    private double popupScale = 1, popupRaw;

    /** The same value as before unless the dot has really moved. */
    private static double[] steady(double[] was, double[] now) {
        return was != null && Math.hypot(was[0] - now[0], was[1] - now[1]) < 0.008 ? was : now;
    }

    /** Whether much of the table looks different all at once: more than any cue or rolling balls could hide. */
    private boolean veiled(int[] px, boolean[] covered, int scale) {
        int l = (int) (model.left() * w), t = (int) (model.top() * h), r = (int) (model.right() * w), b = (int) (model.bottom() * h);
        int cw = (w + scale - 1) / scale, all = 0, changed = 0, step = Math.max(4, (r - l) / 60);
        for (int y = t + step / 2; y < b; y += step) {
            for (int x = l + step / 2; x < r; x += step) {
                if (x < 0 || y < 0 || x >= w || y >= h || covered != null && covered[y / scale * cw + x / scale]) continue;
                all++;
                if (differ(px[y * w + x], clean[y * w + x]) > 45) changed++;
            }
        }
        return changed > 0.1 * all;
    }

    /** The dot on a big spin ball lying over the table, or null. */
    private double[] popup(int[] px) {
        int reach = (int) (0.15 * w);
        double[] dot = popupAt == null ? null : readSpin(px, popupAt[0], popupAt[1], reach);
        if (dot != null) return dot;
        popupAt = null;
        popupBall = null;
        int step = w / 40, tries = 0;
        for (int y = step; y < h; y += step) {
            for (int x = step; x < w; x += step) {
                if (!pale(px, x, y) || !pale(px, x + step / 2, y + step / 2) || ++tries > 25) continue;
                // To the middle of whatever is pale here.
                long sx = 0, sy = 0;
                int n = 0;
                for (int v = -2 * reach; v <= 2 * reach; v += 6) {
                    for (int u = -2 * reach; u <= 2 * reach; u += 6) {
                        if (!pale(px, x + u, y + v)) continue;
                        sx += u;
                        sy += v;
                        n++;
                    }
                }
                int cx = x + (int) (sx / n), cy = y + (int) (sy / n);
                dot = readSpin(px, cx, cy, reach);
                if (dot == null) continue;
                popupAt = new int[] {cx, cy};
                popupBall = disc;
                return dot;
            }
        }
        return null;
    }

    /** Places around the cue and the game's own line, {x, y}, and what was to be seen there when the aim was read. */
    private int[] heldAt, held;

    private void hold(int[] px, boolean[] covered, int scale) {
        Detector.Ball c = last.balls.get(0);
        int cw = (w + scale - 1) / scale, n = 0;
        int[] where = new int[2 * 110 * 25], value = new int[where.length];
        for (int way = -1; way <= 1; way += 2) {
            for (int i = 0; i < 110; i++) {
                double t = way * (1.5 + 0.15 * i) * c.r;
                for (int o = -12; o <= 12; o++) {
                    double s = 0.1 * o * c.r;
                    int x = (int) Math.round(c.x + t * lastAim[0] - s * lastAim[1]), y = (int) Math.round(c.y + t * lastAim[1] + s * lastAim[0]);
                    if (x < 0 || y < 0 || x >= w || y >= h || covered != null && covered[y / scale * cw + x / scale]) continue;
                    where[n] = y * w + x;
                    value[n++] = px[y * w + x];
                }
            }
        }
        heldAt = Arrays.copyOf(where, n);
        held = Arrays.copyOf(value, n);
    }

    /** Whether nothing around the cue has changed since the aim was last read. What we cover says nothing. */
    private boolean unchanged(int[] px, boolean[] covered, int scale) {
        if (held == null) return false;
        int cw = (w + scale - 1) / scale, seen = 0, changed = 0;
        for (int i = 0; i < held.length; i++) {
            int at = heldAt[i];
            if (covered != null && covered[at / w / scale * cw + at % w / scale]) continue;
            seen++;
            if (differ(px[at], held[i]) > 36) changed++;
        }
        return seen > 0.25 * held.length && changed < 3;
    }

    private com.qaseda.engine.Planner.Scene before;
    private double[] beforeSpin;
    private double beforePower;
    private long beforeAt;
    private boolean shot;

    /** Remembers how things lay when the power was let go, and compares once the balls lie still again. */
    private void learn(Reading r, boolean rolled, long at) {
        if (!moving && last != null && last.aim != null && r.power > 0.04 && (r.power >= beforePower || at - beforeAt > 200)) {
            before = model.scene(last, w, h);
            beforeSpin = r.spin == null ? new double[2] : r.spin;
            beforePower = r.power;
            beforeAt = at;
        }
        if (moving && !rolled) shot = before != null && at - beforeAt < 700;
        if (moving || !rolled || last == null) return;
        if (shot) {
            r.before = before;
            r.played = new double[] {Math.atan2(before.aim[1], before.aim[0]), beforePower, beforeSpin[0], beforeSpin[1]};
            r.after = model.scene(last, w, h);
        }
        shot = false;
        before = null;
        beforePower = 0;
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
        int known = last == null ? 0 : last.balls.size(), close;
        Detector.Ball[] around = new Detector.Ball[known];
        boolean looks = model.looks != null && model.known(w, h);
        for (int by = 0; by * scale < h; by++) {
            for (int bx = 0; bx < cw; bx++) {
                if (!covered[by * cw + bx]) continue;
                // Only balls near this block matter to it.
                close = 0;
                for (int k = 0; k < known; k++) {
                    Detector.Ball o = last.balls.get(k);
                    if (Math.abs(o.x - bx * scale) < reach + scale && Math.abs(o.y - by * scale) < reach + scale) around[close++] = o;
                }
                for (int y = by * scale; y < Math.min(h, (by + 1) * scale); y++) {
                    for (int x = bx * scale; x < Math.min(w, (bx + 1) * scale); x++) {
                        int i = y * w + x;
                        boolean cloth = last != null && x > l && x < r && y > t && y < b;
                        for (int k = 0; cloth && k < close; k++) {
                            Detector.Ball o = around[k];
                            cloth = Math.abs(o.x - x) > reach || Math.abs(o.y - y) > reach || Math.hypot(o.x - x, o.y - y) > reach;
                        }
                        // On the bare cloth an old aiming line may have been, so that is not trusted.
                        if (cloth) px[i] = 0xFF000000 | (looks && model.looks.inside(x, y) ? model.looks.near(x, y) : last.cloth());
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
        if (readSpin(px, x, y, (int) (0.06 * w)) != null) {
            spinAt = new int[] {x, y};
            return;
        }
        int step = w / 60;
        for (y = step; y < h && spinAt == null; y += step) {
            for (x = step; x < w; x += step) {
                boolean table = x > model.left() * w && x < model.right() * w && y > model.top() * h && y < model.bottom() * h;
                if (table || !pale(px, x, y) || readSpin(px, x, y, (int) (0.06 * w)) == null) continue;
                spinAt = new int[] {x, y};
                break;
            }
        }
    }

    /** The dot on a white ball beside the table, if the game shows one where its spin control is. */
    private double[] readSpin(int[] px, int cx, int cy, int reach) {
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
        disc = new double[] {mx, my, r};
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
        int top = 0;
        for (int i = 0; i < count.length; i++) if (count[i] > count[top]) top = i;
        if (count[top] < 8) return null;
        // From the widest row outwards, so that words nearby do not count.
        int lo = top, hi = top;
        while (lo > 0 && Math.max(count[lo - 1], count[Math.max(0, lo - 2)]) >= 0.2 * count[top]) lo--;
        while (hi < count.length - 1 && Math.max(count[hi + 1], count[Math.min(count.length - 1, hi + 2)]) >= 0.2 * count[top]) hi++;
        // All within reach, or it is something else.
        return lo <= 1 || hi >= count.length - 2 ? null : new int[] {lo, hi};
    }
}
