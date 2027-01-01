package com.qaseda.aimline;

import java.util.ArrayList;
import java.util.List;

/** Finds the balls on the cloth in a screenshot. Balls are solid discs; drawn lines are thin. */
final class Detector {
    static final class Ball {
        double x, y, r, white, dark;
        int color;
        boolean black;
    }

    /** Cue ball first when one was recognised. */
    final List<Ball> balls = new ArrayList<>();
    boolean cueFound;
    /** Unit direction of the shot, or null if the cue was not recognised. */
    double[] aim;
    double radius;

    private final int[] px;
    private final int w, h, left, top, cw, ch;

    private Detector(int[] px, int w, int h, int left, int top, int right, int bottom) {
        this.px = px;
        this.w = w;
        this.h = h;
        this.left = Math.max(0, left);
        this.top = Math.max(0, top);
        cw = Math.min(w, right) - this.left;
        ch = Math.min(h, bottom) - this.top;
    }

    /** @param guess expected ball radius in pixels; anything within about half of it is accepted */
    static Detector scan(int[] px, int w, int h, int left, int top, int right, int bottom, double guess) {
        Detector d = new Detector(px, w, h, left, top, right, bottom);
        if (d.cw > 8 * guess && d.ch > 8 * guess && guess > 2) d.find(guess);
        return d;
    }

    private void find(double guess) {
        float[] depth = depthMap(clothColor());
        // Ball centres are the deepest points; take them deepest first.
        double min = 0.65 * guess, max = 1.6 * guess;
        while (balls.size() < 24) {
            int best = -1;
            for (int i = 0; i < depth.length; i++) {
                if (depth[i] >= min && (best < 0 || depth[i] > depth[best])) best = i;
            }
            if (best < 0) break;
            double d = depth[best];
            // Average the plateau, as the deepest point is often several pixels wide.
            double sx = 0, sy = 0;
            int bx = best % cw, by = best / cw, count = 0, reach = (int) Math.ceil(1.5 * guess);
            for (int y = Math.max(0, by - reach); y <= Math.min(ch - 1, by + reach); y++) {
                for (int x = Math.max(0, bx - reach); x <= Math.min(cw - 1, bx + reach); x++) {
                    double away = Math.hypot(x - bx, y - by);
                    if (away <= 0.5 * guess && depth[y * cw + x] >= d - 1) {
                        sx += x;
                        sy += y;
                        count++;
                    }
                    if (away <= reach) depth[y * cw + x] = 0;
                }
            }
            if (d > max || nearPocket(sx / count, sy / count, guess)) continue;
            Ball b = new Ball();
            b.x = left + sx / count;
            b.y = top + sy / count;
            b.r = d;
            paint(b);
            balls.add(b);
        }
        if (balls.isEmpty()) return;
        // There is only one black ball: the darkest, if it is dark enough.
        Ball darkest = balls.get(0);
        for (Ball b : balls) if (b.dark > darkest.dark) darkest = b;
        darkest.black = darkest.dark > 0.35;
        double[] sizes = balls.stream().mapToDouble(b -> b.r).sorted().toArray();
        radius = sizes[sizes.length / 2];
        balls.sort((a, b) -> Double.compare(b.white, a.white));
        cueFound = balls.get(0).white > 0.75;
        if (cueFound) findAim(balls.get(0));
    }

    private boolean nearPocket(double x, double y, double r) {
        double py = Math.min(y, ch - y);
        return Math.hypot(Math.min(x, cw - x), py) < 1.8 * r || Math.hypot(x - cw / 2.0, py) < 1.5 * r;
    }

    private int clothColor() {
        int[] count = new int[4096];
        int best = 0;
        for (int y = 0; y < ch; y += 2) {
            for (int x = 0; x < cw; x += 2) {
                int key = key(at(left + x, top + y));
                if (++count[key] > count[best]) best = key;
            }
        }
        long r = 0, g = 0, b = 0, n = 0;
        for (int y = 0; y < ch; y += 2) {
            for (int x = 0; x < cw; x += 2) {
                int c = at(left + x, top + y);
                if (key(c) != best) continue;
                r += c >> 16 & 255;
                g += c >> 8 & 255;
                b += c & 255;
                n++;
            }
        }
        return (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
    }

    private static int key(int c) {
        return (c >> 20 & 15) << 8 | (c >> 12 & 15) << 4 | (c >> 4 & 15);
    }

    /** Distance from every cloth pixel to the nearest bare cloth. */
    private float[] depthMap(int cloth) {
        float[] d = new float[cw * ch];
        for (int y = 0; y < ch; y++) {
            for (int x = 0; x < cw; x++) {
                int c = at(left + x, top + y);
                int dr = (c >> 16 & 255) - (cloth >> 16 & 255), dg = (c >> 8 & 255) - (cloth >> 8 & 255);
                int db = (c & 255) - (cloth & 255);
                d[y * cw + x] = dr * dr + dg * dg + db * db > 45 * 45 ? 1e6f : 0;
            }
        }
        float s = 1.4142f;
        for (int y = 0; y < ch; y++) {
            for (int x = 0; x < cw; x++) {
                near(d, x, y, -1, 0, 1);
                near(d, x, y, 0, -1, 1);
                near(d, x, y, -1, -1, s);
                near(d, x, y, 1, -1, s);
            }
        }
        for (int y = ch - 1; y >= 0; y--) {
            for (int x = cw - 1; x >= 0; x--) {
                near(d, x, y, 1, 0, 1);
                near(d, x, y, 0, 1, 1);
                near(d, x, y, 1, 1, s);
                near(d, x, y, -1, 1, s);
            }
        }
        return d;
    }

    private void near(float[] d, int x, int y, int ox, int oy, float cost) {
        int nx = x + ox, ny = y + oy;
        float from = nx < 0 || ny < 0 || nx >= cw || ny >= ch ? 0 : d[ny * cw + nx];
        d[y * cw + x] = Math.min(d[y * cw + x], from + cost);
    }

    private void paint(Ball b) {
        double weight = 1e-6, r = 0, g = 0, bl = 0;
        int n = 0, white = 0, dark = 0, reach = (int) (0.75 * b.r);
        for (int y = -reach; y <= reach; y++) {
            for (int x = -reach; x <= reach; x++) {
                if (x * x + y * y > reach * reach) continue;
                int c = at((int) b.x + x, (int) b.y + y);
                int cr = c >> 16 & 255, cg = c >> 8 & 255, cb = c & 255;
                n++;
                if (isWhite(c)) white++;
                if (Math.max(cr, Math.max(cg, cb)) < 75) dark++;
                double k = Math.max(cr, Math.max(cg, cb)) - Math.min(cr, Math.min(cg, cb));
                weight += k;
                r += k * cr;
                g += k * cg;
                bl += k * cb;
            }
        }
        b.white = (double) white / n;
        int cr = (int) (r / weight), cg = (int) (g / weight), cb = (int) (bl / weight);
        // A black ball's own colour would not show up as a line on the cloth.
        boolean grey = Math.max(cr, Math.max(cg, cb)) < 110 || weight / n < 40;
        b.dark = (double) dark / n;
        b.color = grey ? 0xFFB8BECC
                : 0xFF000000 | cr << 16 | cg << 8 | cb;
    }

    /** The thick white stroke between cue tip and cue ball lies opposite to the shot. */
    private void findAim(Ball cue) {
        // Follow each direction until the white ends: the longest run is the most precise one.
        int best = 0, first = 0, last = 0, steps = 2880;
        for (int i = 0; i < steps; i++) {
            double a = 2 * Math.PI * i / steps, dx = Math.cos(a), dy = Math.sin(a);
            int hit = 0, misses = 0;
            for (double t = 1.5; t <= 20 && misses < 15; t += 0.1) {
                int before = hit;
                for (double o = -0.2; o <= 0.2; o += 0.1) {
                    if (isWhite(at((int) Math.round(cue.x + cue.r * (t * dx - o * dy)),
                            (int) Math.round(cue.y + cue.r * (t * dy + o * dx))))) hit++;
                }
                misses = hit == before ? misses + 1 : 0;
            }
            if (hit > best) {
                best = hit;
                first = i;
            }
            if (hit == best) last = i;
        }
        // At least two ball radii of solid white; a thin guide line does not reach that.
        if (best < 100) return;
        double a = 2 * Math.PI * (last - first < steps / 20 ? (first + last) / 2.0 : first) / steps;
        aim = new double[] {-Math.cos(a), -Math.sin(a)};
    }

    private int at(int x, int y) {
        return x < 0 || y < 0 || x >= w || y >= h ? 0 : px[y * w + x];
    }

    private static boolean isWhite(int c) {
        return Math.min(c >> 16 & 255, Math.min(c >> 8 & 255, c & 255)) > 185;
    }
}
