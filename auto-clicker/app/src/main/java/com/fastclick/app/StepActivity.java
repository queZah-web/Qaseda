package com.fastclick.app;

import android.graphics.Point;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;

/** Edits one button: position, clicks, speed, and the wait before the next button. */
public class StepActivity extends DialogActivity {
    static final String INDEX = "index", SEARCH = "search";
    private boolean search;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Prefs prefs = new Prefs(this);
        search = getIntent().getBooleanExtra(SEARCH, false);
        List<Step> steps = search ? prefs.search() : prefs.steps();
        int i = getIntent().getIntExtra(INDEX, -1);
        if (i < 0 || i >= steps.size()) {
            finish();
            return;
        }
        Step s = steps.get(i);
        Point screen = CaptureService.screenSize(this);
        title((search ? "زر البحث " : "الزر ") + (i + 1));

        LinearLayout f = ui.column();
        page.addView(f, Ui.wide(ui.dp(12)));
        EditText count = ui.number(f, "عدد الضغطات", search ? "في كل بحث" : "في كل دورة", "" + s.count, null);
        f.addView(ui.divider());
        EditText interval = ui.number(f, "السرعة", "مللي ثانية بين الضغطات. الأقل أسرع، وفارغ = السرعة العامة",
                s.interval == 0 ? "" : "" + s.interval, null);
        interval.setHint("" + prefs.interval());
        f.addView(ui.divider());
        EditText wait = ui.number(f, "الانتظار بعده", search ? "حتى تظهر الأرقام الجديدة. 1000 = ثانية"
                : "مللي ثانية قبل الزر التالي. 1000 = ثانية", "" + s.wait, null);
        f.addView(ui.divider());
        EditText x = ui.number(f, "المكان الأفقي", "من يسار الشاشة", "" + s.x, null);
        f.addView(ui.divider());
        EditText y = ui.number(f, "المكان العمودي", "من أعلى الشاشة", "" + s.y, null);

        page.addView(ui.primary("حفظ", v -> {
            s.x = Profiles.clamp(Ui.value(x, s.x), 0, screen.x - 1);
            s.y = Profiles.clamp(Ui.value(y, s.y), 0, screen.y - 1);
            s.count = Profiles.clamp(Ui.value(count, 1), 1, Step.MAX_COUNT);
            int speed = Ui.value(interval, 0);
            s.interval = speed == 0 ? 0 : Profiles.clamp(speed, Prefs.MIN_INTERVAL, Step.MAX_INTERVAL);
            s.wait = Profiles.clamp(Ui.value(wait, 0), 0, Step.MAX_WAIT);
            store(prefs, steps);
        }), Ui.wide(ui.dp(20)));
        LinearLayout r = new LinearLayout(this);
        TextView delete = ui.quiet("حذف الزر", null);
        delete.setOnClickListener(v -> ui.confirmOnButton(delete, "تأكيد الحذف؟", () -> {
            steps.remove(i);
            store(prefs, steps);
        }));
        r.addView(delete, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(ui.quiet("إلغاء", v -> finish()), new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(r, Ui.wide(ui.dp(8)));
    }

    private void store(Prefs prefs, List<Step> steps) {
        if (search) prefs.search(steps); else prefs.steps(steps);
        if (ClickService.instance != null) ClickService.instance.reload();
        finish();
    }
}
