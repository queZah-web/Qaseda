package com.qaseda.aimline;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.IOException;
import java.io.OutputStream;

/** A picture of what the app last saw, marked with what it made of it, for working out what went wrong. */
final class Report {
    private Report() {
    }

    static Bitmap draw(int[] px, int w, int h, Model m, String message) {
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, w, 0, 0, w, h);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(h / 300f);
        p.setColor(0xFFFF00FF);
        c.drawRect(m.left() * w, m.top() * h, m.right() * w, m.bottom() * h, p);
        Layout l = m.players(px, w, h);
        Detector d = m.detect(px, w, h, l.turn != Layout.UNKNOWN);
        boolean[] stripes = d.stripes();
        for (int i = 0; i < d.balls.size(); i++) {
            Detector.Ball b = d.balls.get(i);
            p.setColor(i == 0 && d.cueFound ? 0xFFFFFFFF : b.black ? 0xFFFF0000 : stripes[i] ? 0xFF00FFFF : 0xFFFFFF00);
            c.drawCircle((float) b.x, (float) b.y, (float) d.radius * 1.3f, p);
        }
        if (d.aim != null) {
            p.setColor(0xFF00FF00);
            float x = (float) d.balls.get(0).x, y = (float) d.balls.get(0).y;
            c.drawLine(x, y, x + (float) d.aim[0] * h / 3, y + (float) d.aim[1] * h / 3, p);
        }
        p.setColor(0xFFFF8800);
        int marks = m.spinMode == AutoPlayer.SPIN_OFF ? Model.POWER_FULL : Model.SPIN_CLOSE;
        for (int i = Model.POWER_ZERO; i <= marks; i++) c.drawCircle(m.x[i] * w, m.y[i] * h, h / 50f, p);
        p.setStyle(Paint.Style.FILL);
        p.setTextSize(h / 30f);
        String text = message.replace('\n', ' ') + " | " + w + "x" + h + " balls " + d.balls.size() + " cue " + d.cueFound + " aim " + (d.aim != null)
                + " turn " + l.turn + " group " + l.group + " taught " + m.taught + " fitted " + m.fitted + " spin " + m.spinMode;
        p.setColor(0xFF000000);
        c.drawRect(0, h - h / 20f, w, h, p);
        p.setColor(0xFFFFFFFF);
        p.setTextSize(Math.min(p.getTextSize(), p.getTextSize() * (w - h / 25f) / p.measureText(text)));
        c.drawText(text, h / 50f, h - h / 60f, p);
        return out;
    }

    /** Puts the picture in the gallery; Android 10 or later. */
    static boolean save(Context context, Bitmap picture) {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Images.Media.DISPLAY_NAME, "AimLine-" + System.currentTimeMillis() + ".png");
        v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
        v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/AimLine");
        ContentResolver r = context.getContentResolver();
        Uri uri = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) return false;
        try (OutputStream out = r.openOutputStream(uri)) {
            return out != null && picture.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (IOException e) {
            r.delete(uri, null, null);
            return false;
        }
    }
}
