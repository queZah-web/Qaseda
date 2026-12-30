package com.fastclick.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/** Setup and settings screen. */
public class MainActivity extends Activity {
    static final int TEXT = 0xFFF2F5FA, MUTED = 0xFFA9B4C6;
    private Prefs prefs;
    private LinearLayout page, images;
    private TextView status;
    private Button enable, appInfo, panel;
    private EditText rounds, limit;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = new Prefs(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        page.setPadding(dp(16), dp(16), dp(16), dp(24));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        if (Build.VERSION.SDK_INT >= 30) {
            scroll.setOnApplyWindowInsetsListener((v, i) -> {
                android.graphics.Insets b = i.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(b.left, b.top, b.right, b.bottom);
                return i;
            });
        } else {
            scroll.setFitsSystemWindows(true);
        }

        page.addView(text(getString(R.string.app_name), 26, TEXT));

        LinearLayout c = card(null);
        status = text("", 16, TEXT);
        c.addView(status);
        enable = button(c, "تفعيل الخدمة", v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        appInfo = button(c, "الخيار مقفل؟ افتح معلومات التطبيق", v -> startActivity(new Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));
        panel = button(c, "", v -> {
            ClickService.instance.showPanel(!prefs.panelVisible());
            refresh();
        });

        c = card("السرعة العامة");
        c.addView(text("تُستعمل لكل زر لم تحدد له سرعة خاصة.", 14, MUTED));
        // Logarithmic scale: fine control where it matters, at high speeds.
        double span = Math.log((double) Prefs.MAX_INTERVAL / Prefs.MIN_INTERVAL);
        slider(c, 1000, (int) Math.round(1000 - 1000 * Math.log((double) prefs.interval() / Prefs.MIN_INTERVAL) / span),
                v -> prefs.interval(speed(v, span)),
                v -> String.format(Locale.US, "نقرة كل %d مللي ثانية (حوالي %.1f في الثانية)",
                        speed(v, span), 1000.0 / speed(v, span)));

        c = card("الدورات والملفات");
        rounds = number(c, "كم مرة تُعاد الضغطات (0 = بلا توقف)", prefs::rounds);
        limit = number(c, "الحد الأقصى لعدد النقرات كلها (0 = بلا حد)", prefs::limit);
        button(c, "ملفات الضغطات", v -> startActivity(new Intent(this, FilesActivity.class)));
        c = card("التعرف على الصور");
        slider(c, 38, prefs.similarity() - 60, v -> prefs.similarity(v + 60),
                v -> "نسبة التطابق المطلوبة: " + (v + 60) + "%");
        slider(c, 99, prefs.imageWait() / 50 - 1, v -> prefs.imageWait((v + 1) * 50),
                v -> "الانتظار قبل إعادة الضغط على نفس المكان: " + (v + 1) * 50 + " مللي ثانية");
        images = new LinearLayout(this);
        images.setOrientation(LinearLayout.VERTICAL);
        c.addView(images);

        c = card("طريقة الاستخدام");
        c.addView(text("النقاط: اضغط «إضافة» في اللوحة العائمة، اسحب الدائرة إلى المكان المطلوب، ثم «تشغيل».\n\n"
                + "تعديل الزر: اضغط على الدائرة لتغيير مكانها وسرعتها وعدد ضغطاتها والانتظار بعدها.\n\n"
                + "الملفات: اضغط «ملفات» لحفظ الضغطات باسم، أو لاستعمال ملف محفوظ، أو لتحديد عدد الدورات.\n\n"
                + "الصور: اضغط «نقاط» لتتحول إلى «صورة»، ثم افتح الشاشة التي تظهر فيها الصورة واضغط «إضافة» "
                + "وارسم مربعاً حولها. اضغط «تشغيل»، وسيضغط التطبيق عليها كلما ظهرت.\n\n"
                + "للإيقاف: زر «إيقاف» أو زر خفض الصوت.", 14, MUTED));
        setContentView(scroll);
    }

    private static int speed(int v, double span) {
        return (int) Math.round(Prefs.MIN_INTERVAL * Math.exp(span * (1000 - v) / 1000));
    }

    @Override
    protected void onResume() {
        super.onResume();
        ClickService.onConnected = this::refresh;
        rounds.setText(String.valueOf(prefs.rounds())); // the files window can change these
        limit.setText(String.valueOf(prefs.limit()));
        refresh();
    }

    @Override
    protected void onPause() {
        ClickService.onConnected = null;
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) refresh();
    }

    private void refresh() {
        boolean on = ClickService.instance != null;
        status.setText(on ? "الخدمة مفعّلة ✓"
                : "الخطوة الأولى: فعّل «" + getString(R.string.app_name) + "» من إعدادات إمكانية الوصول.");
        enable.setVisibility(on ? View.GONE : View.VISIBLE);
        appInfo.setVisibility(on || Build.VERSION.SDK_INT < 33 ? View.GONE : View.VISIBLE);
        panel.setVisibility(on ? View.VISIBLE : View.GONE);
        panel.setText(prefs.panelVisible() ? "إخفاء اللوحة العائمة" : "إظهار اللوحة العائمة");

        images.removeAllViews();
        List<File> files = Templates.files(this);
        if (files.isEmpty()) images.addView(text("لا توجد صور محفوظة بعد.", 14, MUTED));
        for (File f : files) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(6), 0, dp(6));
            ImageView v = new ImageView(this);
            v.setImageBitmap(BitmapFactory.decodeFile(f.getPath()));
            v.setScaleType(ImageView.ScaleType.FIT_CENTER);
            v.setContentDescription("صورة محفوظة");
            row.addView(v, new LinearLayout.LayoutParams(0, dp(56), 1));
            Button del = new Button(this);
            del.setText("حذف");
            del.setOnClickListener(x -> {
                f.delete();
                refresh();
            });
            row.addView(del);
            images.addView(row);
        }
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private LinearLayout card(String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF1B2333);
        g.setCornerRadius(dp(14));
        c.setBackground(g);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(12);
        page.addView(c, p);
        if (title != null) c.addView(text(title, 18, TEXT));
        return c;
    }

    private EditText number(LinearLayout parent, String label, IntConsumer save) {
        parent.addView(text(label, 14, MUTED));
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setFilters(new InputFilter[] {new InputFilter.LengthFilter(8)});
        e.setTextColor(TEXT);
        e.setSelectAllOnFocus(true);
        e.setContentDescription(label);
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void afterTextChanged(Editable s) {
                save.accept(DialogActivity.value(e, 0));
            }
        });
        parent.addView(e);
        return e;
    }

    private Button button(LinearLayout parent, String label, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setOnClickListener(click);
        parent.addView(b, new LinearLayout.LayoutParams(-1, -2));
        return b;
    }

    private void slider(LinearLayout parent, int max, int value, IntConsumer save, IntFunction<String> label) {
        TextView t = text(label.apply(value), 14, MUTED);
        parent.addView(t);
        SeekBar s = new SeekBar(this);
        s.setMax(max);
        s.setProgress(value);
        s.setPadding(dp(16), dp(10), dp(16), dp(10));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar b, int v, boolean user) {
                t.setText(label.apply(v));
                if (user) save.accept(v);
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        parent.addView(s);
    }
}
