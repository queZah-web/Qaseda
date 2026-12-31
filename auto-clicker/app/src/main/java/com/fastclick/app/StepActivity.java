package com.fastclick.app;

import android.graphics.Point;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;

/** Edits one step of the plan, or one search button. */
public class StepActivity extends DialogActivity {
    static final String INDEX = "index", SEARCH = "search";
    private boolean search;

    /** Whether the window underneath must go too, because the user has to see the game. */
    static boolean makeWay;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        makeWay = false;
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
        // The number comes first: after a Latin word it would jump to the wrong side of it.
        title(search ? "زر البحث " + (i + 1) : "الخطوة " + (i + 1) + " · " + PlanView.NAMES[s.type]);
        boolean troops = s.type == Step.TROOPS;
        if (s.type == Step.IMAGE || troops) {
            page.addView(PlanView.picture(ui, Templates.file(this, Templates.STEPS, s.image)),
                    new LinearLayout.LayoutParams(-1, ui.dp(88)));
            ((LinearLayout.LayoutParams) page.getChildAt(1).getLayoutParams()).topMargin = ui.dp(16);
        }

        LinearLayout f = ui.column();
        page.addView(f, Ui.wide(ui.dp(12)));
        boolean presses = s.type == Step.TAP || s.type == Step.IMAGE;
        EditText count = !presses ? null : ui.number(f, "عدد الضغطات", search ? "في كل بحث" : "في كل دورة", "" + s.count, null);
        EditText places = !troops ? null : ui.number(f, "أماكن الإنزال", "يوزع الجيش على هذا العدد من الأماكن", "" + s.count, null);
        boolean fast = presses || troops;
        if (fast) f.addView(ui.divider());
        EditText interval = !fast ? null : ui.number(f, "السرعة", "مللي ثانية بين الضغطات. الأقل أسرع، وفارغ = السرعة العامة",
                s.interval == 0 ? "" : "" + s.interval, null);
        if (fast) {
            interval.setHint("" + prefs.interval());
            f.addView(ui.divider());
        }
        EditText wait = ui.number(f, "الانتظار بعده", search ? "حتى تظهر الأرقام الجديدة. 1000 = ثانية"
                : "قبل الخطوة التالية. 1000 = ثانية", "" + s.wait, null);
        boolean appears = s.type == Step.IMAGE || s.type == Step.LOADING || troops;
        if (appears) f.addView(ui.divider());
        EditText patience = !appears ? null : ui.number(f, troops ? "أقصى انتظار لظهور العدد" : "أقصى انتظار لظهورها",
                "بعدها ينتقل للخطوة التالية. 0 = ينتظر دائماً", "" + s.patience, null);
        boolean image = s.type == Step.IMAGE;
        if (image) f.addView(ui.divider());
        EditText steady = !image ? null : ui.number(f, "الوقت المثالي",
                "يضغط بعد أن تكتمل الصورة وتثبت هذه المدة. 0 = يضغط فوراً", "" + s.steady, null);
        boolean fixed = s.type == Step.TAP;
        if (fixed) f.addView(ui.divider());
        EditText x = !fixed ? null : ui.number(f, "المكان الأفقي", "من يسار الشاشة", "" + s.x, null);
        if (fixed) f.addView(ui.divider());
        EditText y = !fixed ? null : ui.number(f, "المكان العمودي", "من أعلى الشاشة", "" + s.y, null);

        if (troops) {
            f.addView(ui.divider());
            ui.row(f, "أرض المعركة", "المنطقة التي يبحث فيها، لكل الجيوش", ui.secondary("تغيير", v -> {
                makeWay = true;
                finish();
                if (ClickService.instance != null) ClickService.instance.add(ClickService.ADD_ZONE);
            }), ui.dp(112));
        }

        page.addView(ui.primary("حفظ", v -> {
            if (fixed) {
                s.x = Profiles.clamp(Ui.value(x, s.x), 0, screen.x - 1);
                s.y = Profiles.clamp(Ui.value(y, s.y), 0, screen.y - 1);
            }
            if (presses) {
                s.count = Profiles.clamp(Ui.value(count, 1), 1, Step.MAX_COUNT);
            }
            if (troops) s.count = Profiles.clamp(Ui.value(places, 1), 1, 20);
            if (fast) {
                int speed = Ui.value(interval, 0);
                s.interval = speed == 0 ? 0 : Profiles.clamp(speed, Prefs.MIN_INTERVAL, Step.MAX_INTERVAL);
            }
            if (appears) s.patience = Profiles.clamp(Ui.value(patience, 0), 0, Step.MAX_WAIT);
            if (image) s.steady = Profiles.clamp(Ui.value(steady, 0), 0, Steady.MAX_MS);
            s.wait = Profiles.clamp(Ui.value(wait, 0), 0, Step.MAX_WAIT);
            store(prefs, steps);
        }), Ui.wide(ui.dp(20)));
        LinearLayout r = new LinearLayout(this);
        TextView delete = ui.quiet(search ? "حذف الزر" : "حذف الخطوة", null);
        delete.setOnClickListener(v -> ui.confirmOnButton(delete, "تأكيد الحذف؟", () -> {
            steps.remove(i);
            store(prefs, steps);
        }));
        r.addView(delete, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(ui.quiet("تكرار", v -> {
            // Through JSON, so that the copy is independent; it goes right after the original.
            steps.add(i + 1, Profiles.steps(Profiles.json(steps.subList(i, i + 1))).get(0));
            store(prefs, steps);
        }), new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(ui.quiet("إلغاء", v -> finish()), new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(r, Ui.wide(ui.dp(8)));
    }

    private void store(Prefs prefs, List<Step> steps) {
        if (search) prefs.search(steps); else prefs.steps(steps);
        if (ClickService.instance != null) ClickService.instance.reload();
        finish();
    }
}
