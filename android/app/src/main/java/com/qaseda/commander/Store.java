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

/** ما تعلمه التطبيق: اللعبة المختارة، عينات الصور، وهدف الهجوم. */
final class Store {
    static final String[][] TROOPS = {{"warrior", "Barbarian"}, {"archer", "Archer"}, {"giant", "Giant"}, {"goblin", "Goblin"}, {"bomber", "Wall Breaker"}, {"balloon", "Balloon"}, {"wizard", "Wizard"}, {"dragon", "Dragon"}, {"skip", "تجاهل (سبيل أو بطل)"}};
    static final String[][] BUILDINGS = {{"castle", "القلعة"}, {"cannon", "دفاع: مدفع"}, {"tower", "دفاع: برج"}, {"mortar", "دفاع: هاون"}, {"airdef", "دفاع: مضاد جوي"}, {"store", "ذهب"}, {"elixir", "إكسير"}, {"dark", "دارك إكسير"}, {"house", "مبنى عادي"}};
    static final class Sample { File file; String type; int shortSide; }

    final SharedPreferences p; private final File dir;
    Store(Context c) { p = c.getSharedPreferences("qaseda", Context.MODE_PRIVATE); dir = new File(c.getFilesDir(), "samples"); dir.mkdirs(); }

    static int size(String t) { return t.equals("castle") ? 4 : t.equals("store") || t.equals("elixir") ? 3 : 2; }
    static String name(String type) {
        for (String[][] g : new String[][][]{TROOPS, BUILDINGS}) for (String[] t : g) if (t[0].equals(type)) return t[1];
        return type;
    }
    String game() { return p.getString("game", ""); }
    boolean loot() { return p.getBoolean("loot", false); }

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

    void forget() { File[] fs = dir.listFiles(); if (fs != null) for (File f : fs) f.delete(); }
}
