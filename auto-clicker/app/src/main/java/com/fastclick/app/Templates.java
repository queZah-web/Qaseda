package com.fastclick.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Point;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The user's pictures, stored as PNG files, one folder for each use. */
final class Templates {
    /** Pressed whenever they appear; pictures of plan steps; screens that pause everything. */
    static final String IMAGES = "templates", STEPS = "steps", LOADING = "loading";

    static List<File> files(Context c, String use) {
        File[] f = dir(c, use).listFiles((d, n) -> n.endsWith(".png"));
        if (f == null) return new ArrayList<>();
        Arrays.sort(f);
        return new ArrayList<>(Arrays.asList(f));
    }

    static String save(Context c, String use, Bitmap b) throws IOException {
        return save(c, use, b, "");
    }

    /** Saves a picture along with the place on the screen that it was cut from. */
    static void save(Context c, String use, Bitmap b, Point at) throws IOException {
        save(c, use, b, "_" + at.x + "_" + at.y);
    }

    /** The place given to save, or null. */
    static Point place(File f) {
        String[] part = f.getName().replace(".png", "").split("_");
        return part.length < 3 ? null : new Point(Integer.parseInt(part[1]), Integer.parseInt(part[2]));
    }

    /** Returns the new file's name. */
    private static String save(Context c, String use, Bitmap b, String note) throws IOException {
        long name = System.currentTimeMillis();
        while (new File(dir(c, use), name + note + ".png").exists()) name++; // several can be saved at once
        File f = new File(dir(c, use), name + note + ".png");
        try (OutputStream o = new FileOutputStream(f)) {
            if (!b.compress(Bitmap.CompressFormat.PNG, 100, o)) throw new IOException("compress");
        }
        return f.getName();
    }

    static File file(Context c, String use, String name) {
        return new File(dir(c, use), name);
    }

    static List<ImageMatcher.Picture> load(Context c, String use) {
        List<ImageMatcher.Picture> out = new ArrayList<>();
        for (File f : files(c, use)) {
            ImageMatcher.Picture p = load(f);
            if (p != null) out.add(p);
        }
        return out;
    }

    /** A picture in the same ABGR order as captured frames, or null when it cannot be read. */
    static ImageMatcher.Picture load(File f) {
        Bitmap b = BitmapFactory.decodeFile(f.getPath());
        if (b == null) return null;
        ImageMatcher.Picture p = picture(b);
        for (int i = 0; i < p.argb.length; i++) {
            int v = p.argb[i];
            p.argb[i] = (v & 0xFF00FF00) | ((v & 255) << 16) | ((v >> 16) & 255);
        }
        return p;
    }

    static ImageMatcher.Picture picture(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        return new ImageMatcher.Picture(px, w, h);
    }

    private static File dir(Context c, String use) {
        File d = new File(c.getFilesDir(), use);
        d.mkdirs();
        return d;
    }

    private Templates() {}
}
