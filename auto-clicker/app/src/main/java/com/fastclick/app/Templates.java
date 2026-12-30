package com.fastclick.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The images the user asked to look for, stored as PNG files. */
final class Templates {
    static List<File> files(Context c) {
        File[] f = dir(c).listFiles((d, n) -> n.endsWith(".png"));
        if (f == null) return new ArrayList<>();
        Arrays.sort(f);
        return new ArrayList<>(Arrays.asList(f));
    }

    static void save(Context c, Bitmap b) throws IOException {
        File f = new File(dir(c), System.currentTimeMillis() + ".png");
        try (OutputStream o = new FileOutputStream(f)) {
            if (!b.compress(Bitmap.CompressFormat.PNG, 100, o)) throw new IOException("compress");
        }
    }

    static List<ImageMatcher.Picture> load(Context c) {
        List<ImageMatcher.Picture> out = new ArrayList<>();
        for (File f : files(c)) {
            Bitmap b = BitmapFactory.decodeFile(f.getPath());
            if (b != null) out.add(picture(b));
        }
        return out;
    }

    static ImageMatcher.Picture picture(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        return new ImageMatcher.Picture(px, w, h);
    }

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "templates");
        d.mkdirs();
        return d;
    }

    private Templates() {}
}
