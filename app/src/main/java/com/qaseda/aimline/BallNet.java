package com.qaseda.aimline;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;

/**
 * Tells a ball from anything else of that size and shape: circles of the guide, words, the cue, marks on
 * the cloth. A small neural net, trained on drawn balls of every style (see tools/ballnet), that runs on
 * the phone itself.
 */
final class BallNet {
    private static final int SIZE = 24, A = 16, B = 32, C = 40, D = 32;
    /** What a picture with nothing odd about it gets when there is a ball in the middle. */
    static final double SURE = 2.5;
    /** How many radii wide the part of the picture is that is looked at. */
    private static final double WIDE = 3.2;
    private static BallNet net;

    private final float[] a, ab, b, bb, c, cb, d, db, e, eb;

    private BallNet(DataInputStream in) throws IOException {
        a = read(in);
        ab = read(in);
        b = read(in);
        bb = read(in);
        c = read(in);
        cb = read(in);
        d = read(in);
        db = read(in);
        e = read(in);
        eb = read(in);
    }

    private static float[] read(DataInputStream in) throws IOException {
        float[] v = new float[in.readInt()];
        float most = in.readFloat();
        for (int i = 0; i < v.length; i++) v[i] = in.readShort() * most / 32767;
        return v;
    }

    static synchronized BallNet get() {
        if (net == null) {
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                    BallNet.class.getResourceAsStream("/com/qaseda/aimline/balls.net")))) {
                net = new BallNet(in);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
        return net;
    }

    /** How surely there is a ball of this radius here: above 0 rather yes than no, balls mostly get 10 to 20. */
    double score(int[] px, int w, int h, double x, double y, double r) {
        int n = 2 * SIZE;
        int[] xs = new int[n], ys = new int[n];
        for (int i = 0; i < n; i++) {
            double o = ((i + 0.5) / n - 0.5) * WIDE * r;
            xs[i] = (int) Math.max(0, Math.min(w - 1, Math.round(x + o)));
            ys[i] = (int) Math.max(0, Math.min(h - 1, Math.round(y + o)));
        }
        float[] in = new float[SIZE * SIZE * 3];
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int p = px[ys[j] * w + xs[i]], at = 3 * (j / 2 * SIZE + i / 2);
                in[at] += p >> 16 & 255;
                in[at + 1] += p >> 8 & 255;
                in[at + 2] += p & 255;
            }
        }
        for (int i = 0; i < in.length; i++) in[i] = in[i] / (4 * 255) - 0.5f;
        float[] one = layer(in, SIZE, 3, a, ab, 5, 2, 2, A);
        float[] two = layer(one, SIZE / 2, A, b, bb, 3, 2, 1, B);
        float[] three = layer(two, SIZE / 4, B, c, cb, 3, 1, 1, C);
        float[] four = db.clone();
        for (int i = 0; i < three.length; i++) {
            float v = three[i];
            if (v != 0) for (int k = 0; k < D; k++) four[k] += v * d[i * D + k];
        }
        float out = eb[0];
        for (int k = 0; k < D; k++) if (four[k] > 0) out += four[k] * e[k];
        return out;
    }

    /** The best score right around here, as the place may be off by a little. */
    double near(int[] px, int w, int h, double x, double y, double r) {
        double best = score(px, w, h, x, y, r);
        for (int i = 0; i < 4 && best < SURE; i++) {
            best = Math.max(best, score(px, w, h, x + 0.1 * r * (i % 2 == 0 ? 1 : -1), y + 0.1 * r * (i < 2 ? 1 : -1), r));
        }
        return best;
    }

    /**
     * What a ball has to get in this game, going by the best of what was found. Balls drawn in a way the net
     * does not know get little, all of them; then it has no say.
     */
    static double limit(double[] scores) {
        if (scores.length == 0) return 0;
        double[] s = scores.clone();
        java.util.Arrays.sort(s);
        double good = s[s.length - 1 - s.length / 4];
        return good < 3 ? Double.NEGATIVE_INFINITY : Math.min(SURE, 0.5 * good);
    }

    /** A convolution with its bias, keeping what is above 0. */
    private static float[] layer(float[] in, int size, int depth, float[] w, float[] bias, int k, int step, int pad, int to) {
        int wide = size / step;
        float[] out = new float[wide * wide * to], sum = new float[to];
        for (int y = 0; y < wide; y++) {
            for (int x = 0; x < wide; x++) {
                System.arraycopy(bias, 0, sum, 0, to);
                for (int j = 0; j < k; j++) {
                    int v = y * step + j - pad;
                    if (v < 0 || v >= size) continue;
                    for (int i = 0; i < k; i++) {
                        int u = x * step + i - pad;
                        if (u < 0 || u >= size) continue;
                        for (int q = 0; q < depth; q++) {
                            float s = in[(v * size + u) * depth + q];
                            if (s == 0) continue;
                            int at = ((j * k + i) * depth + q) * to;
                            for (int o = 0; o < to; o++) sum[o] += s * w[at + o];
                        }
                    }
                }
                int at = (y * wide + x) * to;
                for (int o = 0; o < to; o++) out[at + o] = Math.max(0, sum[o]);
            }
        }
        return out;
    }
}
