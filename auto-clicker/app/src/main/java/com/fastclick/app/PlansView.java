package com.fastclick.app;

import android.app.Activity;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;

/** All plans: one touch runs or opens any of them. Shared by the app and the floating window. */
final class PlansView extends LinearLayout {
    private final Ui ui;
    private final Prefs prefs;
    private final Runnable opened, run;

    /** opened runs after another plan became the current one; run, when it should also start. */
    PlansView(Activity a, Runnable opened, Runnable run) {
        super(a);
        ui = new Ui(a);
        prefs = new Prefs(a);
        this.opened = opened;
        this.run = run;
        setOrientation(VERTICAL);
        setLayoutDirection(LAYOUT_DIRECTION_RTL);
    }

    /** Shows what is stored now; other windows may have changed it. */
    void refresh() {
        Profiles.sync(getContext());
        removeAllViews();
        List<Profiles.Profile> all = Profiles.all(getContext());
        if (all.isEmpty()) {
            addView(ui.text("لا توجد خطط بعد. اضغط «خطة جديدة» وأضف خطواتها.", 14, Ui.REGULAR, Ui.PEWTER));
        }
        for (int i = 0; i < all.size(); i++) {
            Profiles.Profile p = all.get(i);
            boolean current = p.name.equals(prefs.profile());
            if (i > 0) addView(ui.divider());
            LinearLayout actions = new LinearLayout(getContext());
            actions.setGravity(Gravity.CENTER_VERTICAL);
            TextView delete = ui.quiet("حذف", null);
            delete.setPadding(ui.dp(10), 0, ui.dp(10), 0);
            delete.setOnClickListener(v -> ui.confirmOnButton(delete, "تأكيد؟", () -> {
                Profiles.delete(getContext(), p);
                if (current && ClickService.instance != null) ClickService.instance.reload();
                refresh();
            }));
            actions.addView(delete);
            ImageView play = new ImageView(getContext());
            play.setImageResource(R.drawable.ic_play);
            play.setColorFilter(Ui.CHAMPAGNE);
            play.setBackground(ui.surface(0xFF17191E, 24));
            play.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12));
            play.setContentDescription("تشغيل " + p.name);
            play.setOnClickListener(v -> {
                use(p);
                run.run();
            });
            Ui.detent(play);
            actions.addView(play, new LayoutParams(ui.dp(48), ui.dp(48)));
            LinearLayout row = ui.row(this, p.name, (current ? "الحالية · " : "") + describe(p.steps(), p.rounds()), actions, -2);
            if (current) ((TextView) ((LinearLayout) row.getChildAt(0)).getChildAt(0)).setTextColor(Ui.CHAMPAGNE);
            row.setContentDescription("فتح " + p.name);
            row.setOnClickListener(v -> {
                use(p);
                opened.run();
            });
        }
        addView(ui.primary("خطة جديدة", v -> {
            Profiles.create(getContext());
            if (ClickService.instance != null) ClickService.instance.reload();
            opened.run();
        }), Ui.wide(ui.dp(20)));
    }

    static String describe(int steps, int rounds) {
        return "الخطوات " + steps + " · الدورات " + (rounds == 0 ? "بلا توقف" : rounds);
    }

    private void use(Profiles.Profile p) {
        if (!p.name.equals(prefs.profile())) Profiles.use(getContext(), p);
        if (ClickService.instance != null) ClickService.instance.reload();
    }
}
