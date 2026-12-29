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
    /** شكل رباعي محدّب بترتيب صحيح ومساحته معقولة. */
    static boolean valid(float[] c, float w, float h) {
        double area = 0; int sign = 0;
        for (int i = 0; i < 4; i++) {
            float ax = c[i * 2], ay = c[i * 2 + 1], bx = c[(i * 2 + 2) % 8], by = c[(i * 2 + 3) % 8], dx = c[(i * 2 + 4) % 8], dy = c[(i * 2 + 5) % 8];
            double z = (double) (bx - ax) * (dy - by) - (double) (by - ay) * (dx - bx);
            int s = z > 0 ? 1 : -1;
            if (z == 0 || (sign != 0 && s != sign)) return false;
            sign = s; area += (double) ax * by - (double) bx * ay;
        }
        return Math.abs(area / 2) > w * h * .06;
    }
    private static float[] map(double[] k, double x, double y) {
        double w = k[6] * x + k[7] * y + k[8];
        return new float[]{(float) ((k[0] * x + k[1] * y + k[2]) / w), (float) ((k[3] * x + k[4] * y + k[5]) / w)};
    }
    float[] toScreen(double gx, double gy) { return map(m, gx / G, gy / G); }
    float[] toGrid(double sx, double sy) { float[] p = map(inv, sx, sy); p[0] *= G; p[1] *= G; return p; }

    interface Safe { boolean ok(float x, float y); }
    /** إن وقعت النقطة فوق شريط الجنود أو زر عائم، ننتقل إلى أقرب نقطة آمنة على حافة الإنزال. */
    float[] drop(double gx, double gy, Safe safe) {
        float[] p = toScreen(gx, gy);
        if (safe.ok(p[0], p[1])) return p;
        float[] best = null; double bd = 1e18; double a = .7, L = G - 2 * a;
        for (int i = 0; i < 160; i++) {
            int s = i / 40; double f = (i % 40) / 40.0 * L;
            float[] q = s == 0 ? toScreen(a + f, a) : s == 1 ? toScreen(G - a, a + f) : s == 2 ? toScreen(G - a - f, G - a) : toScreen(a, G - a - f);
            double d = Math.pow(q[0] - p[0], 2) + Math.pow(q[1] - p[1], 2);
            if (d < bd && safe.ok(q[0], q[1])) { bd = d; best = q; }
        }
        return best;
    }
}
