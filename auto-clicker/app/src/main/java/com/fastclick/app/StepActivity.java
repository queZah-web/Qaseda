package com.fastclick.app;

import android.graphics.Point;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.LinearLayout;
import java.util.List;

/** Edits one button: position, clicks, speed, and the wait before the next button. */
public class StepActivity extends DialogActivity {
    static final String INDEX = "index";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Prefs prefs = new Prefs(this);
        List<Step> steps = prefs.steps();
        int i = getIntent().getIntExtra(INDEX, -1);
        if (i < 0 || i >= steps.size()) {
            finish();
            return;
        }
        Step s = steps.get(i);
        Point screen = CaptureService.screenSize(this);
        text(page, "تعديل الزر " + (i + 1), 20, MainActivity.TEXT);

        LinearLayout r = row();
        EditText x = number(r, "المكان من اليسار", "" + s.x);
        EditText y = number(r, "المكان من الأعلى", "" + s.y);
        EditText count = number(row(), "عدد الضغطات في كل دورة", "" + s.count);
        EditText interval = number(row(), "سرعة الزر: مللي ثانية بين الضغطات (الأقل أسرع)",
                s.interval == 0 ? "" : "" + s.interval);
        interval.setHint("السرعة العامة: " + prefs.interval());
        EditText wait = number(row(), "الانتظار قبل الزر التالي (1000 = ثانية)", "" + s.wait);

        r = row();
        button(r, "حفظ", v -> {
            s.x = Profiles.clamp(value(x, s.x), 0, screen.x - 1);
            s.y = Profiles.clamp(value(y, s.y), 0, screen.y - 1);
            s.count = Profiles.clamp(value(count, 1), 1, Step.MAX_COUNT);
            int speed = value(interval, 0);
            s.interval = speed == 0 ? 0 : Profiles.clamp(speed, Prefs.MIN_INTERVAL, Step.MAX_INTERVAL);
            s.wait = Profiles.clamp(value(wait, 0), 0, Step.MAX_WAIT);
            store(prefs, steps);
        });
        button(r, "حذف الزر", v -> {
            steps.remove(i);
            store(prefs, steps);
        });
        button(r, "إلغاء", v -> finish());
    }

    private void store(Prefs prefs, List<Step> steps) {
        prefs.steps(steps);
        if (ClickService.instance != null) ClickService.instance.reload();
        finish();
    }
}
