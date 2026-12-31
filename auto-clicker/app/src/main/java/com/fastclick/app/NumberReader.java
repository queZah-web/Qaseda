package com.fastclick.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Reads numbers from parts of the screen, on the phone itself. Not for the main thread. */
final class NumberReader {
    /** How many different ways there are to prepare a picture for reading. */
    static final int WAYS = 3;
    /**
     * Written before the number in every picture. Digits alone are sometimes taken for upside-down text,
     * which turns 6 into 9; a word shows which way is up. It must not end in a letter that resembles a digit.
     */
    private static final String ANCHOR = "Price:";
    private static final ColorMatrixColorFilter INVERTED_GRAY = invertedGray();
    private final TextRecognizer recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);

    /** The number inside the box of a captured frame, or Numbers.NONE. */
    long read(ImageMatcher.Picture screen, Rect box, int way) {
        Bitmap b = part(screen, box);
        return b == null ? Numbers.NONE : read(b, way);
    }

    /** The amount inside the box of a captured frame, or Numbers.NONE. */
    long count(ImageMatcher.Picture screen, Rect box, int way) {
        Bitmap b = part(screen, box);
        return b == null ? Numbers.NONE : Numbers.count(text(b, way));
    }

    private static Bitmap part(ImageMatcher.Picture screen, Rect box) {
        Rect b = new Rect(box);
        if (!b.intersect(0, 0, screen.w, screen.h)) return null;
        int w = b.width(), h = b.height();
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = screen.argb[(b.top + y) * screen.w + b.left + x]; // captured frames are ABGR
                px[y * w + x] = 0xFF000000 | (c & 0xFF00) | ((c & 255) << 16) | ((c >> 16) & 255);
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    /** The number two ways of reading agree on, or Numbers.NONE. */
    long readSurely(Bitmap b) {
        long first = read(b, 0), second = read(b, 1);
        if (first == second) return first;
        long third = read(b, 2);
        return third == first || third == second ? third : Numbers.NONE;
    }

    /** Reads a picture of a number, prepared in one of the WAYS. */
    long read(Bitmap b, int way) {
        return Numbers.parse(text(b, way));
    }

    /** The places of all amounts in a row of troops, from left to right. */
    List<Rect> amounts(Bitmap row) {
        float f = Math.max(1, Math.min(4, Math.min(320f / row.getHeight(), 4000f / row.getWidth())));
        List<Rect> marked = new ArrayList<>(), plain = new ArrayList<>();
        for (boolean invert : new boolean[] {false, true}) {
            Bitmap page = Bitmap.createBitmap(Math.max(32, Math.round(row.getWidth() * f)),
                    Math.max(32, Math.round(row.getHeight() * f)), Bitmap.Config.ARGB_8888);
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            if (invert) p.setColorFilter(INVERTED_GRAY);
            new Canvas(page).drawBitmap(row, null, new Rect(0, 0, page.getWidth(), page.getHeight()), p);
            Text found = recognize(page);
            if (found == null) continue;
            for (Text.TextBlock block : found.getTextBlocks()) {
                for (Text.Line l : block.getLines()) {
                    for (Text.Element e : l.getElements()) {
                        Rect b = e.getBoundingBox();
                        if (b == null || Numbers.count(e.getText()) == Numbers.NONE) continue;
                        int side = Math.round(b.height() * 0.35f), up = Math.round(b.height() * 0.2f);
                        Rect r = new Rect(Math.round((b.left - side) / f), Math.round((b.top - up) / f),
                                Math.round((b.right + side) / f), Math.round((b.bottom + up) / f));
                        if (!r.intersect(0, 0, row.getWidth(), row.getHeight())) continue;
                        List<Rect> to = Numbers.marked(e.getText()) ? marked : plain;
                        if (to.stream().noneMatch(o -> Rect.intersects(o, r))) to.add(r);
                    }
                }
            }
        }
        // Where amounts are written "x30", other numbers are levels or prices.
        List<Rect> out = marked.isEmpty() ? plain : marked;
        out.sort(Comparator.comparingInt(r -> r.left));
        return out;
    }

    /** What is written in a small picture, prepared in one of the WAYS. */
    private String text(Bitmap b, int way) {
        way %= WAYS;
        // Small game text is recognised far better when enlarged.
        float f = Math.max(1, (way == 1 ? 64f : 96f) / b.getHeight());
        int pad = 16, w = Math.round(b.getWidth() * f), h = Math.round(b.getHeight() * f);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextSize(Math.min(h, 160) * 0.62f);
        int x = Math.round(p.measureText(ANCHOR)) + 3 * pad;
        Bitmap page = Bitmap.createBitmap(x + w + pad, h + 2 * pad, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(page);
        c.drawColor(Color.WHITE);
        c.drawText(ANCHOR, pad, pad + h / 2f + p.getTextSize() * 0.36f, p);
        if (way == 2) p.setColorFilter(INVERTED_GRAY);
        c.drawBitmap(b, null, new Rect(x, pad, x + w, pad + h), p);
        Text found = recognize(page);
        return found == null ? "" : rows(found).replace(ANCHOR, "");
    }

    /** The first time takes much longer than later ones, so this is patient. */
    private Text recognize(Bitmap page) {
        try {
            return Tasks.await(recognizer.process(InputImage.fromBitmap(page, 0)), 30, TimeUnit.SECONDS);
        } catch (ExecutionException | TimeoutException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /** The upright text, with pieces that are side by side joined into one line. */
    private static String rows(Text text) {
        List<Text.Line> lines = new ArrayList<>();
        for (Text.TextBlock block : text.getTextBlocks()) {
            for (Text.Line l : block.getLines()) {
                if (l.getBoundingBox() != null && Math.abs(l.getAngle()) < 45) lines.add(l);
            }
        }
        lines.sort(Comparator.comparingInt(l -> l.getBoundingBox().left));
        StringBuilder out = new StringBuilder();
        while (!lines.isEmpty()) {
            Rect first = lines.get(0).getBoundingBox();
            for (Iterator<Text.Line> i = lines.iterator(); i.hasNext(); ) {
                Text.Line l = i.next();
                if (Math.abs(l.getBoundingBox().centerY() - first.centerY()) > first.height() / 2) continue;
                out.append(l.getText()).append(' ');
                i.remove();
            }
            out.append('\n');
        }
        return out.toString();
    }

    private static ColorMatrixColorFilter invertedGray() {
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(0);
        m.postConcat(new ColorMatrix(new float[] {
                -1, 0, 0, 0, 255, 0, -1, 0, 0, 255, 0, 0, -1, 0, 255, 0, 0, 0, 1, 0}));
        return new ColorMatrixColorFilter(m);
    }

    void close() {
        recognizer.close();
    }
}
