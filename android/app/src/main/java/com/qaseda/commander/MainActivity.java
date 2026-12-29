package com.qaseda.commander;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;

public class MainActivity extends Activity {
    private static final int INK = 0xFF15301B, GREEN = 0xFF4C7A28, RED = 0xFFD92D1C;
    private Store store; private LinearLayout page;

    @Override protected void onCreate(Bundle b) { super.onCreate(b); store = new Store(this); }
    @Override protected void onResume() { super.onResume(); draw(); }

    private void draw() {
        page = new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL); page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL); int d = Ui.dp(this, 18); page.setPadding(d, d, d, d * 2);
        TextView h = Ui.text(this, "قائد الهجوم", 32, INK); h.setTypeface(null, android.graphics.Typeface.BOLD); page.addView(h);
        page.addView(Ui.text(this, "يرى شاشة لعبتك ويهاجم بدلاً منك.", 17, INK));

        head("1. اختر لعبتك");
        String g = store.game(), label = "لم تختر بعد";
        try { if (!g.isEmpty()) label = getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(g, 0)).toString(); } catch (Exception e) { label = "اللعبة المختارة غير مثبتة"; }
        note(label + ". التطبيق لا يرى ولا يضغط خارجها."); act("اختر اللعبة", GREEN, this::pick);

        head("2. فعّل الخدمة");
        boolean on = enabled();
        note(on ? "الخدمة مفعّلة." : "افتح الإعدادات، ثم «قائد الهجوم»، ثم فعّل. إن ظهر «إعداد مقيّد»: افتح معلومات التطبيق، ثم ⋮، ثم «السماح بالإعدادات المقيّدة».");
        act(on ? "إعدادات الخدمة" : "افتح الإعدادات", GREEN, () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        if (!on) act("معلومات التطبيق", GREEN, () -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));

        head("3. عدد جنودك"); note("اكتب 0 للنوع الذي لا تملكه.");
        for (String[] t : Store.TROOPS) {
            LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL);
            r.addView(Ui.text(this, t[1], 17, INK), new LinearLayout.LayoutParams(0, -2, 1));
            EditText e = new EditText(this); e.setInputType(InputType.TYPE_CLASS_NUMBER); e.setText(String.valueOf(store.count(t[0]))); e.setGravity(Gravity.CENTER); e.setContentDescription("عدد " + t[1]); e.setMinHeight(Ui.dp(this, 48)); e.setSelectAllOnFocus(true);
            e.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence s, int a, int b, int c) { } public void onTextChanged(CharSequence s, int a, int b, int c) { }
                public void afterTextChanged(Editable s) { int n = 0; try { n = Integer.parseInt(s.toString()); } catch (NumberFormatException x) { /* فارغ = 0 */ } store.count(t[0], n); }
            });
            r.addView(e, new LinearLayout.LayoutParams(Ui.dp(this, 90), -2)); page.addView(r);
        }

        head("4. علّم التطبيق شكل لعبتك");
        note("افتح شاشة المعركة في لعبتك. ستظهر لوحة عائمة. اضغط ☰ ثم:\n• علّم جندياً: ارسم مربعاً حول كل بطاقة جندي.\n• علّم مبنى: ارسم مربعاً حول كل نوع مبنى.\n• حدد مكان الإنزال: المس الزوايا الأربع حول القاعدة.\nأبقِ الخريطة بنفس التقريب دائماً. ثم اضغط «هاجم».");
        samples("الجنود", true); samples("المباني", false);
        note(store.hasCorners() ? "مكان الإنزال: محدد." : "مكان الإنزال: لم يُحدد بعد.");
        act("افتح لعبتي", RED, () -> { Intent i = store.game().isEmpty() ? null : getPackageManager().getLaunchIntentForPackage(store.game()); if (i != null) startActivity(i); else Toast.makeText(this, "اختر اللعبة أولاً", Toast.LENGTH_SHORT).show(); });
        act("انسَ كل ما تعلمته", 0xFF777D83, () -> new AlertDialog.Builder(this).setMessage("حذف كل الصور والحدود المحفوظة؟").setPositiveButton("احذف", (x, y) -> { store.forget(); draw(); }).setNegativeButton("إلغاء", null).show());

        ScrollView s = new ScrollView(this); s.setFitsSystemWindows(true); s.addView(page); setContentView(s);
    }
    private void head(String t) { TextView v = Ui.text(this, t, 21, INK); v.setTypeface(null, android.graphics.Typeface.BOLD); v.setPadding(0, Ui.dp(this, 22), 0, Ui.dp(this, 4)); page.addView(v); }
    private void note(String t) { TextView v = Ui.text(this, t, 16, 0xFF3C5442); v.setLineSpacing(0, 1.2f); page.addView(v); }
    private void act(String t, int color, Runnable r) { Button b = Ui.button(this, t, color); b.setOnClickListener(v -> r.run()); page.addView(b, new LinearLayout.LayoutParams(-1, -2)); }

    /** الصور المتعلمة. المس صورة لحذفها. */
    private void samples(String title, boolean troop) {
        List<Store.Sample> l = store.samples(troop);
        note(title + ": " + (l.isEmpty() ? "لا شيء بعد." : l.size() + " (المس الصورة لحذفها)"));
        LinearLayout row = null; int i = 0;
        for (Store.Sample s : l) {
            if (i++ % 4 == 0) { row = new LinearLayout(this); page.addView(row); }
            LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setGravity(Gravity.CENTER);
            ImageView v = new ImageView(this); v.setImageBitmap(BitmapFactory.decodeFile(s.file.getPath())); c.addView(v, Ui.dp(this, 56), Ui.dp(this, 56));
            c.addView(Ui.text(this, Store.name(s.type), 13, INK)); c.setPadding(0, 6, Ui.dp(this, 12), 6);
            c.setOnClickListener(x -> new AlertDialog.Builder(this).setMessage("حذف صورة «" + Store.name(s.type) + "»؟").setPositiveButton("احذف", (p, q) -> { s.file.delete(); draw(); }).setNegativeButton("إلغاء", null).show());
            row.addView(c);
        }
    }
    private boolean enabled() { String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES); return s != null && s.contains(getPackageName() + "/"); }
    private void pick() {
        List<ResolveInfo> l = getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        l.removeIf(r -> r.activityInfo.packageName.equals(getPackageName())); l.sort((a, b) -> a.loadLabel(getPackageManager()).toString().compareToIgnoreCase(b.loadLabel(getPackageManager()).toString()));
        CharSequence[] n = l.stream().map(r -> r.loadLabel(getPackageManager())).toArray(CharSequence[]::new);
        new AlertDialog.Builder(this).setTitle("اختر لعبتك").setItems(n, (d, i) -> { store.p.edit().putString("game", l.get(i).activityInfo.packageName).apply(); draw(); }).show();
    }
}
