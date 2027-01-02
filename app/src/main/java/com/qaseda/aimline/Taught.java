package com.qaseda.aimline;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * What one game looks like, learned from a picture on which the user marked the balls. Afterwards a
 * ball is any disc of that size that the empty table does not show, whatever is painted on it, so
 * balls stay balls while they roll.
 */
final class Taught {
    private static final int FORMAT = 1, ANGLES = 48, BINS = 512;

    final int w, h, left, top, right, bottom;
    final double radius;
    /** The screen as it looks without balls or cue. */
    private final int[] empty;
    /** The usual shade around each place: tells bare cloth where something lay when this was learned. */
    private int[] around;
    private int cell, columns;
    private float[] cue, black;
    private boolean[] stick;
    /** Edge score a disc needs to count as a ball. */
    private double limit = 0.35;

    private Taught(int[] empty, int w, int h, int left, int top, int right, int bottom, double radius) {
        this.empty = empty;
        this.w = w;
        this.h = h;
        this.left = Math.max(0, left);
        this.top = Math.max(0, top);
        this.right = Math.min(w, right);
        this.bottom = Math.min(h, bottom);
        this.radius = radius;
    }

    /**
     * @param balls centres of every ball, the cue ball first
     * @param black index of the black ball, or -1
     * @param tip   the far end of the cue, or null if it was not shown
     */
    static Taught learn(int[] px, int w, int h, int left, int top, int right, int bottom, double guess,
            List<double[]> marks, int black, double[] tip) {
        double radius = marks.size() < 4 ? guess : size(px, w, h, marks, guess);
        List<double[]> balls = new ArrayList<>();
        for (double[] m : marks) balls.add(new Taught(px, w, h, left, top, right, bottom, radius).centre(px, m));
        Taught t = new Taught(px.clone(), w, h, left, top, right, bottom, radius);
        t.survey();
        double[] c = balls.get(0);
        t.cue = t.shades(px, c);
        if (black > 0) t.black = t.shades(px, balls.get(black));
        if (tip != null) t.learnStick(px, c, tip);
        double[] edges = new double[balls.size()];
        int n = 0;
        for (double[] b : balls) {
            edges[n++] = t.edge(px, b[0], b[1], radius);
            int reach = (int) Math.ceil(1.2 * radius);
            for (int y = -reach; y <= reach; y++) {
                for (int x = -reach; x <= reach; x++) {
                    if (x * x + y * y <= reach * reach) t.clear((int) b[0] + x, (int) b[1] + y);
                }
            }
        }
        // A mark or two may have been off; they say nothing of how balls look.
        Arrays.sort(edges);
        t.complete = n > 1;
        if (t.complete) {
            double[] scores = new double[n];
            for (int i = 0; i < n; i++) scores[i] = BallNet.get().near(px, w, h, balls.get(i)[0], balls.get(i)[1], radius);
            Arrays.sort(scores);
            t.least = Math.min(BallNet.SURE, Math.max(1, 0.8 * scores[n / 8]));
        }
        t.limit = n == 0 ? 0.35 : Math.max(0.3, Math.min(0.5, 0.65 * edges[n / 4]));
        return t;
    }

    private void clear(int x, int y) {
        if (x >= left && y >= top && x < right && y < bottom) empty[y * w + x] = near(x, y);
    }

    /** The cloth's colour there, as it is with nothing on it. */
    int near(int x, int y) {
        return around[(y - top) / cell * columns + (x - left) / cell];
    }

    /** Medians over areas much larger than a ball or even a full rack. */
    private void survey() {
        cell = Math.max(4, (int) (2 * radius));
        columns = (right - left + cell - 1) / cell;
        int rows = (bottom - top + cell - 1) / cell, step = Math.max(1, (int) (radius / 4)), reach = (int) (9 * radius);
        around = new int[columns * rows];
        for (int i = 0; i < around.length; i++) {
            int cx = left + i % columns * cell + cell / 2, cy = top + i / columns * cell + cell / 2, n = 0;
            int[][] count = new int[3][256];
            for (int y = Math.max(top, cy - reach); y < Math.min(bottom, cy + reach); y += step) {
                for (int x = Math.max(left, cx - reach); x < Math.min(right, cx + reach); x += step) {
                    int c = empty[y * w + x];
                    count[0][c >> 16 & 255]++;
                    count[1][c >> 8 & 255]++;
                    count[2][c & 255]++;
                    n++;
                }
            }
            for (int k = 0; k < 3; k++) {
                int v = 0;
                for (int sum = count[k][0]; sum <= n / 2 && v < 255; sum += count[k][++v]) ;
                around[i] = around[i] << 8 | v;
            }
        }
    }

    /** Whether this pixel shows the table itself. */
    boolean bare(int x, int y, int c) {
        if (x < 0 || y < 0 || x >= w || y >= h) return true;
        return alike(c, empty[y * w + x]) || x >= left && y >= top && x < right && y < bottom && alike(c, near(x, y));
    }

    /** The same shade, allowing for somewhat different light. */
    private static boolean alike(int a, int b) {
        int r = a >> 16 & 255, g = a >> 8 & 255, l = a & 255;
        int cr = b >> 16 & 255, cg = b >> 8 & 255, cb = b & 255;
        if (Math.abs(r - cr) + Math.abs(g - cg) + Math.abs(l - cb) < 34) return true;
        double k = (double) (r * cr + g * cg + l * cb) / Math.max(1, cr * cr + cg * cg + cb * cb);
        if (k < 0.72 || k > 1.22) return false;
        double dr = r - k * cr, dg = g - k * cg, db = l - k * cb;
        return dr * dr + dg * dg + db * db < 20 * 20;
    }

    /** Ball centres in this picture. */
    List<double[]> find(int[] px) {
        return find(px, false);
    }

    /** @param fresh while nothing is known about what lies on the table: go by the usual shades alone */
    List<double[]> find(int[] px, boolean fresh) {
        int cw = right - left, ch = bottom - top;
        int[] sums = new int[(cw + 1) * ch];
        for (int y = 0; y < ch; y++) {
            for (int x = 0, i = y * (cw + 1); x < cw; x++, i++) {
                int c = px[(top + y) * w + left + x];
                boolean bare = fresh ? alike(c, near(left + x, top + y)) : bare(left + x, top + y, c);
                sums[i + 1] = sums[i] + (bare ? 0 : 1);
            }
        }
        double r = 0.88 * radius;
        int step = Math.max(1, (int) Math.round(radius / 12)), rows = (int) (r / Math.max(1, step));
        List<double[]> found = new ArrayList<>();
        for (int y = (int) r; y < ch - (int) r; y += step) {
            for (int x = (int) r; x < cw - (int) r; x += step) {
                // Something in the middle and around it, before counting properly.
                int line = y * (cw + 1);
                if (sums[line + x + (int) r] - sums[line + x - (int) r] < 1.3 * r) continue;
                int on = 0, all = 0;
                for (int k = -rows; k <= rows; k++) {
                    int dy = k * step, half = (int) Math.sqrt(r * r - dy * dy), at = (y + dy) * (cw + 1) + x;
                    if (half == 0) continue;
                    on += sums[at + half] - sums[at - half];
                    all += 2 * half;
                }
                double full = (double) on / all;
                if (full < 0.72) continue;
                double edge = edge(px, left + x, top + y, radius);
                if (edge > 0.8 * limit) found.add(new double[] {left + x, top + y, edge + 0.4 * full, full});
            }
        }
        found.sort((a, b) -> Double.compare(b[2], a[2]));
        List<double[]> out = new ArrayList<>();
        for (double[] f : found) {
            if (out.size() == 24) break;
            if (!clear(out, f, 1.0)) continue;
            double[] c = centre(px, f);
            // The ring that games draw where the balls will meet has an edge too, but nothing in it.
            if (edge(px, c[0], c[1], radius) < limit || !clear(out, c, 1.6) || full(px, c) < 0.66) continue;
            out.add(c);
        }
        part(px, out);
        return sure(px, found, out);
    }

    /** Leaves out what only has the shape of a ball, and puts in the balls that stood back behind that. */
    private List<double[]> sure(int[] px, List<double[]> found, List<double[]> shaped) {
        BallNet net = BallNet.get();
        double[] scores = new double[shaped.size()];
        for (int i = 0; i < scores.length; i++) scores[i] = net.near(px, w, h, shaped.get(i)[0], shaped.get(i)[1], radius);
        double least = Math.min(this.least, BallNet.limit(scores));
        List<double[]> out = new ArrayList<>(), not = new ArrayList<>();
        for (int i = 0; i < scores.length; i++) (scores[i] >= least ? out : not).add(shaped.get(i));
        if (least == Double.NEGATIVE_INFINITY) return out;
        int looks = 0;
        for (double[] f : found) {
            if (out.size() == 24 || looks == 24) break;
            if (!clear(out, f, 1.0) || !clear(not, f, 0.3)) continue;
            double[] c = centre(px, f);
            if (!clear(out, c, 1.6) || !clear(not, c, 0.3)) continue;
            looks++;
            if (net.score(px, w, h, c[0], c[1], radius) >= BallNet.SURE + 4) out.add(c);
            else not.add(c);
        }
        return out;
    }

    /** Balls cannot overlap: where two seem to, one was taken to lie partly where its neighbour does. */
    private void part(int[] px, List<double[]> balls) {
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < balls.size(); i++) {
                for (int j = 0; j < balls.size(); j++) {
                    double[] a = balls.get(i), b = balls.get(j);
                    double dx = a[0] - b[0], dy = a[1] - b[1], apart = Math.hypot(dx, dy);
                    if (i == j || apart > 1.92 * radius || apart < 1) continue;
                    double k = 2.02 * radius / apart;
                    double[] p = centre(px, w, h, b[0] + k * dx, b[1] + k * dy, radius);
                    if (full(px, p) < 0.72) {
                        // Nothing lies beside it but perhaps the ring of the game's guide: both are one ball.
                        boolean first = edge(px, w, h, a[0], a[1], radius, 220) < edge(px, w, h, b[0], b[1], radius, 220);
                        if (!first) continue;
                        balls.remove(i--);
                        break;
                    }
                    if (crowding(balls, i, p) < crowding(balls, i, a)
                            && edge(px, w, h, p[0], p[1], radius, 220) > 0.9 * edge(px, w, h, a[0], a[1], radius, 220)) balls.set(i, p);
                }
            }
        }
    }

    /** What the net has to give a ball here: less than usual if it gave some of those marked by hand little. */
    private double least = BallNet.SURE;
    /** Whether all the balls were marked, so that the bare table is known. */
    private boolean complete;

    /** How much of a ball here is not bare table, 0..1. */
    private double full(int[] px, double[] p) {
        // With only the cue ball marked so far, the others still pass for a part of the table.
        if (!complete) return 1;
        int on = 0, all = 0;
        for (double u = -0.85; u <= 0.86; u += 0.1) {
            for (double v = -0.85; v <= 0.86; v += 0.1) {
                if (u * u + v * v > 0.73) continue;
                int x = (int) Math.round(p[0] + u * radius), y = (int) Math.round(p[1] + v * radius);
                all++;
                if (!bare(x, y, at(px, x, y))) on++;
            }
        }
        return (double) on / all;
    }

    /** How deep a ball here would lie in all the others. */
    private double crowding(List<double[]> balls, int but, double[] p) {
        double sum = 0;
        for (int i = 0; i < balls.size(); i++) {
            if (i != but) sum += Math.max(0, 1.98 * radius - Math.hypot(balls.get(i)[0] - p[0], balls.get(i)[1] - p[1]));
        }
        return sum;
    }

    private boolean clear(List<double[]> taken, double[] p, double apart) {
        for (double[] o : taken) if (Math.hypot(o[0] - p[0], o[1] - p[1]) < apart * radius) return false;
        return true;
    }

    private static int change(int a, int b) {
        return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255))
                + Math.abs((a & 255) - (b & 255));
    }

    private int at(int[] px, double x, double y) {
        int ix = (int) Math.round(x), iy = (int) Math.round(y);
        return ix < 0 || iy < 0 || ix >= w || iy >= h ? 0 : px[iy * w + ix];
    }

    private double edge(int[] px, double x, double y, double r) {
        return edge(px, w, h, x, y, r);
    }

    /** How much of a circle here has a change of colour across it, 0..1. */
    static double edge(int[] px, int w, int h, double x, double y, double r) {
        return edge(px, w, h, x, y, r, 70);
    }

    private static double edge(int[] px, int w, int h, double x, double y, double r, double enough) {
        return across(px, w, h, x, y, Math.min(0.9 * r, r - 1.5), Math.max(1.1 * r, r + 1.5), enough);
    }

    /** How much two circles around the same place differ, spoke by spoke. */
    private static double across(int[] px, int w, int h, double x, double y, double in, double out, double enough) {
        double sum = 0;
        for (int i = 0; i < ANGLES; i++) {
            double c = COS[i], s = SIN[i];
            int ax = (int) Math.round(x + in * c), ay = (int) Math.round(y + in * s);
            int bx = (int) Math.round(x + out * c), by = (int) Math.round(y + out * s);
            if (ax < 0 || ay < 0 || bx < 0 || by < 0 || ax >= w || bx >= w || ay >= h || by >= h) continue;
            sum += Math.min(1, change(px[ay * w + ax], px[by * w + bx]) / enough);
        }
        return sum / ANGLES;
    }

    private static final double[] COS = new double[ANGLES], SIN = new double[ANGLES];

    static {
        for (int i = 0; i < ANGLES; i++) {
            COS[i] = Math.cos(2 * Math.PI * i / ANGLES);
            SIN[i] = Math.sin(2 * Math.PI * i / ANGLES);
        }
    }

    /** Settles on the middle of the disc's outline, finer than a pixel. */
    private double[] centre(int[] px, double[] from) {
        double best = edge(px, w, h, from[0], from[1], radius, 220);
        double[] start = from;
        // Climb to where the outline stands out most, so that a close neighbour does not pull it away.
        for (double step = 2; step >= 0.5; step /= 2) {
            for (boolean better = true; better; ) {
                better = false;
                for (int k = 0; k < 8; k++) {
                    double[] p = {start[0] + step * Math.round(COS[k * 6]), start[1] + step * Math.round(SIN[k * 6])};
                    double e = edge(px, w, h, p[0], p[1], radius, 220);
                    if (e > best) {
                        best = e;
                        start = p;
                        better = true;
                    }
                }
            }
        }
        double[] fine = centre(px, w, h, start[0], start[1], radius);
        return Math.hypot(fine[0] - start[0], fine[1] - start[1]) > 0.12 * radius ? start : fine;
    }

    static double[] centre(int[] px, int w, int h, double x, double y, double radius) {
        double reach = 0.3;
        for (int pass = 0; pass < 4; pass++) {
            double[] far = new double[ANGLES];
            int n = 0;
            double step = 0.5;
            int samples = (int) (2 * reach * radius / step) + 1;
            double[] k = new double[samples];
            for (int i = 0; i < ANGLES; i++) {
                int best = -1;
                for (int j = 0; j < samples; j++) {
                    double t = (1 - reach) * radius + j * step;
                    int a = blend(px, w, h, x + (t - 1) * COS[i], y + (t - 1) * SIN[i]);
                    int b = blend(px, w, h, x + (t + 1) * COS[i], y + (t + 1) * SIN[i]);
                    // Nearer the expected outline counts for more.
                    k[j] = Math.max(0, change(a, b) - 20) * (1.2 - Math.abs(t / radius - 1) / reach);
                    if (k[j] > 0 && (best < 0 || k[j] > k[best])) best = j;
                }
                far[i] = Double.NaN;
                if (best < 0) continue;
                double l = best > 0 ? k[best - 1] : 0, r = best + 1 < samples ? k[best + 1] : 0;
                double bend = l - 2 * k[best] + r;
                far[i] = (1 - reach) * radius + step * (best + (bend < 0 ? 0.5 * (l - r) / bend : 0)) - radius;
                n++;
            }
            if (n < ANGLES / 3) break;
            // Spokes that met a neighbour, a shadow or a line instead of the outline are left out: first
            // find the shift most agree on, then drop those that do not.
            double dx = 0, dy = 0, spread = 0.2 * radius;
            for (int round = 0; round < 5; round++) {
                double[][] m = new double[2][2];
                double[] v = new double[2];
                for (int i = 0; i < ANGLES; i++) {
                    if (Double.isNaN(far[i])) continue;
                    double off = far[i] - dx * COS[i] - dy * SIN[i];
                    double fits = 1 / (1 + off * off / (spread * spread)), weight = fits * fits;
                    m[0][0] += weight * COS[i] * COS[i];
                    m[0][1] += weight * COS[i] * SIN[i];
                    m[1][1] += weight * SIN[i] * SIN[i];
                    v[0] += weight * COS[i] * off;
                    v[1] += weight * SIN[i] * off;
                }
                double det = m[0][0] * m[1][1] - m[0][1] * m[0][1];
                if (det < 1e-6) break;
                dx += (v[0] * m[1][1] - v[1] * m[0][1]) / det;
                dy += (v[1] * m[0][0] - v[0] * m[0][1]) / det;
                spread = Math.max(0.05 * radius, 0.6 * spread);
            }
            double most = 0.5 * radius, size = Math.hypot(dx, dy);
            if (size > most) {
                dx *= most / size;
                dy *= most / size;
            }
            x += dx;
            y += dy;
            reach = Math.max(0.12, 0.7 * reach);
            if (Math.hypot(dx, dy) < 0.05) break;
        }
        return new double[] {x, y};
    }

    private static int blend(int[] px, int w, int h, double x, double y) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        if (ix < 0 || iy < 0 || ix + 1 >= w || iy + 1 >= h) return 0;
        double fx = x - ix, fy = y - iy;
        int a = px[iy * w + ix], b = px[iy * w + ix + 1], c = px[(iy + 1) * w + ix], d = px[(iy + 1) * w + ix + 1], out = 0;
        for (int s = 16; s >= 0; s -= 8) {
            double v = (1 - fy) * ((1 - fx) * (a >> s & 255) + fx * (b >> s & 255))
                    + fy * ((1 - fx) * (c >> s & 255) + fx * (d >> s & 255));
            out = out << 8 | (int) v;
        }
        return out;
    }

    /** The ball nearest to where a finger touched: {x, y, radius}. */
    static double[] snap(int[] px, int w, int h, double x, double y, double least, double most) {
        double[] best = {x, y, (least + most) / 2};
        double top = 0, slack = 1.1 * most;
        for (double r = least; r <= most + 0.01; r += Math.max(0.5, (most - least) / 16)) {
            for (double dy = -slack; dy <= slack; dy += 2) {
                for (double dx = -slack; dx <= slack; dx += 2) {
                    double away = Math.hypot(dx, dy);
                    if (away > slack) continue;
                    double score = 0.5 * edge(px, w, h, x + dx, y + dy, r, 220) - 0.2 * away / most
                            // Something round in a ball or around it, when the size is not known yet: balls are hardly ever so small or big.
                            - (most > 2 * least && (r < 1.35 * least || r > 2.3 * least) ? 0.15 : 0);
                    if (score + 0.5 <= top) continue;
                    // A ring drawn around a ball has the cloth on both sides of it; a ball is different inside.
                    score += 0.5 * across(px, w, h, x + dx, y + dy, 0.84 * r, 1.35 * r, 220);
                    if (score > top) {
                        top = score;
                        best = new double[] {x + dx, y + dy, r};
                    }
                }
            }
        }
        double[] c = centre(px, w, h, best[0], best[1], best[2]);
        return edge(px, w, h, c[0], c[1], best[2]) < 0.25 ? new double[] {x, y, best[2]} : new double[] {c[0], c[1], best[2]};
    }

    /** The radius that fits all these balls best; one alone can mislead, as with a pattern or a shadow. */
    static double size(int[] px, int w, int h, List<double[]> balls, double guess) {
        double best = guess, most = 0;
        for (double r = 0.84 * guess; r <= 1.16 * guess; r += 0.25) {
            double sum = 0;
            for (double[] b : balls) {
                double[] c = centre(px, w, h, b[0], b[1], r);
                sum += edge(px, w, h, c[0], c[1], r, 220) + 0.5 * across(px, w, h, c[0], c[1], 0.84 * r, 1.35 * r, 220);
            }
            if (sum > most) {
                most = sum;
                best = r;
            }
        }
        return best;
    }

    /** How much of each shade a ball shows, each pixel shared among its nearest shades. */
    private float[] shades(int[] px, double[] c) {
        float[] out = new float[BINS];
        int reach = (int) (0.85 * radius), n = 0;
        for (int y = -reach; y <= reach; y++) {
            for (int x = -reach; x <= reach; x++) {
                if (x * x + y * y > reach * reach) continue;
                int p = at(px, c[0] + x, c[1] + y);
                float r = (p >> 16 & 255) / 36.5f, g = (p >> 8 & 255) / 36.5f, b = (p & 255) / 36.5f;
                int ir = Math.min(6, (int) r), ig = Math.min(6, (int) g), ib = Math.min(6, (int) b);
                for (int k = 0; k < 8; k++) {
                    int dr = k & 1, dg = k >> 1 & 1, db = k >> 2;
                    out[(ir + dr) * 64 + (ig + dg) * 8 + ib + db] += Math.abs(1 - dr - (r - ir)) * Math.abs(1 - dg - (g - ig))
                            * Math.abs(1 - db - (b - ib));
                }
                n++;
            }
        }
        for (int i = 0; i < BINS; i++) out[i] /= Math.max(1, n);
        return out;
    }

    private double likeness(int[] px, double[] ball, float[] model) {
        float[] s = shades(px, ball);
        double sum = 0;
        for (int i = 0; i < BINS; i++) sum += Math.min(s[i], model[i]);
        return sum;
    }

    /** Index of the cue ball, or -1. */
    int cueBall(int[] px, List<double[]> balls) {
        return most(px, balls, cue, 0.55, -1);
    }

    double cueLikeness(int[] px, double[] ball) {
        return likeness(px, ball, cue);
    }

    /** Index of the black ball, or -1. */
    int blackBall(int[] px, List<double[]> balls, int cueBall) {
        return black == null ? -1 : most(px, balls, black, 0.4, cueBall);
    }

    private int most(int[] px, List<double[]> balls, float[] model, double least, int except) {
        int best = -1;
        for (int i = 0; i < balls.size(); i++) {
            double k = i == except ? 0 : likeness(px, balls.get(i), model);
            if (k > least) {
                least = k;
                best = i;
            }
        }
        return best;
    }

    boolean knowsStick() {
        return stick != null;
    }

    private static int shade(int c) {
        return (c >> 20 & 15) << 8 | (c >> 12 & 15) << 4 | (c >> 4 & 15);
    }

    private void learnStick(int[] px, double[] c, double[] tip) {
        double a = Math.atan2(tip[1] - c[1], tip[0] - c[0]), length = Math.hypot(tip[1] - c[1], tip[0] - c[0]);
        // The tap is rough: take the direction nearby along which things differ most from the table.
        double best = -1, way = a, last = a;
        for (double d = -0.06; d <= 0.06; d += 0.0025) {
            int on = 0;
            for (double t = 1.5 * radius; t < length; t += 2) {
                double x = c[0] + t * Math.cos(a + d), y = c[1] + t * Math.sin(a + d);
                if (!inside(x, y)) break;
                if (!alike(at(px, x, y), near((int) x, (int) y))) on++;
            }
            if (on > best) {
                best = on;
                way = a + d;
            }
            if (on >= 0.98 * best) last = a + d;
        }
        // Several are as good across the cue's width: its middle.
        way = (way + last) / 2;
        int[] count = new int[4096];
        int n = 0;
        double dx = Math.cos(way), dy = Math.sin(way);
        for (double t = 2 * radius; t < length; t += 1) {
            for (double o = -0.12; o <= 0.13; o += 0.06) {
                double x = c[0] + t * dx - o * radius * dy, y = c[1] + t * dy + o * radius * dx;
                int p = at(px, x, y);
                if (inside(x, y) && alike(p, near((int) x, (int) y))) continue;
                count[shade(p)]++;
                n++;
            }
        }
        if (n < 40) return;
        stick = new boolean[4096];
        for (int i = 0; i < 4096; i++) {
            if (count[i] < 0.015 * n) continue;
            // And the shades right next to it, as light differs a little.
            for (int k = 0; k < 27; k++) {
                int r = (i >> 8) + k / 9 - 1, g = (i >> 4 & 15) + k / 3 % 3 - 1, b = (i & 15) + k % 3 - 1;
                if (r >= 0 && g >= 0 && b >= 0 && r < 16 && g < 16 && b < 16) stick[r << 8 | g << 4 | b] = true;
            }
        }
        // Neither the cue nor the line ahead of it belongs to the empty table.
        for (double t = -2.0 * (right - left); t < 2.0 * (right - left); t += 0.7) {
            for (double o = -0.9 * radius; o <= 0.9 * radius; o += 0.7) clear((int) (c[0] + t * dx - o * dy), (int) (c[1] + t * dy + o * dx));
        }
    }

    boolean inside(double x, double y) {
        return x >= left && y >= top && x < right && y < bottom;
    }

    boolean stickAt(int[] px, double x, double y) {
        int p = at(px, x, y);
        return stick[shade(p)] && !(inside(x, y) && alike(p, near((int) x, (int) y)));
    }

    /** The direction from the cue ball in which the cue lies, or NaN. Looks only near the hint unless that is NaN. */
    double stick(int[] px, double[] c, double hint) {
        int steps = 1440, best = -1;
        double[] length = new double[steps];
        for (int i = 0; i < steps; i++) {
            double a = 2 * Math.PI * i / steps, dx = Math.cos(a), dy = Math.sin(a);
            if (Math.abs(Math.sin(a - hint)) > 0.2) continue;
            int misses = 0;
            for (double t = 1.3; t < 30 && misses < 25; t += 0.15) {
                double x = c[0] + t * radius * dx, y = c[1] + t * radius * dy, side = 1.05 * radius;
                if (x < 0 || y < 0 || x >= w || y >= h) break;
                // Long and thin: as wide as a ball is no cue.
                boolean on = stickAt(px, x, y) && !(stickAt(px, x - side * dy, y + side * dx) && stickAt(px, x + side * dy, y - side * dx));
                misses = on ? 0 : misses + 1;
                if (on) length[i]++;
            }
            if (length[i] >= 20 && (best < 0 || length[i] > length[best])) best = i;
        }
        if (best < 0) return Double.NaN;
        // The guide ahead may share a shade with the cue, such as its white tip. The cue is the thicker of the two.
        int other = -1;
        for (int k = -12; k <= 12; k++) {
            int i = Math.floorMod(best + steps / 2 + k, steps);
            if (length[i] >= 20 && (other < 0 || length[i] > length[other])) other = i;
        }
        if (other >= 0 && thickness(px, c, 2 * Math.PI * other / steps) > 1.3 * thickness(px, c, 2 * Math.PI * best / steps)) best = other;
        int lo = 0, hi = 0;
        while (lo > -30 && length[Math.floorMod(best + lo - 1, steps)] >= 0.9 * length[best]) lo--;
        while (hi < 30 && length[Math.floorMod(best + hi + 1, steps)] >= 0.9 * length[best]) hi++;
        return 2 * Math.PI * (best + (lo + hi) / 2.0) / steps;
    }

    /** How wide what lies along this direction usually is, in ball radii; 0 if nothing thin lies there. */
    private double thickness(int[] px, double[] c, double a) {
        double dx = Math.cos(a), dy = Math.sin(a);
        double[] wide = new double[60];
        int n = 0;
        for (double t = 1.8; t < 10 && n < wide.length; t += 0.15) {
            double x = c[0] + t * radius * dx, y = c[1] + t * radius * dy, sum = 0;
            if (!inside(x, y)) break;
            for (double o = -0.9; o <= 0.9; o += 0.06) {
                double u = x - o * radius * dy, v = y + o * radius * dx;
                if (inside(u, v) && !alike(at(px, u, v), near((int) u, (int) v))) sum += 0.06;
            }
            if (sum > 0 && sum < 1.5) wide[n++] = sum;
        }
        if (n == 0) return 0;
        Arrays.sort(wide, 0, n);
        return wide[n / 2];
    }

    /** Takes over how the cue and the black ball look, if they were not shown again. */
    void keep(Taught before) {
        if (stick == null) stick = before.stick;
        if (black == null) black = before.black;
    }

    void save(File file) throws IOException {
        File part = new File(file.getPath() + ".part");
        Deflater quick = new Deflater(Deflater.BEST_SPEED);
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                new DeflaterOutputStream(new FileOutputStream(part), quick, 1 << 16)))) {
            for (int v : new int[] {FORMAT, w, h, left, top, right, bottom}) out.writeInt(v);
            out.writeDouble(radius);
            out.writeDouble(limit);
            write(out, cue);
            write(out, black);
            out.writeBoolean(stick != null);
            if (stick != null) for (boolean b : stick) out.writeBoolean(b);
            byte[] row = new byte[3 * w];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int c = empty[y * w + x];
                    row[3 * x] = (byte) (c >> 16);
                    row[3 * x + 1] = (byte) (c >> 8);
                    row[3 * x + 2] = (byte) c;
                }
                out.write(row);
            }
            out.writeInt(around.length);
            for (int c : around) out.writeInt(c);
            out.writeDouble(least);
        } finally {
            quick.end();
        }
        if (!part.renameTo(file)) throw new IOException("rename");
    }

    private static void write(DataOutputStream out, float[] v) throws IOException {
        out.writeBoolean(v != null);
        if (v != null) for (float f : v) out.writeFloat(f);
    }

    private static float[] read(DataInputStream in) throws IOException {
        if (!in.readBoolean()) return null;
        float[] v = new float[BINS];
        for (int i = 0; i < BINS; i++) v[i] = in.readFloat();
        return v;
    }

    /** Null if nothing usable was saved. */
    static Taught load(File file) {
        if (!file.exists()) return null;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new InflaterInputStream(new FileInputStream(file)), 1 << 16))) {
            int[] v = new int[7];
            for (int i = 0; i < 7; i++) v[i] = in.readInt();
            if (v[0] != FORMAT) return null;
            int w = v[1], h = v[2];
            Taught t = new Taught(new int[w * h], w, h, v[3], v[4], v[5], v[6], in.readDouble());
            t.limit = in.readDouble();
            t.complete = true;
            t.cue = read(in);
            t.black = read(in);
            if (in.readBoolean()) {
                t.stick = new boolean[4096];
                for (int i = 0; i < 4096; i++) t.stick[i] = in.readBoolean();
            }
            byte[] row = new byte[3 * w];
            for (int y = 0; y < h; y++) {
                in.readFully(row);
                for (int x = 0; x < w; x++) {
                    t.empty[y * w + x] = (row[3 * x] & 255) << 16 | (row[3 * x + 1] & 255) << 8 | row[3 * x + 2] & 255;
                }
            }
            t.cell = Math.max(4, (int) (2 * t.radius));
            t.columns = (t.right - t.left + t.cell - 1) / t.cell;
            t.around = new int[in.readInt()];
            for (int i = 0; i < t.around.length; i++) t.around[i] = in.readInt();
            try {
                t.least = in.readDouble();
            } catch (java.io.EOFException e) {
                // Saved before there was such a thing.
                t.least = BallNet.SURE;
            }
            return t;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
