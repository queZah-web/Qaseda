package com.qaseda.commander;

import java.util.ArrayList;
import java.util.List;

/** التعرف على الصور: يبحث عن عينة علّمها المستخدم داخل لقطة الشاشة. بلا أي اعتماد على أندرويد. */
final class Vision {
    /** نصغّر كل لقطة حتى يصبح ضلعها القصير بهذا الطول: أسرع وأقل تأثراً بالتشويش. */
    static final int SHORT = 360;

    static final class Img {
        final int w, h; final int[] px;
        Img(int w, int h, int[] px) { this.w = w; this.h = h; this.px = px; }
    }
    static final class Hit {
        final String type; final float x, y, w, h, score;
        Hit(String type, float x, float y, float w, float h, float score) { this.type = type; this.x = x; this.y = y; this.w = w; this.h = h; this.score = score; }
    }

    /** تصغير بمتوسط المساحة. */
    static Img shrink(Img s, float f) {
        if (f <= 1.01f) return s;
        int w = Math.max(1, Math.round(s.w / f)), h = Math.max(1, Math.round(s.h / f));
        int[] o = new int[w * h];
        for (int y = 0; y < h; y++) {
            int y0 = Math.min(s.h - 1, (int) (y * f)), y1 = Math.min(s.h, Math.max(y0 + 1, (int) ((y + 1) * f)));
            for (int x = 0; x < w; x++) {
                int x0 = Math.min(s.w - 1, (int) (x * f)), x1 = Math.min(s.w, Math.max(x0 + 1, (int) ((x + 1) * f)));
                int r = 0, g = 0, b = 0, n = 0;
                for (int j = y0; j < y1; j++) for (int i = x0; i < x1; i++) { int c = s.px[j * s.w + i]; r += c >> 16 & 255; g += c >> 8 & 255; b += c & 255; n++; }
                o[y * w + x] = 0xff000000 | r / n << 16 | g / n << 8 | b / n;
            }
        }
        return new Img(w, h, o);
    }

    /** نقاط مختارة داخل شكل بيضوي وسط العينة، لأن زواياها أرض وليست مبنى. */
    private static final class Probe {
        final int[] dx, dy; final float[][] v = new float[3][]; final float[] mean = new float[3]; float norm;
        Probe(Img t, int max) {
            List<int[]> p = new ArrayList<>();
            int step = Math.max(1, (int) Math.sqrt(t.w * t.h * .78 / max));
            for (int y = step / 2; y < t.h; y += step) for (int x = step / 2; x < t.w; x += step) {
                float a = (x + .5f) / t.w * 2 - 1, b = (y + .5f) / t.h * 2 - 1;
                if (a * a + b * b <= 1) p.add(new int[]{x, y});
            }
            int n = p.size(); dx = new int[n]; dy = new int[n];
            for (int c = 0; c < 3; c++) v[c] = new float[n];
            for (int i = 0; i < n; i++) {
                dx[i] = p.get(i)[0]; dy[i] = p.get(i)[1];
                int q = t.px[dy[i] * t.w + dx[i]];
                for (int c = 0; c < 3; c++) { v[c][i] = q >> (16 - 8 * c) & 255; mean[c] += v[c][i] / n; }
            }
            float s = 0;
            for (int c = 0; c < 3; c++) for (int i = 0; i < n; i++) { v[c][i] -= mean[c]; s += v[c][i] * v[c][i]; }
            norm = (float) Math.sqrt(s);
        }
        /** ترابط طبيعي بين 0 و1، ناقص عقوبة على اختلاف اللون العام. */
        float score(Img im, int ox, int oy) {
            int n = dx.length; float cov = 0, var = 0, diff = 0;
            float s0 = 0, s1 = 0, s2 = 0, q = 0;
            for (int i = 0; i < n; i++) {
                int p = im.px[(oy + dy[i]) * im.w + ox + dx[i]];
                int r = p >> 16 & 255, g = p >> 8 & 255, b = p & 255;
                s0 += r; s1 += g; s2 += b; q += r * r + g * g + b * b;
                cov += v[0][i] * r + v[1][i] * g + v[2][i] * b;
            }
            var = q - (s0 * s0 + s1 * s1 + s2 * s2) / n;
            if (var < 1 || norm < 1) return 0;
            diff = (Math.abs(s0 / n - mean[0]) + Math.abs(s1 / n - mean[1]) + Math.abs(s2 / n - mean[2])) / 765f;
            return cov / (norm * (float) Math.sqrt(var)) - diff * .6f;
        }
    }

    /** كل مواضع العينة t داخل الشريط العمودي [top, bottom) من الصورة. */
    static List<Hit> find(Img im, Img t, String type, int top, int bottom, float min) {
        List<Hit> out = new ArrayList<>();
        int W = im.w - t.w, H = Math.min(bottom, im.h) - t.h;
        if (W < 0 || H < top || t.w < 4 || t.h < 4) return out;
        Probe fast = new Probe(t, 60), full = new Probe(t, 400);
        int cw = W / 2 + 1, ch = (H - top) / 2 + 1;
        float[] m = new float[cw * ch];
        for (int j = 0; j < ch; j++) for (int i = 0; i < cw; i++) m[j * cw + i] = fast.score(im, i * 2, top + j * 2);
        for (int j = 0; j < ch; j++) for (int i = 0; i < cw; i++) {
            float s = m[j * cw + i];
            if (s < min - .2f || !peak(m, cw, ch, i, j, s)) continue;
            float best = -1; int bx = 0, by = 0;
            for (int y = Math.max(top, top + j * 2 - 2); y <= Math.min(H, top + j * 2 + 2); y++) for (int x = Math.max(0, i * 2 - 2); x <= Math.min(W, i * 2 + 2); x++) {
                float f = full.score(im, x, y);
                if (f > best) { best = f; bx = x; by = y; }
            }
            if (best >= min) out.add(new Hit(type, bx + t.w / 2f, by + t.h / 2f, t.w, t.h, best));
        }
        return out;
    }
    private static boolean peak(float[] m, int w, int h, int i, int j, float s) {
        for (int y = Math.max(0, j - 1); y <= Math.min(h - 1, j + 1); y++) for (int x = Math.max(0, i - 1); x <= Math.min(w - 1, i + 1); x++) if (m[y * w + x] > s) return false;
        return true;
    }

    /** عند تداخل النتائج نُبقي الأعلى تشابهاً. */
    static List<Hit> strongest(List<Hit> all) {
        List<Hit> in = new ArrayList<>(all), out = new ArrayList<>();
        in.sort((a, b) -> Float.compare(b.score, a.score));
        next:
        for (Hit h : in) {
            for (Hit o : out) if (Math.abs(h.x - o.x) < (h.w + o.w) * .3f && Math.abs(h.y - o.y) < (h.h + o.h) * .3f) continue next;
            out.add(h);
        }
        return out;
    }

    /** متوسط تشبع اللون في مستطيل. البطاقة المنتهية تصبح رمادية فينخفض. */
    static float saturation(Img im, float cx, float cy, float w, float h) {
        int x0 = Math.max(0, (int) (cx - w / 2)), x1 = Math.min(im.w, (int) (cx + w / 2)), y0 = Math.max(0, (int) (cy - h / 2)), y1 = Math.min(im.h, (int) (cy + h / 2));
        long s = 0; int n = 0;
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
            int c = im.px[y * im.w + x], r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
            s += Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)); n++;
        }
        return n == 0 ? 0 : s / (float) n;
    }

    /** البطاقة الرمادية فارغة: لونها أقل بكثير من العينة الملونة. */
    static boolean hasTroops(Img im, Hit h, Img sample) { return saturation(im, h.x, h.y, h.w, h.h) >= .5f * saturation(sample, sample.w / 2f, sample.h / 2f, sample.w, sample.h); }
}
