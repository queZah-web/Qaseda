package com.fastclick.app;

import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/** Settings of the floating panel, opened over the current app. */
public class PanelActivity extends DialogActivity {
    private static final int[] ICONS = {R.drawable.ic_play, R.drawable.ic_add, R.drawable.ic_plan};
    private static final String[] NAMES = {"تشغيل", "إضافة", "الخطة"};
    private Prefs prefs;
    private FrameLayout preview;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = new Prefs(this);
        build();
    }

    private void build() {
        page.removeAllViews();
        title("إعدادات اللوحة");
        preview = new FrameLayout(this);
        // From dark to light, to judge how see-through the panel is.
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[] {0xFF2B3A33, 0xFFA9B5AC});
        g.setCornerRadius(ui.dp(16));
        preview.setBackground(g);
        page.addView(preview, new LinearLayout.LayoutParams(-1, ui.dp(104)));
        ((LinearLayout.LayoutParams) preview.getLayoutParams()).topMargin = ui.dp(16);

        percent("وضوح اللوحة", "الأقل أكثر شفافية", 20, 100, prefs::opacity, prefs::opacity);
        percent("وضوحها أثناء التشغيل", "حتى لا تغطي على اللعبة", 20, 100, prefs::runOpacity, prefs::runOpacity);
        percent("حجم اللوحة", null, 70, 130, prefs::panelScale, prefs::panelScale);
        page.addView(new View(this), new LinearLayout.LayoutParams(-1, ui.dp(12)));
        toggle("أسماء الأزرار", "بدونها تصير اللوحة أصغر", prefs::labels, prefs::labels);
        choice("الاتجاه", "تلقائي: أفقي في الأعلى والأسفل، وعمودي في الجانبين",
                new String[] {"تلقائي", "عمودي", "أفقي"}, prefs::direction, prefs::direction);
        toggle("تلتصق بالحافة", "ترتب نفسها عندما تتركها", prefs::snap, prefs::snap);
        choice("شكل التصغير", "الخط الرفيع: المسه لتعود اللوحة",
                new String[] {"زر", "خط"}, () -> prefs.line() ? 1 : 0, v -> prefs.line(v == 1));
        choice("تفاصيل التشغيل", "الضغطات والدورة والخطوة والوقت",
                new String[] {"بدون", "الدورة", "كاملة"}, prefs::details, prefs::details);
        toggle("اهتزاز عند الانتهاء", null, prefs::buzz, prefs::buzz);

        page.addView(ui.label("دوائر الأزرار"), Ui.wide(ui.dp(24)));
        percent("وضوح الدوائر", null, 30, 100, prefs::circleOpacity, prefs::circleOpacity);
        percent("حجم الدوائر", null, 60, 130, prefs::circleScale, prefs::circleScale);

        page.addView(ui.primary("تم", v -> finish()), Ui.wide(ui.dp(20)));
        LinearLayout r = new LinearLayout(this);
        TextView reset = ui.quiet("الوضع الأصلي", null);
        reset.setOnClickListener(v -> ui.confirmOnButton(reset, "تأكيد؟", () -> {
            prefs.resetPanel();
            build();
        }));
        r.addView(reset, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(ui.quiet("إعدادات التطبيق", v -> {
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
        }), new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(r, Ui.wide(ui.dp(8)));
        show();
    }

    private void percent(String title, String note, int min, int max, IntSupplier get, IntConsumer set) {
        ui.slider(page, title, note, (max - min) / 5, (get.getAsInt() - min) / 5, v -> {
            set.accept(min + v * 5);
            show();
        }, v -> min + v * 5 + "%");
    }

    private void toggle(String title, String note, BooleanSupplier get, Consumer<Boolean> set) {
        choice(title, note, new String[] {"متوقف", "مفعّل"}, () -> get.getAsBoolean() ? 1 : 0, v -> set.accept(v == 1));
    }

    /** A button that steps through the possible values. */
    private void choice(String title, String note, String[] names, IntSupplier get, IntConsumer set) {
        TextView b = ui.secondary(names[get.getAsInt()], null);
        b.setOnClickListener(v -> {
            set.accept((get.getAsInt() + 1) % names.length);
            b.setText(names[get.getAsInt()]);
            show();
        });
        ui.row(page, title, note, b, ui.dp(104));
        b.setContentDescription(null);
    }

    private void show() {
        preview.removeAllViews();
        PanelStyle style = new PanelStyle(ui, prefs);
        LinearLayout p = new LinearLayout(this);
        p.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        p.setBackground(style.glass());
        p.setPadding(style.px(8), 0, style.px(8), 0);
        for (int i = 0; i < ICONS.length; i++) {
            LinearLayout b = style.button(ICONS[i], NAMES[i]);
            if (i == 0) ((ImageView) b.getChildAt(0)).setColorFilter(Ui.CHAMPAGNE);
            p.addView(b, new LinearLayout.LayoutParams(style.cellWidth(), style.cellHeight()));
        }
        p.setAlpha(prefs.opacity() / 100f);
        preview.addView(p, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
    }

    @Override
    protected void onPause() {
        if (ClickService.instance != null) ClickService.instance.restyle();
        super.onPause();
    }
}
