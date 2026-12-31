package com.fastclick.app;

import java.util.Arrays;
import java.util.stream.IntStream;

/**
 * Finds a small picture inside a screen frame. Pure Java so it can be unit tested.
 * Coarse search on a shrunken grayscale copy, then exact verification at full resolution.
 */
final class ImageMatcher {
    static final int MIN_SIDE = 16;
    private static final int MAX_SHRINK = 8;
    private static final int CANDIDATES = 12;
    /** Mean per-channel difference above which a same-shaped but differently coloured area is rejected. */
    private static final int MAX_COLOR_DIFF = 40;

    /** Pixels in any channel order, as long as the screen and the images use the same one. */
    static final class Picture {
        final int[] argb;
        final int w, h;
        private final int[][] gray = new int[MAX_SHRINK + 1][];
        private final boolean[] ready = new boolean[MAX_SHRINK + 1];

        Picture(int[] argb, int w, int h) {
            this.argb = argb;
            this.w = w;
            this.h = h;
        }

        /** Call after overwriting the pixels, so that the buffers can be reused for a new frame. */
        void changed() {
            Arrays.fill(ready, false);
        }

        /** Grayscale copy, box-averaged by factor f. */
        int[] gray(int f) {
            if (ready[f]) return gray[f];
            int gw = w / f, gh = h / f, area = f * f;
            if (gray[f] == null) gray[f] = new int[gw * gh];
            int[] out = gray[f];
            IntStream.range(0, gh).parallel().forEach(y -> {
                for (int x = 0; x < gw; x++) {
                    // Two channels are summed in one int; 64 pixels cannot overflow into each other.
                    int rb = 0, g = 0;
                    for (int dy = 0; dy < f; dy++) {
                        int row = (y * f + dy) * w + x * f;
                        for (int dx = 0; dx < f; dx++) {
                            int c = argb[row + dx];
                            rb += c & 0xFF00FF;
                            g += (c >> 8) & 255;
                        }
                    }
                    out[y * gw + x] = ((rb >>> 16) * 77 + g * 150 + (rb & 0xFFFF) * 29) / area >> 8;
                }
            });
            ready[f] = true;
            return out;
        }
    }

    static final class Match {
        final int x, y;
        final double score;
        /** Mean difference per colour channel, 0 to 255. Unlike the score, it notices fading. */
        final double colorDiff;

        Match(int x, int y, double score, double colorDiff) {
            this.x = x;
            this.y = y;
            this.score = score;
            this.colorDiff = colorDiff;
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
        return find(screen, t, threshold, null);
    }

    /** Like above, but first tries the place where the image was seen last, which is almost free. */
    static Match find(Picture screen, Picture t, double threshold, Match last) {
        int side = Math.min(t.w, t.h);
        if (t.w > screen.w || t.h > screen.h || side < MIN_SIDE) return null;
        Sampler fine = new Sampler(t.gray(1), t.w, t.h, screen.w, 1500);
        if (last != null) {
            Match m = refine(screen, t, fine, last.x, last.y, 1);
            if (m != null && m.score >= Math.max(threshold, 0.95)) return m;
        }

        int f = side >= 96 ? Math.min(MAX_SHRINK, side / 16) : Math.max(1, Math.min(4, side / 8));
        int[] s = screen.gray(f);
        int sw = screen.w / f, sh = screen.h / f;
        Sampler coarse = new Sampler(t.gray(f), t.w / f, t.h / f, sw, 200);
        Sampler quick = new Sampler(t.gray(f), t.w / f, t.h / f, sw, 36);
        int cols = sw - t.w / f + 1, rows = sh - t.h / f + 1;
        // The shrunken copy can be misaligned by a few pixels, so allow a looser score here.
        double loose = threshold - 0.4;

        // Similarity at every position, rows computed in parallel.
        float[] map = new float[cols * rows];
        IntStream.range(0, rows).parallel().forEach(y -> {
            for (int x = 0; x < cols; x++) {
                int at = y * sw + x;
                map[y * cols + x] = quick.score(s, at) < loose - 0.3 ? -2 : (float) coarse.score(s, at);
            }
        });

        int suppress = Math.max(1, side / f / 4);
        Match best = null;
        for (int i = 0; i < CANDIDATES; i++) {
            int at = 0;
            for (int k = 1; k < map.length; k++) if (map[k] > map[at]) at = k;
            if (map[at] < loose) break;
            int cx = at % cols, cy = at / cols;
            Match m = refine(screen, t, fine, cx * f, cy * f, f);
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

    /** Like find, but looks only around one place, which takes a fraction of the time. */
    static Match findAt(Picture screen, Picture t, double threshold, int x, int y) {
        if (t.w > screen.w || t.h > screen.h) return null;
        Match m = refine(screen, t, new Sampler(t.gray(1), t.w, t.h, screen.w, 1500), x, y, 2);
        return m != null && m.score >= threshold ? m : null;
    }

    private static Match refine(Picture s, Picture t, Sampler fine, int x0, int y0, int r) {
        int left = Math.max(0, x0 - r), top = Math.max(0, y0 - r);
        int right = Math.min(s.w - t.w, x0 + r), bottom = Math.min(s.h - t.h, y0 + r);
        if (left > right || top > bottom) return null;
        int n = right - left + 1;
        double[] v = new double[n * (bottom - top + 1)];
        IntStream.range(0, v.length).parallel().forEach(
                i -> v[i] = fine.scoreColor(s.argb, (top + i / n) * s.w + left + i % n));
        int at = 0;
        for (int i = 1; i < v.length; i++) if (v[i] > v[at]) at = i;
        int x = left + at % n, y = top + at / n;
        double diff = colorDiff(s, t, x, y);
        return diff <= MAX_COLOR_DIFF ? new Match(x, y, v[at], diff) : null;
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
            for (int i = 0; i < offset.length; i++) {
                int v = img[base + offset[i]];
                s += v;
                q += v * v;
                c += v * value[i];
            }
            return ncc(s, q, c);
        }

        /** Same, reading a colour picture; saves converting the whole screen to gray. */
        double scoreColor(int[] img, int base) {
            long s = 0, q = 0, c = 0;
            for (int i = 0; i < offset.length; i++) {
                int v = luma(img[base + offset[i]]);
                s += v;
                q += v * v;
                c += v * value[i];
            }
            return ncc(s, q, c);
        }

        private double ncc(long s, long q, long c) {
            int n = offset.length;
            double d = Math.sqrt(Math.max(0, (double) n * q - (double) s * s)) * dev;
            return d < 1 ? -1 : ((double) n * c - s * sum) / d;
        }
    }

    private ImageMatcher() {}
}
