package com.fastclick.app;

import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;

/** Asks what to add to the plan. */
public class AddActivity extends DialogActivity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        title("إضافة");
        page.addView(new View(this), new LinearLayout.LayoutParams(-1, ui.dp(8)));
        Prefs prefs = new Prefs(this);
        choice(R.drawable.ic_point, "زر", "المس الأماكن التي تريد ضغطها", ClickService.ADD_TAP);
        choice(R.drawable.ic_image, "صورة", "ينتظر حتى تظهر ثم يضغط عليها", ClickService.ADD_IMAGE);
        choice(R.drawable.ic_loading, "شاشة Loading", "يتوقف كلما ظهرت، ثم يكمل", ClickService.ADD_LOADING);
        if (!Templates.files(this, Templates.LOADING).isEmpty()) {
            choice(R.drawable.ic_plan, "انتظار Loading", "خطوة تنتظر حتى تظهر وتنتهي", ClickService.ADD_LOADING_STEP);
        }
        choice(R.drawable.ic_number, "رقم", "لا يكمل إلا إذا بلغ الحد الأدنى", ClickService.ADD_NUMBER);
        if (!prefs.rules().isEmpty()) {
            choice(R.drawable.ic_search, "زر بحث", "يُضغط إذا كان الرقم أقل", ClickService.ADD_SEARCH);
        }
        choice(R.drawable.ic_troops, "جيش", "ينزله في المكان المسموح حتى ينتهي عدده", ClickService.ADD_TROOPS);
        page.addView(ui.quiet("إلغاء", v -> finish()), Ui.wide(ui.dp(8)));
    }

    private void choice(int icon, String title, String note, int what) {
        if (page.getChildCount() > 2) page.addView(ui.divider());
        ImageView i = new ImageView(this);
        i.setImageResource(icon);
        i.setColorFilter(Ui.CHAMPAGNE);
        LinearLayout r = ui.row(page, title, note, null, 0);
        r.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ui.dp(26), ui.dp(26));
        p.setMarginEnd(ui.dp(16));
        r.addView(i, 0, p);
        r.setContentDescription(title);
        r.setOnClickListener(v -> {
            finish();
            if (ClickService.instance != null) ClickService.instance.add(what);
        });
        Ui.detent(r);
    }
}
