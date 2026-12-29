package com.qaseda.commander;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** يفهم أعداد الجنود (x20) التي قرأها التعرف على النص، ويستنتج مكان كل بطاقة. */
final class Cards {
    static final class Word { final String s; final float l, t, r, b; Word(String s, float l, float t, float r, float b) { this.s = s; this.l = l; this.t = t; this.r = r; this.b = b; } }
    static final class Count { final int n; final float x, y, h; Count(int n, float x, float y, float h) { this.n = n; this.x = x; this.y = y; this.h = h; } }
    private static final Pattern N = Pattern.compile("^[xX×*]\\s?([0-9OoIlSB]{1,3})$|^([0-9OoIl]{1,3})[xX×]$");

    static List<Count> counts(List<Word> words) {
        List<Word> w = new ArrayList<>(words); w.sort((a, b) -> Float.compare(a.l, b.l));
        List<Count> out = new ArrayList<>();
        for (int i = 0; i < w.size(); i++) {
            Word a = w.get(i); String s = a.s.trim(); float r = a.r;
            // أحياناً يُقرأ الحرف x منفصلاً عن الرقم
            if (s.matches("[xX×]")) for (Word o : w) if (o != a && o.s.trim().matches("[0-9OoIl]{1,3}") && o.l >= a.r - 4 && o.l - a.r < (a.b - a.t) && Math.abs(o.t - a.t) < (a.b - a.t) * .6f) { s += o.s.trim(); r = o.r; break; }
            Matcher m = N.matcher(s); if (!m.matches()) continue;
            String d = (m.group(1) != null ? m.group(1) : m.group(2)).replaceAll("[Oo]", "0").replaceAll("[Il]", "1").replace('S', '5').replace('B', '8');
            int n = Integer.parseInt(d); if (n <= 300) out.add(new Count(n, (a.l + r) / 2, (a.t + a.b) / 2, a.b - a.t));
        }
        if (out.size() < 2) return out;
        // الأعداد في صف واحد: نحذف الشاذ عن الارتفاع الأوسط
        List<Float> ys = new ArrayList<>(); for (Count c : out) ys.add(c.y); Collections.sort(ys); float y = ys.get(ys.size() / 2);
        out.removeIf(c -> Math.abs(c.y - y) > c.h * 1.5f);
        return out;
    }
    /** بطاقات لم يُقرأ رقمها: البطاقات على مسافات متساوية، فننظر في كل مكان فارغ. عددها -1 أي غير معروف. */
    static List<Count> fill(List<Count> l, Vision.Img im, float k, float bottom) {
        if (l.size() < 3) return l;
        List<Count> s = new ArrayList<>(l), out = new ArrayList<>(l); s.sort((a, b) -> Float.compare(a.x, b.x));
        float p = 1e9f, y = 0, h = 0; for (int i = 1; i < s.size(); i++) if (s.get(i).x - s.get(i - 1).x > s.get(i).h * 2) p = Math.min(p, s.get(i).x - s.get(i - 1).x);
        for (Count c : s) { y += c.y / s.size(); h += c.h / s.size(); }
        if (p > 1e8f) return l;
        List<Float> sat = new ArrayList<>(); for (Count c : s) sat.add(look(im, k, c.x, y, h, p)); Collections.sort(sat); float min = sat.get(sat.size() / 2) * .6f;
        for (int e = -1; e <= 1; e += 2) for (float x = e < 0 ? s.get(0).x - p : s.get(s.size() - 1).x + p; x > p * .3f && x < im.w * k - p * .3f && look(im, k, x, y, h, p) >= min; x += e * p) out.add(new Count(-1, x, y, h));
        for (int i = 1; i < s.size(); i++) { int n = Math.round((s.get(i).x - s.get(i - 1).x) / p); for (int j = 1; j < n; j++) { float x = s.get(i - 1).x + (s.get(i).x - s.get(i - 1).x) * j / n; if (look(im, k, x, y, h, p) >= min) out.add(new Count(-1, x, y, h)); } }
        return out;
    }
    /** تشبع ألوان ما تحت الرقم. */
    private static float look(Vision.Img im, float k, float x, float y, float h, float p) { float w = Math.min(p, h * 7) * .5f; return Vision.saturation(im, x / k, (y + h * .6f + w / 2) / k, w / k, w / k); }
    /** دور تقريبي لجندي مجهول: القليل ضخم وينزل أولاً، والكثير صغير ويتبعه. */
    static String role(int n) { return n < 0 ? "warrior" : n <= 2 ? "dragon" : n <= 10 ? "giant" : "warrior"; }
    /** أقرب عدد إلى بطاقة، أو -1. */
    static int near(List<Count> l, float x, float y, float w, float h) {
        Count best = null; double bd = 1e9;
        for (Count c : l) { double d = Math.hypot(c.x - x, (c.y - y) * .7); if (Math.abs(c.x - x) < w * .85f && Math.abs(c.y - y) < h * 1.3f && d < bd) { bd = d; best = c; } }
        return best == null ? -1 : best.n;
    }
    /** مربع صورة الجندي المتوقع لكل عدد {l,t,r,b}. bottom: أسفل الشاشة. */
    static List<float[]> boxes(List<Count> l, float screenW, float bottom) { return boxes(l, screenW, bottom, null, 1); }
    /** im: اللقطة المصغرة بنسبة k، لضبط المربع على وسط البطاقة. */
    static List<float[]> boxes(List<Count> l, float screenW, float bottom, Vision.Img im, float k) {
        List<float[]> out = new ArrayList<>(); if (l.isEmpty()) return out;
        List<Count> s = new ArrayList<>(l); s.sort((a, b) -> Float.compare(a.x, b.x)); float pitch = 1e9f;
        for (int i = 1; i < s.size(); i++) if (s.get(i).x - s.get(i - 1).x > s.get(i).h * 2) pitch = Math.min(pitch, s.get(i).x - s.get(i - 1).x);
        float mid = im == null || s.size() < 2 ? 0 : center(s, pitch, bottom, im, k);
        for (Count c : s) {
            float w = Math.min(pitch, c.h * 7) * .6f, room = bottom - c.y - c.h * .6f;
            // العدد في أعلى البطاقة غالباً، فالصورة تحته. وإن كان أسفلها فالصورة فوقه
            float t = room > w * .7f ? c.y + c.h * .6f : c.y - c.h * .6f - w;
            float x0 = Math.max(0, c.x + mid - w / 2); out.add(new float[]{x0, t, Math.min(screenW, x0 + w), Math.min(bottom - 2, t + w)});
        }
        return out;
    }
    /** الرقم قد يكون في زاوية البطاقة. الفراغ بين البطاقات عمود متجانس، ووسط البطاقة بين فراغين. */
    private static float center(List<Count> s, float pitch, float bottom, Vision.Img im, float k) {
        int n = 41; float[] v = new float[n]; float lo = 1e18f, sum = 0; int y1 = Math.min(im.h, (int) (bottom / k));
        for (int j = 0; j < n; j++) {
            float d = (j / (float) (n - 1) - .5f) * pitch; int used = 0;
            for (Count c : s) for (int e = -1; e <= 1; e += 2) {
                int x = Math.round((c.x + d + e * pitch / 2) / k), y0 = Math.max(0, (int) ((c.y - c.h * 1.6f) / k)); if (x < 0 || x >= im.w) continue;
                double m = 0, q = 0; int z = 0; for (int y = y0; y < y1; y++, z++) { int p = im.px[y * im.w + x], g = (p >> 16 & 255) + (p >> 8 & 255) + (p & 255); m += g; q += (double) g * g; }
                if (z > 0) { v[j] += Math.sqrt(Math.max(0, q / z - m / z * (m / z))); used++; }
            }
            v[j] /= Math.max(1, used); lo = Math.min(lo, v[j]); sum += v[j];
        }
        if (lo > sum / n * .5f) return 0; // لا فراغ واضح
        int at = 0; for (int j = 0; j < n; j++) if (v[j] == lo) at = j;
        // وسط الفراغ كله، لا طرفه
        float lim = lo + (sum / n - lo) * .25f; int l = at, h = at; while (l > 0 && v[l - 1] <= lim) l--; while (h < n - 1 && v[h + 1] <= lim) h++;
        return ((l + h) / 2f / (n - 1) - .5f) * pitch;
    }
}
