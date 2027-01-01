package com.qaseda.aimline;

import java.util.ArrayList;
import java.util.List;

/** Finds upright bars beside the table in a screenshot: one of them is nearly always the power control. */
final class PowerBar {
    private PowerBar() {
    }

    private static final class Edge {
        int x, top, bottom;
    }

    /** Each result is {x, top, bottom} of a bar's inside; the left side first, where most games have it. */
    static List<double[]> find(int[] px, int w, int h, double left, double right) {
        List<double[]> out = new ArrayList<>();
        int margin = (int) (0.06 * w); // the table's frame
        out.addAll(side(px, w, h, 4, (int) left - margin));
        out.addAll(side(px, w, h, (int) right + margin, w - 4));
        return out;
    }

    private static List<double[]> side(int[] px, int w, int h, int from, int to) {
        List<Edge> edges = new ArrayList<>();
        for (int x = from; x < to; x++) {
            Edge e = longest(px, w, h, x);
            // The table's own frame is longer than any control beside it.
            if (e != null && e.bottom - e.top > 0.22 * h && e.bottom - e.top < 0.72 * h) edges.add(e);
        }
        List<double[]> bars = new ArrayList<>();
        List<Integer> widths = new ArrayList<>();
        List<int[]> spans = new ArrayList<>();
        for (Edge a : edges) {
            for (Edge b : edges) {
                int width = b.x - a.x;
                if (width < 0.008 * w || width > 0.07 * w) continue;
                if (Math.abs(a.top - b.top) > 0.05 * h || Math.abs(a.bottom - b.bottom) > 0.05 * h) continue;
                double x = (a.x + b.x) / 2.0, top = Math.max(a.top, b.top), bottom = Math.min(a.bottom, b.bottom);
                int same = -1;
                for (int i = 0; i < bars.size(); i++) if (Math.abs(bars.get(i)[0] - x) < 0.03 * w) same = i;
                if (same < 0) {
                    bars.add(new double[] {x, top, bottom});
                    widths.add(width);
                    spans.add(new int[] {a.x, b.x});
                    continue;
                }
                spans.get(same)[0] = Math.min(spans.get(same)[0], a.x);
                spans.get(same)[1] = Math.max(spans.get(same)[1], b.x);
                if (width < widths.get(same)) {
                    // Of bars within bars, the innermost is the track itself.
                    bars.set(same, new double[] {x, top, bottom});
                    widths.set(same, width);
                }
            }
        }
        for (int i = 0; i < bars.size(); i++) bars.get(i)[0] = (spans.get(i)[0] + spans.get(i)[1]) / 2.0;
        return bars;
    }

    /** The longest upright line here, passing over short breaks such as a slider's knob. */
    private static Edge longest(int[] px, int w, int h, int x) {
        Edge best = null;
        int start = -1, last = -1, hits = 0, gap = h / 16;
        for (int y = 0; y <= h; y++) {
            boolean on = y < h && differ(px[y * w + x - 2], px[y * w + x + 2]);
            if (on) {
                if (start < 0) {
                    start = y;
                    hits = 0;
                }
                last = y;
                hits++;
            } else if (start >= 0 && (y == h || y - last > gap)) {
                if (hits > 0.8 * (last - start) && (best == null || last - start > best.bottom - best.top)) {
                    best = new Edge();
                    best.x = x;
                    best.top = start;
                    best.bottom = last;
                }
                start = -1;
            }
        }
        return best;
    }

    private static boolean differ(int a, int b) {
        return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255))
                + Math.abs((a & 255) - (b & 255)) > 40;
    }
}
