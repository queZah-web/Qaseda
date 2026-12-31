package com.fastclick.app;

import android.app.Activity;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The current plan's name, and how often it runs. */
final class PlanHead extends LinearLayout {
    private final Ui ui;
    private final Prefs prefs;
    private final EditText name, rounds;

    PlanHead(Activity a) {
        super(a);
        ui = new Ui(a);
        prefs = new Prefs(a);
        setOrientation(VERTICAL);
        setLayoutDirection(LAYOUT_DIRECTION_RTL);
        addView(ui.label("اسم الخطة"));
        name = ui.field("");
        name.setInputType(InputType.TYPE_CLASS_TEXT);
        name.setTypeface(ui.face(Ui.REGULAR));
        name.setTextSize(18);
        name.setSelectAllOnFocus(false);
        name.setFilters(new InputFilter[] {new InputFilter.LengthFilter(40)});
        name.setHint("اكتب اسماً");
        name.setContentDescription("اسم الخطة");
        name.setTextAlignment(TEXT_ALIGNMENT_VIEW_START);
        name.setImeOptions(EditorInfo.IME_ACTION_DONE);
        name.setOnFocusChangeListener((v, on) -> {
            if (!on) store();
        });
        addView(name, Ui.wide(ui.dp(8)));

        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        rounds = ui.number(new LinearLayout(a), "عدد الدورات", null, "", prefs::rounds);
        ((LinearLayout) rounds.getParent()).removeView(rounds);
        rounds.setPadding(0, 0, 0, 0);
        r.addView(step("+", 1), new LayoutParams(ui.dp(44), ui.dp(48)));
        r.addView(rounds, new LayoutParams(ui.dp(72), ui.dp(48)));
        r.addView(step("−", -1), new LayoutParams(ui.dp(44), ui.dp(48)));
        ui.row(this, "عدد الدورات", "0 = بلا توقف", r, -2);
    }

    private TextView step(String sign, int by) {
        TextView t = ui.quiet(sign, v -> rounds.setText(String.valueOf(Math.max(0, prefs.rounds() + by))));
        t.setTextSize(22);
        t.setTextColor(Ui.ALABASTER);
        t.setPadding(0, 0, 0, 0);
        t.setContentDescription(by > 0 ? "زيادة الدورات" : "تقليل الدورات");
        return t;
    }

    /** Shows what is stored now; other windows may have changed it. */
    void refresh() {
        name.setText(prefs.profile());
        rounds.setText(String.valueOf(prefs.rounds()));
    }

    /** Keeps the name that was typed. Call before the window goes away, too. */
    void store() {
        String n = name.getText().toString().trim();
        if (n.isEmpty() || n.equals(prefs.profile())) return;
        Profiles.rename(getContext(), n);
        if (!prefs.profile().equals(n)) name.setText(prefs.profile());
    }
}
