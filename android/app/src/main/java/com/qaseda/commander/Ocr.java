package com.qaseda.commander;

import android.graphics.Bitmap;
import android.graphics.Rect;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** قراءة أعداد الجنود. النموذج داخل التطبيق ويعمل بلا إنترنت. */
final class Ocr {
    private final TextRecognizer r = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);

    /** الأعداد في أسفل الشاشة، بإحداثيات الشاشة. لا يُستدعى من خيط الواجهة. */
    List<Cards.Count> counts(Bitmap shot) throws Exception {
        int top = Math.round(shot.getHeight() * (shot.getWidth() > shot.getHeight() ? .7f : .75f)), h = shot.getHeight() - top;
        float k = Math.max(1, 1400f / shot.getWidth());
        Bitmap b = Bitmap.createScaledBitmap(Bitmap.createBitmap(shot, 0, top, shot.getWidth(), h), Math.round(shot.getWidth() * k), Math.round(h * k), true);
        List<Cards.Word> w = new ArrayList<>();
        for (Text.TextBlock t : Tasks.await(r.process(InputImage.fromBitmap(b, 0)), 60, TimeUnit.SECONDS).getTextBlocks()) for (Text.Line l : t.getLines()) for (Text.Element e : l.getElements()) {
            Rect q = e.getBoundingBox(); if (q != null) w.add(new Cards.Word(e.getText(), q.left / k, top + q.top / k, q.right / k, top + q.bottom / k));
        }
        return Cards.counts(w);
    }
    void close() { r.close(); }
}
