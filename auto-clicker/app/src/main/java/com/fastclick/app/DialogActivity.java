package com.fastclick.app;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** Glass sheet over the current app. The floating buttons hide while it is open. */
abstract class DialogActivity extends Activity {
    Ui ui;
    LinearLayout page;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new Ui(this);
        page = ui.column();
        page.setPadding(ui.dp(24), ui.dp(24), ui.dp(24), ui.dp(12));
        page.setFocusableInTouchMode(true); // keeps the keyboard closed until a field is touched
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setBackground(ui.surface(Ui.GLASS, 28));
        scroll.setClipToOutline(true);
        scroll.addView(page);
        setContentView(scroll);
        Window w = getWindow();
        w.setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - ui.dp(32), ui.dp(420)),
                WindowManager.LayoutParams.WRAP_CONTENT);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (Build.VERSION.SDK_INT >= 31) {
            w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            WindowManager.LayoutParams p = w.getAttributes();
            p.setBlurBehindRadius(ui.dp(20));
            w.setAttributes(p);
        }
    }

    void title(String s) {
        page.addView(ui.text(s, 26, Ui.LIGHT, Ui.ALABASTER));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ClickService.instance != null) ClickService.instance.covered(true);
    }

    @Override
    protected void onPause() {
        if (ClickService.instance != null) ClickService.instance.covered(false);
        super.onPause();
    }
}
