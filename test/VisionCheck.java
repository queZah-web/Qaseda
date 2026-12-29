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
        Geo g = new Geo(c); float[] p = g.toScreen(5, 17), q = g.toGrid(p[0], p[1]);
        ok(Math.abs(q[0] - 5) < .01 && Math.abs(q[1] - 17) < .01, "grid round trip"); ok(Geo.valid(c, B.getWidth(), B.getHeight()), "corners valid");
        ok(!Geo.valid(new float[]{0, 0, 900, 700, 900, 0, 0, 700}, 1600, 720), "crossed corners refused");
        float lim = 400; float[] z = g.drop(23.3, 23.3, (x, y) -> y < lim); ok(z != null && z[1] < lim, "drop avoids troop bar");
        ok(g.drop(5, .7, (x, y) -> false) == null, "no safe place");
        System.exit(bad == 0 ? 0 : 1);
    }
}
