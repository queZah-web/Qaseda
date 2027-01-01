package com.qaseda.aimline;

import java.util.Arrays;

/**
 * Finds the cloth in a screenshot, and reads the two-player display above it: whose turn it is and
 * which balls each player has. Positions in that display are relative to the cloth, so they hold
 * on any screen size.
 */
final class Layout {
    /** The screenshot these positions were measured on: cloth left, top and width. */
    private static final double REF_LEFT = 360, REF_TOP = 203, REF_WIDTH = 1153;
    private static final double[] MY_BORDER = {749, 849}, OTHER_BORDER = {1023, 1123};
    private static final double MY_SLOTS = 375, OTHER_SLOTS = 1174, SLOT_STEP = 64.6, SLOT_Y = 105;
    static final int UNKNOWN = -1, OTHER = 0, MINE = 1;

    /** The cloth between the cushions, in pixels. */
    double left, top, right, bottom;
    /** UNKNOWN when there is no two-player display. */
    int turn = UNKNOWN;
    /** 0 while the table is open, 1 for solids, 2 for stripes. */
    int group;

    private final int[] px;
    private final int w, h;
    private int cloth;

    private Layout(int[] px, int w, int h) {
        this.px = px;
        this.w = w;
        this.h = h;
    }

    /** Returns null if no table is recognisable. */
    static Layout find(int[] px, int w, int h) {
        Layout l = new Layout(px, w, h);
        if (l.findCloth()) return l;
        // A table standing upright, as in many games held like a book.
        Layout t = new Layout(turned(px, w, h), h, w);
        if (!t.findCloth()) return null;
        l.left = t.top;
        l.top = t.left;
        l.right = t.bottom;
        l.bottom = t.right;
        return l;
    }

    /** The picture with x and y exchanged. */
    static int[] turned(int[] px, int w, int h) {
        int[] out = new int[px.length];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) out[x * h + y] = px[y * w + x];
        return out;
    }

    /** Reads only the players' display, for a cloth whose place is already known. */
    static Layout read(int[] px, int w, int h, double left, double top, double right, double bottom) {
        Layout l = new Layout(px, w, h);
        l.left = left;
        l.top = top;
        l.right = right;
        l.bottom = bottom;
        if (right - left > bottom - top) l.readPlayers();
        return l;
    }

    /** Around our places in the display, or the other player's: {left, top, right, bottom}. */
    double[] row(boolean ours) {
        double first = ours ? MY_SLOTS : OTHER_SLOTS;
        return new double[] {x(first - 26), y(SLOT_Y - 26), x(first + 6 * SLOT_STEP - 39), y(SLOT_Y + 26)};
    }

    double x(double ref) {
        return left + (ref - REF_LEFT) * (right - left) / REF_WIDTH;
    }

    double y(double ref) {
        return top + (ref - REF_TOP) * (right - left) / REF_WIDTH;
    }

    private boolean findCloth() {
        int x0 = w / 4, x1 = w * 3 / 4, y0 = h * 3 / 10, y1 = h * 3 / 4;
        cloth = Detector.commonColor(px, w, x0, y0, x1, y1);
        int cx = w / 2, cy = h / 2;
        int l = edge(cx, -1, y0, y1, true), r = edge(cx, 1, y0, y1, true);
        if (r - l < w / 4) return false;
        int t = edge(cy, -1, l + (r - l) / 8, r - (r - l) / 8, false);
        int b = edge(cy, 1, l + (r - l) / 8, r - (r - l) / 8, false);
        double shape = (double) (r - l) / Math.max(1, b - t);
        if (shape < 1.6 || shape > 2.5) return false;
        // Cushions are often the cloth's colour too: step in to where they meet the bed.
        int reach = (r - l) / 30, qy = (b - t) / 5, qx = (r - l) / 10;
        left = l + seam(l, 1, reach, t + qy, b - qy, true);
        right = r - seam(r, -1, reach, t + qy, b - qy, true);
        top = t + seam(t, 1, reach, l + qx, r - qx, false);
        bottom = b - seam(b, -1, reach, l + qx, r - qx, false);
        readPlayers();
        return true;
    }

    private int pixel(int along, int across, boolean columns) {
        int x = columns ? along : across, y = columns ? across : along;
        return x < 0 || y < 0 || x >= w || y >= h ? 0 : px[y * w + x];
    }

    /** Walks out from the middle until whole lines stop being cloth. */
    private int edge(int from, int step, int a, int b, boolean columns) {
        int misses = 0, limit = columns ? w : h, last = from;
        for (int i = from; i >= 0 && i < limit && misses <= w / 250; i += step) {
            int hit = 0, all = 0;
            for (int j = a; j < b; j += 3) {
                all++;
                if (Detector.likeCloth(pixel(i, j, columns), cloth)) hit++;
            }
            // A full rack and the cue together can hide well over half of a line.
            if (hit > 0.3 * all) {
                misses = 0;
                last = i;
            } else {
                misses++;
            }
        }
        return last;
    }

    /** Distance from the outer edge to the sharpest line within reach; 0 if there is none. */
    private int seam(int from, int step, int reach, int a, int b, boolean columns) {
        int best = 0, strongest = 14;
        int[] diff = new int[(b - a) / 3 + 1];
        for (int i = 3; i < reach; i++) {
            int n = 0;
            for (int j = a; j < b; j += 3) {
                int p = pixel(from + step * (i - 1), j, columns), q = pixel(from + step * (i + 1), j, columns);
                diff[n++] = Math.abs((p >> 16 & 255) - (q >> 16 & 255)) + Math.abs((p >> 8 & 255) - (q >> 8 & 255))
                        + Math.abs((p & 255) - (q & 255));
            }
            Arrays.sort(diff, 0, n);
            if (diff[n / 2] > strongest) {
                strongest = diff[n / 2];
                best = i;
            }
        }
        return best;
    }

    private void readPlayers() {
        double mine = green(MY_BORDER), other = green(OTHER_BORDER);
        double mineRed = red(MY_BORDER), otherRed = red(OTHER_BORDER);
        if (mine > 0.5 && other < 0.5) turn = MINE;
        else if (other > 0.5 || mineRed > 0.5 && otherRed > 0.5) turn = OTHER;
        if (turn == UNKNOWN) return;
        double mineWhite = whiteShare(MY_SLOTS), otherWhite = whiteShare(OTHER_SLOTS);
        if (mineWhite >= 0 && otherWhite >= 0) {
            // Numbers are white too, so compare the two sides.
            if (mineWhite > 1.25 * otherWhite) group = 2;
            else if (otherWhite > 1.25 * mineWhite) group = 1;
        } else if (mineWhite >= 0) {
            group = mineWhite > 0.2 ? 2 : 1;
        } else if (otherWhite >= 0) {
            group = otherWhite > 0.2 ? 1 : 2;
        }
    }

    private double green(double[] border) {
        return share(border, true);
    }

    private double red(double[] border) {
        return share(border, false);
    }

    /** How much of a picture's two side borders is this colour. */
    private double share(double[] border, boolean green) {
        int hit = 0, all = 0;
        for (double bx : border) {
            for (double by = 35; by <= 105; by += 5) {
                boolean found = false;
                for (double o = -2; o <= 2; o++) {
                    int c = pixel((int) Math.round(x(bx + o)), (int) Math.round(y(by)), true);
                    int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
                    found |= green ? g > 130 && g > 1.4 * r && g > 1.4 * b : r > 130 && r > 1.8 * g && r > 1.8 * b;
                }
                all++;
                if (found) hit++;
            }
        }
        return (double) hit / all;
    }

    /** How white the small balls in a player's row are; -1 if there are none. */
    private double whiteShare(double first) {
        int white = 0, colored = 0, all = 0;
        for (double rx = first - 20; rx <= first + 5.4 * SLOT_STEP; rx += 2) {
            for (double dy = -15; dy <= 15; dy += 2) {
                int c = pixel((int) Math.round(x(rx)), (int) Math.round(y(SLOT_Y + dy)), true);
                int max = Math.max(c >> 16 & 255, Math.max(c >> 8 & 255, c & 255));
                int min = Math.min(c >> 16 & 255, Math.min(c >> 8 & 255, c & 255));
                all++;
                if (max > 125 && max - min < 0.3 * max) white++;
                else if (max > 80 && max - min > 0.4 * max) colored++;
            }
        }
        return white + colored < 0.05 * all || colored == 0 ? -1 : (double) white / (white + colored);
    }
}
