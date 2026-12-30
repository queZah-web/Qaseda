package com.fastclick.app;

import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.io.IOException;
import java.util.List;

/** Saves the current clicks under a name, and loads or deletes saved ones. */
public class FilesActivity extends DialogActivity {
    private Prefs prefs;
    private EditText name, rounds;
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = new Prefs(this);
        text(page, "ملفات الضغطات", 20, MainActivity.TEXT);
        rounds = number(row(), "عدد الدورات (0 = بلا توقف)", "" + prefs.rounds());
        text(page, "اسم الملف", 14, MainActivity.MUTED);
        name = new EditText(this);
        name.setInputType(InputType.TYPE_CLASS_TEXT);
        name.setFilters(new InputFilter[] {new InputFilter.LengthFilter(40)});
        name.setText(prefs.profile());
        name.setHint("مثال: لعبتي");
        name.setTextAlignment(android.view.View.TEXT_ALIGNMENT_VIEW_START);
        name.setContentDescription("اسم الملف");
        page.addView(name, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout r = row();
        button(r, "حفظ الضغطات الحالية", v -> save());
        button(r, "إغلاق", v -> finish());
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        page.addView(list);
        showList();
    }

    @Override
    protected void onPause() {
        // The number of rounds applies even when nothing is saved to a file.
        if (rounds != null) prefs.rounds(value(rounds, 0));
        super.onPause();
    }

    private void showList() {
        list.removeAllViews();
        List<Profiles.Profile> all = Profiles.all(this);
        text(list, all.isEmpty() ? "لا توجد ملفات محفوظة بعد." : "الملفات المحفوظة", 14, MainActivity.MUTED);
        for (Profiles.Profile p : all) {
            text(list, p.name, 17, MainActivity.TEXT).setTextAlignment(android.view.View.TEXT_ALIGNMENT_VIEW_START);
            text(list, "الأزرار: " + p.buttons() + "، الدورات: " + (p.rounds() == 0 ? "بلا توقف" : p.rounds()),
                    13, MainActivity.MUTED);
            LinearLayout r = new LinearLayout(this);
            list.addView(r, new LinearLayout.LayoutParams(-1, -2));
            button(r, "استعمال", v -> {
                Profiles.use(this, p);
                rounds.setText(String.valueOf(prefs.rounds()));
                if (ClickService.instance != null) ClickService.instance.reload();
                toast("تم فتح «" + p.name + "». اضغط تشغيل");
                finish();
            });
            button(r, "حذف", v -> confirm("حذف «" + p.name + "»؟", "حذف", () -> {
                p.file.delete();
                showList();
            }));
        }
    }

    private void save() {
        String n = name.getText().toString().trim();
        if (n.isEmpty()) {
            toast("اكتب اسم الملف أولاً");
        } else if (prefs.steps().isEmpty()) {
            toast("لا توجد أزرار لحفظها. أضف زراً أولاً");
        } else if (Profiles.named(this, n) != null) {
            confirm("يوجد ملف باسم «" + n + "». استبداله؟", "استبدال", () -> write(n));
        } else {
            write(n);
        }
    }

    private void write(String n) {
        prefs.rounds(value(rounds, 0));
        try {
            Profiles.save(this, n);
            toast("تم حفظ «" + n + "»");
            showList();
        } catch (IOException e) {
            toast("تعذر حفظ الملف");
        }
    }

    private void confirm(String question, String yes, Runnable action) {
        new AlertDialog.Builder(this).setMessage(question)
                .setPositiveButton(yes, (d, w) -> action.run())
                .setNegativeButton("إلغاء", null).show();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
