package com.qaseda.commander;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** ما تعلمه التطبيق: اللعبة المختارة، عينات الصور، حدود الإنزال، وعدد الجنود. */
final class Store {
    static final String[][] TROOPS = {{"giant", "عملاق / دبابة"}, {"bomber", "مفجّر أسوار"}, {"warrior", "محارب قريب"}, {"archer", "رامي بعيد"}, {"balloon", "منطاد"}, {"dragon", "تنين / طائر قوي"}};
    static final String[][] BUILDINGS = {{"castle", "القلعة"}, {"cannon", "مدفع"}, {"tower", "برج سهام"}, {"mortar", "هاون"}, {"airdef", "مضاد جوي"}, {"store", "مخزن"}, {"house", "بيت"}};
    static final class Sample { File file; String type; int shortSide; }

    final SharedPreferences p; private final File dir;
    Store(Context c) { p = c.getSharedPreferences("qaseda", Context.MODE_PRIVATE); dir = new File(c.getFilesDir(), "samples"); dir.mkdirs(); }

    static String name(String type) {
        for (String[][] g : new String[][][]{TROOPS, BUILDINGS}) for (String[] t : g) if (t[0].equals(type)) return t[1];
        return type;
    }
    String game() { return p.getString("game", ""); }
    int count(String t) { return p.getInt("n-" + t, 10); }
    void count(String t, int n) { p.edit().putInt("n-" + t, Math.max(0, Math.min(200, n))).apply(); }

    /** اسم الملف: النوع_الضلع القصير_الوقت.png */
    void add(boolean troop, String type, int shortSide, Bitmap b) throws IOException {
        try (FileOutputStream o = new FileOutputStream(new File(dir, (troop ? "t" : "b") + "_" + type + "_" + shortSide + "_" + System.currentTimeMillis() + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }
    List<Sample> samples(boolean troop) {
        List<Sample> l = new ArrayList<>(); File[] fs = dir.listFiles();
        if (fs != null) for (File f : fs) {
            String[] k = f.getName().split("_");
            if (k.length != 4 || !k[0].equals(troop ? "t" : "b")) continue;
            Sample s = new Sample(); s.file = f; s.type = k[1]; s.shortSide = Integer.parseInt(k[2]); l.add(s);
        }
        return l;
    }
    static Vision.Img image(Bitmap b) { int[] px = new int[b.getWidth() * b.getHeight()]; b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight()); return new Vision.Img(b.getWidth(), b.getHeight(), px); }
    static Vision.Img load(Sample s) { Bitmap b = BitmapFactory.decodeFile(s.file.getPath()); return b == null ? null : Vision.shrink(image(b), s.shortSide / (float) Vision.SHORT); }

    /** الحدود محفوظة كنسبة من الشاشة، ولكل اتجاه (طولي/عرضي) حدوده. */
    void corners(float[] c, int w, int h) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 8; i++) s.append(i == 0 ? "" : ",").append(c[i] / (i % 2 == 0 ? w : h));
        p.edit().putString(w > h ? "land" : "port", s.toString()).apply();
    }
    float[] corners(int w, int h) {
        String s = p.getString(w > h ? "land" : "port", null);
        if (s == null) return null;
        String[] k = s.split(","); float[] c = new float[8];
        for (int i = 0; i < 8; i++) c[i] = Float.parseFloat(k[i]) * (i % 2 == 0 ? w : h);
        return c;
    }
    boolean hasCorners() { return p.contains("land") || p.contains("port"); }
    void forget() { File[] fs = dir.listFiles(); if (fs != null) for (File f : fs) f.delete(); p.edit().remove("land").remove("port").apply(); }
}
