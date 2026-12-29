package com.qaseda.commander;

/** تحويل بين شبكة المحرك (0..24) والشاشة. يعمل مع القاعدة المربعة والمائلة (المعيّن). */
final class Geo {
    static final float G = 24;
    private final double[] m, inv;

    /** c: أربع زوايا بترتيب عقارب الساعة {x0,y0,...}. الزاوية الأولى هي (0,0) في الشبكة. */
    Geo(float[] c) {
        double x0 = c[0], y0 = c[1], x1 = c[2], y1 = c[3], x2 = c[4], y2 = c[5], x3 = c[6], y3 = c[7];
        double dx1 = x1 - x2, dx2 = x3 - x2, sx = x0 - x1 + x2 - x3, dy1 = y1 - y2, dy2 = y3 - y2, sy = y0 - y1 + y2 - y3;
        double d = dx1 * dy2 - dx2 * dy1, g = (sx * dy2 - dx2 * sy) / d, h = (dx1 * sy - sx * dy1) / d;
        m = new double[]{x1 - x0 + g * x1, x3 - x0 + h * x3, x0, y1 - y0 + g * y1, y3 - y0 + h * y3, y0, g, h, 1};
        inv = new double[]{m[4] - m[5] * m[7], m[2] * m[7] - m[1], m[1] * m[5] - m[2] * m[4], m[5] * m[6] - m[3], m[0] - m[2] * m[6], m[2] * m[3] - m[0] * m[5], m[3] * m[7] - m[4] * m[6], m[1] * m[6] - m[0] * m[7], m[0] * m[4] - m[1] * m[3]};
    }
    private static float[] map(double[] k, double x, double y) {
        double w = k[6] * x + k[7] * y + k[8];
        return new float[]{(float) ((k[0] * x + k[1] * y + k[2]) / w), (float) ((k[3] * x + k[4] * y + k[5]) / w)};
    }
    float[] toScreen(double gx, double gy) { return map(m, gx / G, gy / G); }
    float[] toGrid(double sx, double sy) { float[] p = map(inv, sx, sy); p[0] *= G; p[1] *= G; return p; }

    interface Safe { boolean ok(float x, float y); }
    /** أقرب نقطة آمنة على حافة الإنزال، أو null. */
    float[] nearest(float[] p, Safe safe) {
        float[] best = null; double bd = 1e18, a = .7, L = G - 2 * a;
        for (int i = 0; i < 160; i++) {
            int s = i / 40; double f = (i % 40) / 40.0 * L;
            float[] q = s == 0 ? toScreen(a + f, a) : s == 1 ? toScreen(G - a, a + f) : s == 2 ? toScreen(G - a - f, G - a) : toScreen(a, G - a - f);
            double d = Math.pow(q[0] - p[0], 2) + Math.pow(q[1] - p[1], 2);
            if (d < bd && safe.ok(q[0], q[1])) { bd = d; best = q; }
        }
        return best;
    }
    /** يحسب منطقة الإنزال من أماكن المباني وحدها. كل عنصر: {س, ص, العرض، الحجم بالمربعات}. */
    static Geo around(java.util.List<float[]> b) {
        // ميل الخريطة: ارتفاع القاعدة إلى عرضها، ضمن حدود معقولة
        double ax = 1e9, bx = -1e9, ay = 1e9, by = -1e9;
        for (float[] k : b) { ax = Math.min(ax, k[0]); bx = Math.max(bx, k[0]); ay = Math.min(ay, k[1]); by = Math.max(by, k[1]); }
        double q = b.size() < 5 || bx - ax < 1 ? .7 : Math.max(.56, Math.min(.8, (by - ay) / (bx - ax)));
        double u0 = 1e9, u1 = -1e9, v0 = 1e9, v1 = -1e9; java.util.List<Double> tile = new java.util.ArrayList<>();
        for (float[] k : b) tile.add(k[2] / (k[3] * 1.5));
        java.util.Collections.sort(tile); double S = tile.get(tile.size() / 2);
        for (float[] k : b) { // u وv: محورا الشبكة المائلة
            double u = (k[0] + k[1] / q) / 2, v = (k[1] / q - k[0]) / 2, r = k[3] * S / 2;
            u0 = Math.min(u0, u - r); u1 = Math.max(u1, u + r); v0 = Math.min(v0, v - r); v1 = Math.max(v1, v + r);
        }
        // المباني تشغل 20 مربعاً على الأكثر من 24، والباقي هامش إنزال
        S = Math.max(S, Math.max(u1 - u0, v1 - v0) / 20);
        double u = (u0 + u1) / 2, v = (v0 + v1) / 2, x = u - v, y = (u + v) * q, a = 12 * S;
        return new Geo(new float[]{(float) x, (float) (y - 2 * a * q), (float) (x + 2 * a), (float) y, (float) x, (float) (y + 2 * a * q), (float) (x - 2 * a), (float) y});
    }
    /** يبعد نقطة الإنزال عن مركز القاعدة. */
    float[] outward(float[] p, float by) { float[] c = toScreen(G / 2, G / 2); return new float[]{c[0] + (p[0] - c[0]) * by, c[1] + (p[1] - c[1]) * by}; }
}
