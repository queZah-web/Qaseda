package com.fastclick.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The steps in order, and the loading screens that pause them. Shared by the app and the floating window. */
final class PlanView extends LinearLayout {
    /** By step type. */
    static final String[] NAMES = {"زر", "صورة", "بحث عن أرقام", "انتظار Loading"};
    static final int[] ICONS = {R.drawable.ic_point, R.drawable.ic_image, R.drawable.ic_number, R.drawable.ic_loading};

    private final Ui ui;
    private final Prefs prefs;

    PlanView(Activity a) {
        super(a);
        ui = new Ui(a);
        prefs = new Prefs(a);
        setOrientation(VERTICAL);
        setLayoutDirection(LAYOUT_DIRECTION_RTL);
    }

    /** Shows what is stored now; other windows may have changed it. */
    void refresh() {
        removeAllViews();
        boolean any = prefs.mode() == Prefs.ANY_IMAGE;
        TextView way = ui.secondary(any ? "أي صورة" : "بالترتيب", v -> {
            prefs.mode(any ? Prefs.PLAN : Prefs.ANY_IMAGE);
            changed();
        });
        ui.row(this, "طريقة العمل", any ? "يضغط أي صورة محفوظة فور ظهورها" : "خطوة بعد خطوة", way, ui.dp(112));
        List<Step> steps = prefs.steps();
        if (!any) {
            if (steps.isEmpty()) {
                addView(ui.text("الخطة فارغة. اضغط «إضافة» في اللوحة العائمة، وأضف الخطوات بالترتيب.",
                        14, Ui.REGULAR, Ui.PEWTER), Ui.wide(ui.dp(8)));
            }
            for (int i = 0; i < steps.size(); i++) {
                addView(ui.divider());
                addView(step(steps, i));
            }
        }
        List<File> loading = Templates.files(getContext(), Templates.LOADING);
        if (loading.isEmpty()) return;
        addView(ui.label("يتوقف كلما ظهرت، ثم يكمل"), Ui.wide(ui.dp(24)));
        for (File f : loading) {
            LinearLayout r = new LinearLayout(getContext());
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, ui.dp(8), 0, ui.dp(8));
            r.addView(picture(ui, f), new LayoutParams(ui.dp(96), ui.dp(48)));
            TextView t = ui.text("Loading", 15, Ui.REGULAR, Ui.ALABASTER);
            t.setPadding(ui.dp(12), 0, ui.dp(12), 0);
            r.addView(t, new LayoutParams(0, -2, 1));
            TextView delete = ui.quiet("حذف", null);
            delete.setOnClickListener(v -> ui.confirmOnButton(delete, "تأكيد؟", () -> {
                f.delete();
                refresh();
            }));
            r.addView(delete);
            addView(r);
        }
    }

    private View step(List<Step> steps, int i) {
        Step s = steps.get(i);
        LinearLayout r = new LinearLayout(getContext());
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(ui.dp(64));
        TextView n = ui.text(String.valueOf(i + 1), 20, Ui.LIGHT, Ui.PEWTER);
        r.addView(n, new LayoutParams(ui.dp(28), -2));
        if (s.type == Step.IMAGE) {
            r.addView(picture(ui, Templates.file(getContext(), Templates.STEPS, s.image)),
                    new LayoutParams(ui.dp(48), ui.dp(40)));
        } else {
            ImageView icon = new ImageView(getContext());
            icon.setImageResource(ICONS[s.type]);
            icon.setColorFilter(Ui.ALABASTER);
            icon.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8));
            r.addView(icon, new LayoutParams(ui.dp(48), ui.dp(40)));
        }
        LinearLayout words = ui.column();
        words.setPadding(ui.dp(12), ui.dp(10), ui.dp(8), ui.dp(10));
        words.addView(ui.text(NAMES[s.type], 15, Ui.REGULAR, Ui.ALABASTER));
        words.addView(ui.text(note(s), 12, Ui.REGULAR, Ui.PEWTER));
        r.addView(words, new LayoutParams(0, -2, 1));
        r.addView(move(R.drawable.ic_less, "تقديم", steps, i, i - 1));
        r.addView(move(R.drawable.ic_more, "تأخير", steps, i, i + 1));
        r.setOnClickListener(v -> getContext().startActivity(
                new Intent(getContext(), StepActivity.class).putExtra(StepActivity.INDEX, i)));
        Ui.detent(r);
        return r;
    }

    private View move(int icon, String label, List<Step> steps, int from, int to) {
        ImageView b = new ImageView(getContext());
        boolean possible = to >= 0 && to < steps.size();
        b.setImageResource(icon);
        b.setColorFilter(possible ? Ui.ALABASTER : Ui.TRACK);
        b.setPadding(ui.dp(8), ui.dp(12), ui.dp(8), ui.dp(12));
        b.setContentDescription(label + " الخطوة " + (from + 1));
        b.setLayoutParams(new LayoutParams(ui.dp(40), ui.dp(48)));
        b.setOnClickListener(v -> {
            if (!possible) return;
            List<Step> now = new ArrayList<>(steps);
            Collections.swap(now, from, to);
            prefs.steps(now);
            changed();
        });
        return b;
    }

    private void changed() {
        if (ClickService.instance != null) ClickService.instance.reload();
        refresh();
    }

    private String note(Step s) {
        StringBuilder b = new StringBuilder();
        if (s.type == Step.TAP) b.append(s.count == 1 ? "ضغطة واحدة" : "الضغطات " + s.count);
        if (s.type == Step.IMAGE) b.append(s.count == 1 ? "ينتظرها ثم يضغطها" : "ينتظرها ثم يضغطها " + s.count);
        if (s.type == Step.LOADING) b.append("حتى تظهر وتنتهي");
        if (s.type == Step.NUMBERS) {
            for (Rule r : prefs.rules()) b.append(b.length() == 0 ? "" : " · ").append(Numbers.show(r.min));
            b.append(" فأكثر");
        }
        if (s.wait > 0) b.append(" · ثم انتظار ").append(seconds(s.wait));
        return b.toString();
    }

    private static String seconds(int ms) {
        return ms % 1000 == 0 ? ms / 1000 + " ث" : ms / 1000.0 + " ث";
    }

    static ImageView picture(Ui ui, File f) {
        ImageView v = new ImageView(ui.c);
        v.setImageBitmap(BitmapFactory.decodeFile(f.getPath()));
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setPadding(ui.dp(5), ui.dp(5), ui.dp(5), ui.dp(5));
        v.setBackground(ui.surface(Ui.WELL, 10));
        return v;
    }
}
