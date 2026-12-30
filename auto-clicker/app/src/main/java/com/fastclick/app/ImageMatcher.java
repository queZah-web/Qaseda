package com.fastclick.app;

import java.util.Arrays;
import java.util.stream.IntStream;

/**
 * Finds a small picture inside a screen frame. Pure Java so it can be unit tested.
 * Coarse search on a shrunken grayscale copy, then exact verification at full resolution.
 */
final class ImageMatcher {
    static final int MIN_SIDE = 16;
    private static final int CANDIDATES = 12;
    /** Mean per-channel difference above which a same-shaped but differently coloured area is rejected. */
    private static final int MAX_COLOR_DIFF = 40;

    static final class Picture {
        final int[] argb;
        final int w, h;
        private final int[][] gray = new int[5][];

        Picture(int[] argb, int w, int h) {
            this.argb = argb;
            this.w = w;
            this.h = h;
        }

        /** Grayscale copy, box-averaged by factor f (1..4). */
        synchronized int[] gray(int f) {
            if (gray[f] != null) return gray[f];
            int gw = w / f, gh = h / f, area = f * f;
            int[] out = new int[gw * gh];
            IntStream.range(0, gh).parallel().forEach(y -> {
                for (int x = 0; x < gw; x++) {
                    int sum = 0;
                    for (int dy = 0; dy < f; dy++) {
                        int row = (y * f + dy) * w + x * f;
                        for (int dx = 0; dx < f; dx++) sum += luma(argb[row + dx]);
                    }
                    out[y * gw + x] = sum / area;
                }
            });
            return gray[f] = out;
        }
    }

    static final class Match {
        final int x, y;
        final double score;

        Match(int x, int y, double score) {
            this.x = x;
            this.y = y;
            this.score = score;
        }
    }

    private static int luma(int c) {
        return (((c >> 16) & 255) * 77 + ((c >> 8) & 255) * 150 + (c & 255) * 29) >> 8;
    }

    /** True when the picture has too little detail to be recognised (a plain colour). */
    static boolean isPlain(Picture p) {
        long s = 0, q = 0;
        int[] g = p.gray(1);
        for (int v : g) {
            s += v;
            q += v * v;
        }
        double mean = (double) s / g.length;
        return (double) q / g.length - mean * mean < 20;
    }

    /** Best position whose similarity is at least threshold (0..1), or null. */
    static Match find(Picture screen, Picture t, double threshold) {
        if (t.w > screen.w || t.h > screen.h || Math.min(t.w, t.h) < MIN_SIDE) return null;
        int f = Math.max(1, Math.min(4, Math.min(t.w, t.h) / 8));
        int[] s = screen.gray(f);
        int sw = screen.w / f, sh = screen.h / f;
        Sampler coarse = new Sampler(t.gray(f), t.w / f, t.h / f, sw, 200);
        int cols = sw - t.w / f + 1, rows = sh - t.h / f + 1;

        // Similarity at every position, rows computed in parallel.
        float[] map = new float[cols * rows];
        IntStream.range(0, rows).parallel().forEach(y -> {
            for (int x = 0; x < cols; x++) map[y * cols + x] = (float) coarse.score(s, y * sw + x);
        });

        Sampler fine = new Sampler(t.gray(1), t.w, t.h, screen.w, 3000);
        int[] full = screen.gray(1);
        int suppress = Math.max(1, Math.min(t.w, t.h) / f / 4);
        Match best = null;
        for (int i = 0; i < CANDIDATES; i++) {
            int at = 0;
            for (int k = 1; k < map.length; k++) if (map[k] > map[at]) at = k;
            // The shrunken copy can be misaligned by a few pixels, so allow a looser score here.
            if (map[at] < threshold - 0.4) break;
            int cx = at % cols, cy = at / cols;
            Match m = refine(screen, t, fine, full, cx * f, cy * f, f);
            if (m != null && m.score >= threshold && (best == null || m.score > best.score)) best = m;
            if (best != null && best.score > 0.97) break;
            for (int y = Math.max(0, cy - suppress); y <= Math.min(rows - 1, cy + suppress); y++) {
                int from = y * cols + Math.max(0, cx - suppress);
                int to = y * cols + Math.min(cols - 1, cx + suppress) + 1;
                Arrays.fill(map, from, to, -2f);
            }
        }
        return best;
    }

    private static Match refine(Picture s, Picture t, Sampler fine, int[] full, int x0, int y0, int r) {
        double top = -2;
        int bx = 0, by = 0;
        for (int y = Math.max(0, y0 - r); y <= Math.min(s.h - t.h, y0 + r); y++) {
            for (int x = Math.max(0, x0 - r); x <= Math.min(s.w - t.w, x0 + r); x++) {
                double v = fine.score(full, y * s.w + x);
                if (v > top) {
                    top = v;
                    bx = x;
                    by = y;
                }
            }
        }
        return top > -2 && colorDiff(s, t, bx, by) <= MAX_COLOR_DIFF ? new Match(bx, by, top) : null;
    }

    private static double colorDiff(Picture s, Picture t, int x0, int y0) {
        int step = Math.max(1, (int) Math.sqrt(t.w * t.h / 2000.0));
        long sum = 0;
        int n = 0;
        for (int y = 0; y < t.h; y += step) {
            for (int x = 0; x < t.w; x += step) {
                int a = t.argb[y * t.w + x], b = s.argb[(y0 + y) * s.w + x0 + x];
                sum += Math.abs(((a >> 16) & 255) - ((b >> 16) & 255))
                        + Math.abs(((a >> 8) & 255) - ((b >> 8) & 255))
                        + Math.abs((a & 255) - (b & 255));
                n += 3;
            }
        }
        return (double) sum / n;
    }

    /** Normalised cross-correlation over an evenly spread subset of the template's pixels. */
    private static final class Sampler {
        final int[] offset, value;
        final double sum, dev;

        Sampler(int[] g, int w, int h, int stride, int maxPoints) {
            double step = Math.max(1, Math.sqrt((double) w * h / maxPoints));
            int nx = (int) Math.ceil(w / step), ny = (int) Math.ceil(h / step);
            offset = new int[nx * ny];
            value = new int[nx * ny];
            long s = 0, q = 0;
            int n = 0;
            for (int j = 0; j < ny; j++) {
                for (int i = 0; i < nx; i++) {
                    int x = Math.min(w - 1, (int) (i * step)), y = Math.min(h - 1, (int) (j * step));
                    int v = g[y * w + x];
                    offset[n] = y * stride + x;
                    value[n++] = v;
                    s += v;
                    q += (long) v * v;
                }
            }
            sum = s;
            dev = Math.sqrt(Math.max(0, (double) n * q - (double) s * s));
        }

        double score(int[] img, int base) {
            long s = 0, q = 0, c = 0;
            int n = offset.length;
            for (int i = 0; i < n; i++) {
                int v = img[base + offset[i]];
                s += v;
                q += v * v;
                c += v * value[i];
            }
            double d = Math.sqrt(Math.max(0, (double) n * q - (double) s * s)) * dev;
            return d < 1 ? -1 : ((double) n * c - s * sum) / d;
        }
    }

    private ImageMatcher() {}
}
