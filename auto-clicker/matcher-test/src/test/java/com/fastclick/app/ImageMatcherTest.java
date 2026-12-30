package com.fastclick.app;

import static org.junit.Assert.*;

import com.fastclick.app.ImageMatcher.Match;
import com.fastclick.app.ImageMatcher.Picture;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.Random;
import org.junit.Test;

public class ImageMatcherTest {
    static final int W = 1080, H = 2400;

    /** A busy fake phone screen: gradient, cards, text and round icons. */
    static BufferedImage screen(long seed) {
        BufferedImage b = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = b.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0, 0, new Color(30, 40, 70), W, H, new Color(120, 90, 160)));
        g.fillRect(0, 0, W, H);
        Random r = new Random(seed);
        for (int i = 0; i < 60; i++) {
            g.setColor(new Color(r.nextInt(0xffffff)));
            int x = r.nextInt(W), y = r.nextInt(H), s = 40 + r.nextInt(160);
            if (i % 2 == 0) g.fillOval(x, y, s, s); else g.fillRoundRect(x, y, s * 2, s, 20, 20);
            g.setColor(Color.WHITE);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 20 + r.nextInt(30)));
            g.drawString("Item " + r.nextInt(999), x, y + s / 2);
        }
        g.dispose();
        return b;
    }

    static void button(BufferedImage b, int x, int y, int w, int h, Color c, String text) {
        Graphics2D g = b.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(c);
        g.fillRect(x, y, w, h);
        g.setColor(Color.WHITE);
        g.fillOval(x + h / 5, y + h / 5, h * 3 / 5, h * 3 / 5);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, h / 2));
        g.drawString(text, x + h, y + h * 2 / 3);
        g.dispose();
    }

    static Picture pic(BufferedImage b) {
        int w = b.getWidth(), h = b.getHeight();
        return new Picture(b.getRGB(0, 0, w, h, null, 0, w), w, h);
    }

    static Picture template(int w, int h, Color c) {
        BufferedImage b = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        button(b, 0, 0, w, h, c, "GO");
        return pic(b);
    }

    @Test public void findsExactPositionForAllSizesAndAlignments() {
        Random r = new Random(5);
        int[][] sizes = {{20, 16}, {32, 32}, {47, 33}, {90, 90}, {260, 96}, {100, 140}, {129, 131}, {500, 210}};
        for (int[] z : sizes) for (int i = 0; i < 12; i++) {
            BufferedImage s = screen(i);
            int x = r.nextInt(W - z[0]), y = r.nextInt(H - z[1]);
            button(s, x, y, z[0], z[1], new Color(200, 40, 40), "GO");
            Match m = ImageMatcher.find(pic(s), template(z[0], z[1], new Color(200, 40, 40)), 0.85);
            assertNotNull(z[0] + "x" + z[1] + " at " + x + "," + y, m);
            assertEquals(x, m.x);
            assertEquals(y, m.y);
        }
    }

    @Test public void ignoresScreensWithoutTheImage() {
        for (int i = 0; i < 30; i++)
            for (int[] z : new int[][] {{47, 33}, {90, 90}, {260, 96}})
                assertNull(ImageMatcher.find(pic(screen(i)), template(z[0], z[1], new Color(200, 40, 40)), 0.85));
    }

    @Test public void rejectsSameShapeInAnotherColour() {
        BufferedImage s = screen(1);
        button(s, 301, 777, 260, 96, new Color(40, 90, 200), "GO");
        assertNull(ImageMatcher.find(pic(s), template(260, 96, new Color(200, 40, 40)), 0.85));
    }

    @Test public void checksOnePlaceOnly() {
        BufferedImage with = screen(3), without = screen(3);
        Color red = new Color(200, 40, 40);
        button(with, 400, 1500, 260, 96, red, "GO");
        Picture t = template(260, 96, red), yes = pic(with), no = pic(without);
        assertNotNull(ImageMatcher.findAt(yes, t, 0.85, 400, 1500));
        assertNotNull(ImageMatcher.findAt(yes, t, 0.85, 401, 1499));
        assertNull(ImageMatcher.findAt(yes, t, 0.85, 440, 1500));
        assertNull(ImageMatcher.findAt(no, t, 0.85, 400, 1500));
        assertNull(ImageMatcher.findAt(yes, t, 0.85, 5000, 5000)); // a place from a turned screen
        long start = System.nanoTime();
        for (int i = 0; i < 200; i++) ImageMatcher.findAt(no, t, 0.85, 400, 1500);
        System.out.printf("one place: %.2f ms%n", (System.nanoTime() - start) / 2e8);
    }

    @Test public void toleratesNoise() {
        BufferedImage s = screen(2);
        button(s, 503, 1201, 120, 90, new Color(200, 40, 40), "GO");
        Picture p = pic(s);
        Random r = new Random(1);
        for (int i = 0; i < p.argb.length; i++) {
            int c = p.argb[i], n = r.nextInt(21) - 10, o = 0;
            for (int k = 0; k < 24; k += 8) o |= Math.max(0, Math.min(255, ((c >> k) & 255) + n)) << k;
            p.argb[i] = o;
        }
        Match m = ImageMatcher.find(p, template(120, 90, new Color(200, 40, 40)), 0.85);
        assertNotNull(m);
        assertEquals(503, m.x);
        assertEquals(1201, m.y);
    }

    @Test public void detectsPlainAreas() {
        assertTrue(ImageMatcher.isPlain(new Picture(new int[900], 30, 30)));
        assertFalse(ImageMatcher.isPlain(template(60, 40, Color.RED)));
    }

    @Test public void followsAnImageThatMovesAndDisappears() {
        Color red = new Color(200, 40, 40);
        Picture t = template(120, 90, red);
        BufferedImage a = screen(4), b = screen(4);
        button(a, 101, 305, 120, 90, red, "GO");
        button(b, 733, 1807, 120, 90, red, "GO");
        Match m = ImageMatcher.find(pic(a), t, 0.85, null);
        assertEquals(101, m.x);
        assertEquals(101, ImageMatcher.find(pic(a), t, 0.85, m).x);
        assertEquals(733, ImageMatcher.find(pic(b), t, 0.85, m).x);
        assertNull(ImageMatcher.find(pic(screen(4)), t, 0.85, m));
    }

    @Test public void reusedBuffersShowTheNewFrame() {
        Color red = new Color(200, 40, 40);
        Picture t = template(120, 90, red), p = pic(screen(6));
        assertNull(ImageMatcher.find(p, t, 0.85));
        BufferedImage b = screen(6);
        button(b, 400, 900, 120, 90, red, "GO");
        System.arraycopy(pic(b).argb, 0, p.argb, 0, p.argb.length);
        p.changed();
        assertEquals(400, ImageMatcher.find(p, t, 0.85).x);
    }

    @Test public void reportsSpeed() {
        for (int[] z : new int[][] {{40, 40}, {120, 120}, {300, 140}}) {
            Picture t = template(z[0], z[1], new Color(200, 40, 40)), s = pic(screen(3));
            long a = 0;
            for (int i = 0; i < 60; i++) {
                if (i == 30) a = System.nanoTime();
                s.changed();
                ImageMatcher.find(s, t, 0.85);
            }
            System.out.printf("scan %dx%d: %.1f ms%n", z[0], z[1], (System.nanoTime() - a) / 30e6);
        }
    }
}
