package com.fastclick.app;

import android.content.Intent;
import android.os.Bundle;

/** Floating window with all plans, to run or open one. */
public class FilesActivity extends DialogActivity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        title("خططي");
        PlansView plans = new PlansView(this, () -> {
            startActivity(new Intent(this, PlanActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
        }, () -> {
            finish();
            if (ClickService.instance != null) ClickService.instance.startSoon();
        });
        plans.refresh();
        page.addView(plans, Ui.wide(ui.dp(12)));
        page.addView(ui.quiet("إغلاق", v -> finish()), Ui.wide(ui.dp(8)));
    }
}
