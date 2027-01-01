package com.qaseda.billiards;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;

/** Renders each ball as a lit sphere whose stripe and number turn as it rolls. */
final class BallArt {
    static final int[] COLORS = {0xFFFAF8F0, 0xFFF7BE12, 0xFF1557D8, 0xFFE3202C, 0xFF6A25BE, 0xFFF97A10,
            0xFF12953F, 0xFF8A2B1C, 0xFF17181C};
    private static final int DIGITS = 36;
    private static final float DISC = 0.55f, BAND = 0.6f, DOT = 0.13f;

    final int size;
    private final Bitmap[] image = new Bitmap[16];
    /** Rotation matrices, row by row, from ball to screen axes. */
    private final float[][] turn = new float[16][];
    private final boolean[] stale = new boolean[16];
    private final int[][] digits = new int[16][];
    private final int[] px;
    private final float[] nx, ny, nz, cover, light, shine;

    BallArt(float radius) {
        size = 2 * (int) Math.ceil(radius) + 2;
        int n = size * size;
        px = new int[n];
        nx = new float[n];
        ny = new float[n];
        nz = new float[n];
        cover = new float[n];
        light = new float[n];
        shine = new float[n];
        float lx = -0.42f, ly = -0.55f, lz = 0.72f, c = size / 2f;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int i = y * size + x;
                float a = (x + 0.5f - c) / radius, b = (y + 0.5f - c) / radius, d = (float) Math.sqrt(a * a + b * b);
                cover[i] = clamp((1 - d) * radius + 0.5f);
                float k = d > 0.999f ? 0.999f / d : 1;
                nx[i] = a * k;
                ny[i] = b * k;
                nz[i] = (float) Math.sqrt(Math.max(0, 1 - nx[i] * nx[i] - ny[i] * ny[i]));
                float diffuse = Math.max(0, nx[i] * lx + ny[i] * ly + nz[i] * lz);
                // Darker towards the edge, with a little blue bounced back from the cloth below.
                light[i] = (0.36f + 0.74f * diffuse) * (0.62f + 0.38f * nz[i]);
                float reflect = 2 * diffuse * nz[i] - lz;
                shine[i] = (float) (0.95 * Math.pow(Math.max(0, reflect), 38) + 0.16 * Math.pow(Math.max(0, reflect), 6));
            }
        }
        for (int b = 0; b < 16; b++) {
            image[b] = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            if (b > 0) digits[b] = digits(b);
            reset(b);
        }
    }

    static int color(int ball) {
        return COLORS[ball > 8 ? ball - 8 : ball];
    }

    private static int[] digits(int ball) {
        Bitmap b = Bitmap.createBitmap(DIGITS, DIGITS, Bitmap.Config.ARGB_8888);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(ball > 9 ? 22 : 28);
        p.setColor(Color.BLACK);
        new Canvas(b).drawText(Integer.toString(ball), DIGITS / 2f, DIGITS / 2f - (p.ascent() + p.descent()) / 2, p);
        int[] out = new int[DIGITS * DIGITS];
        b.getPixels(out, 0, DIGITS, 0, 0, DIGITS, DIGITS);
        return out;
    }

    /** Turns the ball to a resting pose, different for each so a rack looks natural. */
    void reset(int ball) {
        turn[ball] = new float[] {1, 0, 0, 0, 1, 0, 0, 0, 1};
        stale[ball] = true;
        rotate(ball, 0.35f * (float) Math.sin(ball * 2.1), 0.35f * (float) Math.cos(ball * 1.3));
    }

    /** Rolls the ball by this distance, in ball radii. */
    void rotate(int ball, float dx, float dy) {
        float angle = (float) Math.sqrt(dx * dx + dy * dy);
        if (angle < 1e-4f) return;
        // Axis in the table plane, square to the travel; z points at the viewer and y down.
        float ax = -dy / angle, ay = dx / angle, c = (float) Math.cos(angle), s = (float) Math.sin(angle), t = 1 - c;
        float[] q = {t * ax * ax + c, t * ax * ay, s * ay, t * ax * ay, t * ay * ay + c, -s * ax, -s * ay, s * ax, c};
        float[] m = turn[ball], out = new float[9];
        for (int r = 0; r < 3; r++) {
            for (int k = 0; k < 3; k++) {
                out[3 * r + k] = q[3 * r] * m[k] + q[3 * r + 1] * m[3 + k] + q[3 * r + 2] * m[6 + k];
            }
        }
        // Keep it a pure rotation despite rounding.
        normalize(out, 0);
        float d = out[0] * out[3] + out[1] * out[4] + out[2] * out[5];
        for (int k = 0; k < 3; k++) out[3 + k] -= d * out[k];
        normalize(out, 3);
        out[6] = out[1] * out[5] - out[2] * out[4];
        out[7] = out[2] * out[3] - out[0] * out[5];
        out[8] = out[0] * out[4] - out[1] * out[3];
        turn[ball] = out;
        stale[ball] = true;
    }

    private static void normalize(float[] m, int at) {
        float l = (float) Math.sqrt(m[at] * m[at] + m[at + 1] * m[at + 1] + m[at + 2] * m[at + 2]);
        for (int k = 0; k < 3; k++) m[at + k] /= l;
    }

    Bitmap get(int ball) {
        if (stale[ball]) {
            paint(ball);
            stale[ball] = false;
        }
        return image[ball];
    }

    private void paint(int ball) {
        float[] m = turn[ball];
        float soft = 3f / size;
        int base = color(ball), white = COLORS[0];
        for (int i = 0; i < px.length; i++) {
            if (cover[i] <= 0) {
                px[i] = 0;
                continue;
            }
            // The same point in the ball's own axes.
            float x = m[0] * nx[i] + m[3] * ny[i] + m[6] * nz[i];
            float y = m[1] * nx[i] + m[4] * ny[i] + m[7] * nz[i];
            float z = m[2] * nx[i] + m[5] * ny[i] + m[8] * nz[i];
            float r, g, b;
            float paint = ball > 8 ? clamp((BAND - Math.abs(y)) / soft + 0.5f) : 1;
            r = mix(white >> 16 & 255, base >> 16 & 255, paint);
            g = mix(white >> 8 & 255, base >> 8 & 255, paint);
            b = mix(white & 255, base & 255, paint);
            if (ball == 0) {
                // Small red dots, so the cue ball's spin can be seen.
                float ax = Math.abs(x), ay = Math.abs(y), az = Math.abs(z);
                float off = ax > ay && ax > az ? len(y, z) : ay > az ? len(x, z) : len(x, y);
                float dot = clamp((DOT - off) / soft + 0.5f);
                r = mix(r, 214, dot);
                g = mix(g, 40, dot);
                b = mix(b, 48, dot);
            } else {
                float disc = clamp((DISC - len(x, y)) / soft + 0.5f);
                if (disc > 0) {
                    // Four samples per pixel: the strokes are about as thin as a pixel is wide.
                    float u = (z < 0 ? -x : x) / DISC, v = y / DISC, e = 0.5f / size / DISC;
                    float ink = (ink(digits[ball], u - e, v - e) + ink(digits[ball], u + e, v - e)
                            + ink(digits[ball], u - e, v + e) + ink(digits[ball], u + e, v + e)) / 4;
                    r = mix(r, 250 * (1 - ink) + 20 * ink, disc);
                    g = mix(g, 249 * (1 - ink) + 20 * ink, disc);
                    b = mix(b, 244 * (1 - ink) + 24 * ink, disc);
                }
            }
            float s = 255 * shine[i], l = light[i];
            int a = Math.round(255 * cover[i]);
            px[i] = a << 24 | channel(r * l + s) << 16 | channel(g * l + s) << 8 | channel(b * l + s + 10 * (1 - nz[i]));
        }
        image[ball].setPixels(px, 0, size, 0, 0, size, size);
    }

    private static float ink(int[] tex, float u, float v) {
        float x = (u * 0.5f + 0.5f) * DIGITS - 0.5f, y = (v * 0.5f + 0.5f) * DIGITS - 0.5f;
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        if (ix < 0 || iy < 0 || ix >= DIGITS - 1 || iy >= DIGITS - 1) return 0;
        float fx = x - ix, fy = y - iy;
        int i = iy * DIGITS + ix;
        return mix(mix(tex[i] >>> 24, tex[i + 1] >>> 24, fx),
                mix(tex[i + DIGITS] >>> 24, tex[i + DIGITS + 1] >>> 24, fx), fy) / 255;
    }

    private static float len(float a, float b) {
        return (float) Math.sqrt(a * a + b * b);
    }

    private static float mix(float a, float b, float k) {
        return a + (b - a) * k;
    }

    private static float clamp(float v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }

    private static int channel(float v) {
        return v > 255 ? 255 : v < 0 ? 0 : (int) v;
    }
}
