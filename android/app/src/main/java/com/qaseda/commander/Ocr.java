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
        from = shot.getWidth() > shot.getHeight() ? .62f : .72f; List<Cards.Count> l = counts(shot, from);
        if (l.isEmpty()) l = counts(shot, from = .45f); // بطاقات أعلى من المعتاد
        return l;
    }
    private List<Cards.Count> counts(Bitmap shot, float from) throws Exception {
        int top = Math.round(shot.getHeight() * from), h = shot.getHeight() - top;
        float k = Math.max(1, 1400f / shot.getWidth());
        Bitmap b = Bitmap.createScaledBitmap(Bitmap.createBitmap(shot, 0, top, shot.getWidth(), h), Math.round(shot.getWidth() * k), Math.round(h * k), true);
        List<Cards.Word> w = new ArrayList<>();
        for (Text.TextBlock t : Tasks.await(r.process(InputImage.fromBitmap(b, 0)), 60, TimeUnit.SECONDS).getTextBlocks()) for (Text.Line l : t.getLines()) for (Text.Element e : l.getElements()) {
            Rect q = e.getBoundingBox(); if (q != null) w.add(new Cards.Word(e.getText(), q.left / k, top + q.top / k, q.right / k, top + q.bottom / k));
        }
        List<Cards.Count> out = Cards.counts(w); if (out.isEmpty()) { StringBuilder t = new StringBuilder(); for (Cards.Word x : w) t.append(x.s).append(' '); android.util.Log.i("Qaseda", "no counts in: " + t); }
        return out;
    }
    /** قراءة سريعة أثناء الهجوم، في المكان الذي نجحت فيه القراءة الأولى. */
    List<Cards.Count> again(Bitmap shot) throws Exception { return counts(shot, from); }
    private volatile float from = .62f;
    void close() { r.close(); }
}
