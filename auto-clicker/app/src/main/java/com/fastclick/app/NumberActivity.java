package com.fastclick.app;

import android.graphics.Rect;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.DigitsKeyListener;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;

/** Sets the least a number on the screen must be, for a new place (BOX, READ) or a saved one (INDEX). */
public class NumberActivity extends DialogActivity {
    static final String INDEX = "index", BOX = "box", READ = "read";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Prefs prefs = new Prefs(this);
        List<Rule> rules = prefs.rules();
        Rect box = getIntent().getParcelableExtra(BOX);
        int i = box != null ? rules.size() : getIntent().getIntExtra(INDEX, -1);
        if (i < 0 || (box == null && i >= rules.size())) {
            finish();
            return;
        }
        title("الرقم " + (i + 1));
        if (box != null) {
            long read = getIntent().getLongExtra(READ, Numbers.NONE);
            page.addView(ui.label("قرأت الآن"), Ui.wide(ui.dp(20)));
            page.addView(read == Numbers.NONE
                    ? ui.text("لم أجد رقماً في هذا المكان. إذا لم يكن ظاهراً الآن فلا مشكلة، وإلا فارسم المربع من جديد حول الرقم وحده.",
                            14, Ui.REGULAR, Ui.ALABASTER)
                    : ui.text(Numbers.show(read), 34, Ui.LIGHT, Ui.CHAMPAGNE), Ui.wide(ui.dp(4)));
        }
        page.addView(ui.label("الحد الأدنى"), Ui.wide(ui.dp(20)));
        EditText min = ui.field(box != null ? "" : Numbers.show(rules.get(i).min));
        min.setInputType(InputType.TYPE_CLASS_NUMBER);
        min.setKeyListener(DigitsKeyListener.getInstance("0123456789,"));
        min.setFilters(new InputFilter[] {new InputFilter.LengthFilter(19)});
        min.setTypeface(ui.face(Ui.REGULAR));
        min.setTextSize(20);
        min.setGravity(Gravity.CENTER);
        min.setHint("1,000,000");
        min.setContentDescription("الحد الأدنى");
        min.addTextChangedListener(new TextWatcher() {
            private boolean busy;
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (busy) return;
                long v = value(s);
                String nice = v == Numbers.NONE ? "" : Numbers.show(v);
                if (nice.contentEquals(s)) return;
                busy = true;
                s.replace(0, s.length(), nice);
                busy = false;
            }
        });
        page.addView(min, Ui.wide(ui.dp(8)));
        page.addView(ui.text("يُقبل هذا الرقم وكل ما فوقه.", 13, Ui.REGULAR, Ui.PEWTER), Ui.wide(ui.dp(8)));

        page.addView(ui.primary("حفظ", v -> {
            long n = value(min.getText());
            if (n == Numbers.NONE) {
                Toast.makeText(this, "اكتب الحد الأدنى أولاً", Toast.LENGTH_SHORT).show();
                return;
            }
            if (box != null) rules.add(new Rule(box, n)); else rules.get(i).min = n;
            store(prefs, rules);
        }), Ui.wide(ui.dp(20)));
        LinearLayout r = new LinearLayout(this);
        if (box == null) {
            TextView delete = ui.quiet("حذف الرقم", null);
            delete.setOnClickListener(v -> ui.confirmOnButton(delete, "تأكيد الحذف؟", () -> {
                rules.remove(i);
                store(prefs, rules);
            }));
            r.addView(delete, new LinearLayout.LayoutParams(0, -2, 1));
        }
        r.addView(ui.quiet("إلغاء", v -> finish()), new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(r, Ui.wide(ui.dp(8)));
    }

    private static long value(CharSequence s) {
        String digits = s.toString().replaceAll("\\D", "");
        if (digits.isEmpty()) return Numbers.NONE;
        return Long.parseLong(digits.length() > 15 ? digits.substring(0, 15) : digits);
    }

    private void store(Prefs prefs, List<Rule> rules) {
        prefs.rules(rules);
        // The plan searches for numbers exactly as long as there are any.
        List<Step> plan = prefs.steps();
        boolean searches = plan.stream().anyMatch(s -> s.type == Step.NUMBERS);
        if (rules.isEmpty()) plan.removeIf(s -> s.type == Step.NUMBERS);
        else if (!searches) plan.add(Step.of(Step.NUMBERS));
        prefs.steps(plan);
        if (ClickService.instance != null) ClickService.instance.reload();
        finish();
    }
}
