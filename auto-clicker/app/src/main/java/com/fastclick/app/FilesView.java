package com.fastclick.app;

import android.app.Activity;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.List;

/** Rounds, saving under a name, and the saved files. Shared by the app and the floating window. */
final class FilesView extends LinearLayout {
    private final Ui ui;
    private final Prefs prefs;
    private final Runnable opened;
    private final EditText rounds, limit, name;
    private final TextView save;
    private final LinearLayout list;

    /** opened runs after a saved file has been put to use. */
    FilesView(Activity a, Runnable opened) {
        super(a);
        ui = new Ui(a);
        prefs = new Prefs(a);
        this.opened = opened;
        setOrientation(VERTICAL);
        setLayoutDirection(LAYOUT_DIRECTION_RTL);

        rounds = ui.number(this, "عدد الدورات", "كم مرة تُعاد الخطة. 0 = بلا توقف", "", prefs::rounds);
        addView(ui.divider());
        limit = ui.number(this, "الحد الأقصى", "مجموع الضغطات كلها. 0 = بلا حد", "", prefs::limit);

        addView(ui.label("حفظ الخطة الحالية"), Ui.wide(ui.dp(28)));
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        name = ui.field("");
        name.setInputType(InputType.TYPE_CLASS_TEXT);
        name.setTypeface(ui.face(Ui.REGULAR));
        name.setFilters(new InputFilter[] {new InputFilter.LengthFilter(40)});
        name.setHint("اسم الملف");
        name.setContentDescription("اسم الملف");
        name.setTextAlignment(TEXT_ALIGNMENT_VIEW_START);
        r.addView(name, new LayoutParams(0, -2, 1));
        save = ui.primary("حفظ", null);
        save.setMinHeight(ui.dp(48));
        save.setOnClickListener(v -> save());
        LayoutParams p = new LayoutParams(ui.dp(112), -2);
        p.setMarginStart(ui.dp(12));
        r.addView(save, p);
        addView(r, Ui.wide(ui.dp(12)));

        list = ui.column();
        addView(list, Ui.wide(ui.dp(28)));
    }

    /** Shows what is stored now; other windows may have changed it. */
    void refresh() {
        rounds.setText(String.valueOf(prefs.rounds()));
        limit.setText(String.valueOf(prefs.limit()));
        name.setText(prefs.profile());
        showList();
    }

    private void showList() {
        list.removeAllViews();
        List<Profiles.Profile> all = Profiles.all(getContext());
        list.addView(ui.label("الملفات المحفوظة"));
        if (all.isEmpty()) {
            list.addView(ui.text("لا توجد ملفات بعد. جهّز خطتك ثم احفظها هنا باسم.",
                    14, Ui.REGULAR, Ui.PEWTER), Ui.wide(ui.dp(12)));
        }
        for (int i = 0; i < all.size(); i++) {
            Profiles.Profile p = all.get(i);
            if (i > 0) list.addView(ui.divider());
            LinearLayout actions = new LinearLayout(getContext());
            TextView use = ui.secondary("استعمال", null);
            use.setOnClickListener(v -> {
                if (!Profiles.unsaved(getContext())) {
                    use(p);
                    return;
                }
                if (use.getTag() == null) toast("خطتك الحالية فيها تغييرات لم تُحفظ في ملف. اضغط مرة ثانية لاستبدالها");
                ui.confirmOnButton(use, "استبدال؟", () -> use(p));
            });
            TextView delete = ui.quiet("حذف", null);
            delete.setOnClickListener(v -> ui.confirmOnButton(delete, "تأكيد؟", () -> {
                p.file.delete();
                showList();
            }));
            actions.addView(use);
            actions.addView(delete);
            LinearLayout row = ui.row(list, p.name, describe(p.steps(), p.rounds()), actions, -2);
            if (p.name.equals(prefs.profile())) {
                ((TextView) ((LinearLayout) row.getChildAt(0)).getChildAt(0)).setTextColor(Ui.CHAMPAGNE);
            }
        }
    }

    static String describe(int steps, int rounds) {
        return "الخطوات " + steps + " · الدورات " + (rounds == 0 ? "بلا توقف" : rounds);
    }

    private void use(Profiles.Profile p) {
        Profiles.use(getContext(), p);
        if (ClickService.instance != null) ClickService.instance.reload();
        toast("تم فتح «" + p.name + "». اضغط تشغيل");
        refresh();
        opened.run();
    }

    private void save() {
        String n = name.getText().toString().trim();
        if (n.isEmpty()) {
            toast("اكتب اسم الملف أولاً");
        } else if (prefs.steps().isEmpty()) {
            toast("الخطة فارغة. أضف خطوة من اللوحة العائمة أولاً");
        } else if (Profiles.named(getContext(), n) == null) {
            write(n);
        } else {
            if (save.getTag() == null) toast("يوجد ملف باسم «" + n + "». اضغط مرة ثانية لاستبداله");
            ui.confirmOnButton(save, "استبدال؟", () -> write(n));
        }
    }

    private void write(String n) {
        try {
            Profiles.save(getContext(), n);
            toast("تم حفظ «" + n + "»");
            showList();
        } catch (IOException e) {
            toast("تعذر حفظ الملف");
        }
    }

    private void toast(String s) {
        Toast.makeText(getContext(), s, Toast.LENGTH_SHORT).show();
    }
}
