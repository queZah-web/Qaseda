package com.fastclick.app;

import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;

/** Floating window with the plan, and the way to everything the panel no longer shows. */
public class PlanActivity extends DialogActivity {
    private PlanView plan;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        title("الخطة");
        plan = new PlanView(this);
        page.addView(plan, Ui.wide(ui.dp(8)));
        page.addView(ui.primary("إضافة خطوة", v -> open(AddActivity.class)), Ui.wide(ui.dp(20)));
        LinearLayout r = new LinearLayout(this);
        r.addView(ui.quiet("الدورات والملفات", v -> open(FilesActivity.class)), new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(ui.quiet("الإعدادات", v -> open(MainActivity.class)), new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(r, Ui.wide(ui.dp(8)));
        page.addView(ui.quiet("إغلاق", v -> finish()), Ui.wide(0));
    }

    private void open(Class<?> screen) {
        startActivity(new Intent(this, screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }

    @Override
    protected void onResume() {
        super.onResume();
        plan.refresh();
    }

    @Override
    protected void onStop() {
        super.onStop();
        finish();
    }
}
