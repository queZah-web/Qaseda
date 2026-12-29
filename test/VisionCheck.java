package com.qaseda.commander;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import javax.imageio.ImageIO;

/** يتعلم من لقطة قاعدة، ويتعرف على قاعدة أخرى. */
public class VisionCheck {
    static int bad = 0;
    static void ok(boolean c, String m) { System.out.println((c ? "ok   " : "FAIL ") + m); if (!c) bad++; }
    static Vision.Img img(BufferedImage b) { return new Vision.Img(b.getWidth(), b.getHeight(), b.getRGB(0, 0, b.getWidth(), b.getHeight(), null, 0, b.getWidth())); }
    static List<String[]> rows(String f) throws Exception { List<String[]> l = new ArrayList<>(); for (String s : Files.readAllLines(new File(f).toPath())) l.add(s.split(" ")); return l; }
    static int size(String t) { return t.equals("castle") ? 4 : t.equals("store") || t.equals("elixir") ? 3 : 2; }
    static float f(String s) { return Float.parseFloat(s); }
    public static void main(String[] a) throws Exception {
        String d = a[0] + "/";
        BufferedImage A = ImageIO.read(new File(d + "citadel.png")), B = ImageIO.read(new File(d + "fort.png"));
        float k = B.getHeight() / (float) Vision.SHORT;
        BufferedImage N = new BufferedImage(B.getWidth(), B.getHeight(), BufferedImage.TYPE_INT_RGB); Random r = new Random(1);
        for (int y = 0; y < B.getHeight(); y++) for (int x = 0; x < B.getWidth(); x++) { int p = B.getRGB(x, y), q = 0; for (int s = 0; s < 24; s += 8) q |= Math.max(0, Math.min(255, (p >> s & 255) + (int) (r.nextGaussian() * 8))) << s; N.setRGB(x, y, q); }
        Vision.Img im = Vision.shrink(img(N), k);
        Map<String, Vision.Img> T = new LinkedHashMap<>(); Map<String, String> kind = new HashMap<>();
        for (String[] s : rows(d + "citadel.txt")) if (!s[0].equals("c") && !T.containsKey(s[1])) {
            int w = (int) f(s[4]), h = (int) f(s[5]), x = Math.max(0, (int) (f(s[2]) - w / 2f)), y = Math.max(0, (int) (f(s[3]) - h / 2f));
            T.put(s[1], Vision.shrink(img(A.getSubimage(x, y, Math.min(w, A.getWidth() - x), Math.min(h, A.getHeight() - y))), k)); kind.put(s[1], s[0]);
        }
        List<Vision.Hit> cards = new ArrayList<>(), bl = new ArrayList<>(); long t = System.nanoTime();
        for (String s : T.keySet()) if (kind.get(s).equals("t")) { for (Vision.Hit h : Vision.find(im, T.get(s), s, im.h / 2, im.h, .68f)) if (Vision.hasTroops(im, h, T.get(s))) cards.add(h); } else bl.addAll(Vision.find(im, T.get(s), s, 0, im.h, .66f));
        System.out.println("time " + (System.nanoTime() - t) / 1000000 + " ms");
        cards = Vision.strongest(cards); bl = Vision.strongest(bl);
        int want = 0, hit = 0; List<Vision.Hit> free = new ArrayList<>(bl); float[] c = new float[8]; int ci = 0;
        for (String[] s : rows(d + "fort.txt")) {
            if (s[0].equals("c")) { c[ci++] = f(s[2]); c[ci++] = f(s[3]); continue; }
            if (s[0].equals("t")) { boolean g = false; for (Vision.Hit h : cards) g |= h.type.equals(s[1]) && Math.hypot(h.x * k - f(s[2]), h.y * k - f(s[3])) < 12; ok(g != s[1].equals("bomber"), "card " + s[1] + (s[1].equals("bomber") ? " (empty) ignored" : "")); continue; }
            want++; boolean g = false;
            for (Iterator<Vision.Hit> i = free.iterator(); i.hasNext(); ) { Vision.Hit h = i.next(); if (h.type.equals(s[1]) && Math.hypot(h.x * k - f(s[2]), h.y * k - f(s[3])) < 14) { i.remove(); g = true; hit++; break; } }
            if (!g) System.out.println("  missed " + s[1] + " at " + s[2] + "," + s[3]);
        }
        for (Vision.Hit h : free) System.out.println("  false " + h.type + " " + h.x * k + "," + h.y * k + " " + h.score);
        ok(hit >= want * .85, "buildings " + hit + "/" + want); ok(free.size() <= 1, "false hits " + free.size());
        // بلا أي تعليم: نفس القاعدة من شكلها فقط
        for (String n : new String[]{"fort", "citadel"}) {
            Vision.Img q = Vision.shrink(img(n.equals("fort") ? N : A), k / Vision.FINE); long t1 = System.nanoTime(); List<Vision.Hit> ob = Vision.objects(q, (int) (285 * Vision.FINE), Vision.FINE); long ms = (System.nanoTime() - t1) / 1000000;
            int all = 0, got = 0; List<Vision.Hit> extra = new ArrayList<>(ob); String castle = "";
            for (String[] s : rows(d + n + ".txt")) if (s[0].equals("b")) { all++; Vision.Hit m = null; for (Vision.Hit h : extra) if (Math.hypot(h.x * k - f(s[2]), h.y * k - f(s[3])) < f(s[4]) * .6f) m = h; if (m != null) { got++; extra.remove(m); } else System.out.println("  unseen " + s[1] + " " + s[2] + "," + s[3]); if (s[1].equals("castle")) castle = s[2] + "," + s[3]; }
            for (Vision.Hit h : extra) System.out.println("  extra " + h.x * k + "," + h.y * k + " " + h.score);
            ok(got >= all * .8 && extra.size() <= 3, n + " untaught buildings " + got + "/" + all + " extra " + extra.size() + " in " + ms + " ms");
            boolean cs0 = false; for (Vision.Hit h : Vision.merge(new ArrayList<>(), ob)) if (h.type.equals("castle")) cs0 = Math.hypot(h.x * k - f(castle.split(",")[0]), h.y * k - f(castle.split(",")[1])) < 40; ok(cs0, n + " castle guessed");
        }
        Geo g = new Geo(c); float[] p = g.toScreen(5, 17), q = g.toGrid(p[0], p[1]);
        ok(Math.abs(q[0] - 5) < .01 && Math.abs(q[1] - 17) < .01, "grid round trip");
        // منطقة الإنزال تُحسب من المباني وحدها: كل نقاطها خارج القاعدة الحقيقية وداخل الخريطة
        List<float[]> bs = new ArrayList<>(); for (Vision.Hit h : bl) bs.add(new float[]{h.x * k, h.y * k, h.w * k, size(h.type)});
        Geo au = Geo.around(bs); int legal = 0, tot = 0;
        for (double e = .7; e < 23.3; e += .5) for (double[] s : new double[][]{{e, .7}, {23.3, e}, {e, 23.3}, {.7, e}}) { float[] z = au.toScreen(s[0], s[1]), v = g.toGrid(z[0], z[1]); tot++; if (v[0] >= 0 && v[1] >= 0 && v[0] < 24 && v[1] < 24 && !(v[0] > 2 && v[1] > 2 && v[0] < 22 && v[1] < 22)) legal++; }
        ok(legal > tot * .8, "auto drop zone legal, inside the map " + legal + "/" + tot);
        ok(au.nearest(new float[]{800, 700}, (x, y) -> y < 400)[1] < 400, "drop avoids troop bar"); ok(au.nearest(new float[]{0, 0}, (x, y) -> false) == null, "no safe place");
        // انزياح معروف
        int[] mv = new int[im.w * im.h]; for (int y = 0; y < im.h; y++) for (int x = 0; x < im.w; x++) mv[y * im.w + x] = x - 23 >= 0 && x - 23 < im.w && y + 41 < im.h ? im.px[(y + 41) * im.w + x - 23] : 0xff4f8a2c;
        float[] sh = Vision.shift(im, new Vision.Img(im.w, im.h, mv), 285); ok(Vision.same(im, im, 285) && !Vision.same(im, new Vision.Img(im.w, im.h, mv), 285), "still map detected"); ok(Math.abs(sh[0] - 23) < 2 && Math.abs(sh[1] + 41) < 2, "map shift " + sh[0] + "," + sh[1] + " votes " + sh[2]);
        Map<String, Integer> R = new TreeMap<>(); for (Vision.Hit h : Vision.resources(Vision.shrink(img(A), k), 285, new HashSet<>())) R.merge(h.type, 1, Integer::sum);
        ok(R.toString().equals("{dark=1, elixir=1, store=1}"), "resources by colour, untaught " + R);
        // نفس القاعدة أصغر على الشاشة، كما في أبعد تقريب
        { BufferedImage S = new BufferedImage(A.getWidth(), A.getHeight(), BufferedImage.TYPE_INT_RGB); java.awt.Graphics2D gr = S.createGraphics(); gr.setColor(new java.awt.Color(0x4f8a2c)); gr.fillRect(0, 0, S.getWidth(), S.getHeight()); gr.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC); gr.drawImage(A.getSubimage(0, 0, 1600, 570), 200, 60, 1200, 427, null);
          int all = 0, got = 0; List<Vision.Hit> ob = Vision.objects(Vision.shrink(img(S), k / Vision.FINE), (int) (285 * Vision.FINE), Vision.FINE); int n0 = ob.size();
          for (String[] s : rows(d + "citadel.txt")) if (s[0].equals("b")) { all++; for (Vision.Hit h : ob) if (Math.hypot(h.x * k - 200 - f(s[2]) * .75, h.y * k - 60 - f(s[3]) * .75) < f(s[4]) * .5f) { got++; ob.remove(h); break; } }
          ok(got >= all * .8 && ob.size() <= 4, "small untaught buildings " + got + "/" + all + " extra " + ob.size()); }
        // رقم لم يُقرأ: البطاقة تُكتشف من مكانها
        { List<Cards.Count> cs1 = new ArrayList<>(); int i1 = 0; for (String[] s : rows(d + "citadel.txt")) if (s[0].equals("t")) { float rr = f(s[4]) / 1.7f; if (i1 != 2 && i1 != 5) cs1.add(new Cards.Count(9, f(s[2]) - rr * .78f, f(s[3]) - rr * .93f, rr * .28f)); i1++; }
          ok(Cards.fill(cs1, Vision.shrink(img(A), k), k, A.getHeight()).size() == 6, "unread cards found, none invented"); }
        // الأعداد في زاوية البطاقة: المربع المستنتج يجب أن يتوسط الجندي
        List<Cards.Count> cs = new ArrayList<>(); List<float[]> mid = new ArrayList<>();
        for (String[] s : rows(d + "citadel.txt")) if (s[0].equals("t")) { float rr = f(s[4]) / 1.7f; mid.add(new float[]{f(s[2])}); cs.add(new Cards.Count(9, f(s[2]) - rr * .78f, f(s[3]) - rr * .93f, rr * .28f)); }
        float worst = 0; List<float[]> bx = Cards.boxes(cs, A.getWidth(), A.getHeight(), Vision.shrink(img(A), k), k); for (int i = 0; i < bx.size(); i++) worst = Math.max(worst, Math.abs((bx.get(i)[0] + bx.get(i)[2]) / 2 - mid.get(i)[0]));
        ok(bx.size() == mid.size() && worst < 14, "card boxes centred, worst " + worst + "px");
        System.exit(bad == 0 ? 0 : 1);
    }
}
