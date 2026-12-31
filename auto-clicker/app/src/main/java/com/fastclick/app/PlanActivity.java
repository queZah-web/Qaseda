package com.fastclick.app;

import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.Toast;

/** Floating window with the current plan. */
public class PlanActivity extends DialogActivity {
    private PlanHead head;
    private PlanView plan;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        head = new PlanHead(this);
        page.addView(head, Ui.wide(0));
        plan = new PlanView(this);
        page.addView(plan, Ui.wide(0));
        page.addView(ui.primary("إضافة خطوة", v -> open(AddActivity.class)), Ui.wide(ui.dp(20)));
        LinearLayout r = new LinearLayout(this);
        r.addView(ui.quiet("خططي", v -> open(FilesActivity.class)), new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(ui.quiet("نسخة منها", v -> {
            head.store();
            Profiles.copy(this);
            head.refresh();
            Toast.makeText(this, "هذه نسخة جديدة. الأصلية محفوظة في «خططي»", Toast.LENGTH_SHORT).show();
        }), new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(ui.quiet("إغلاق", v -> finish()), new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(r, Ui.wide(ui.dp(8)));
    }

    private void open(Class<?> screen) {
        startActivity(new Intent(this, screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Profiles.sync(this);
        head.refresh();
        plan.refresh();
        if (StepActivity.makeWay) {
            StepActivity.makeWay = false;
            finish();
        }
    }

    @Override
    protected void onPause() {
        head.store();
        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        finish();
    }
}
