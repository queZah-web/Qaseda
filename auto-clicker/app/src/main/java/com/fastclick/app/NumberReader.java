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
        Rect b = new Rect(box);
        if (!b.intersect(0, 0, screen.w, screen.h)) return Numbers.NONE;
        int w = b.width(), h = b.height();
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = screen.argb[(b.top + y) * screen.w + b.left + x]; // captured frames are ABGR
                px[y * w + x] = 0xFF000000 | (c & 0xFF00) | ((c & 255) << 16) | ((c >> 16) & 255);
            }
        }
        return read(Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888), way);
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
        try {
            return Numbers.parse(rows(Tasks.await(recognizer.process(InputImage.fromBitmap(page, 0)),
                    5, TimeUnit.SECONDS)));
        } catch (ExecutionException | TimeoutException e) {
            return Numbers.NONE;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Numbers.NONE;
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
