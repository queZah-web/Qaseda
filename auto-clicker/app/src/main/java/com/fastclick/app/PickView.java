package com.fastclick.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/** Light veil over the screen: every touch marks a place. */
final class PickView extends FrameLayout {
    interface Listener {
        void at(int x, int y);
    }

    private final Listener touched;

    PickView(Context c, String hint, Listener touched, Runnable done) {
        super(c);
        this.touched = touched;
        Ui ui = new Ui(c);
        setBackgroundColor(0x40000000);
        LinearLayout bar = new LinearLayout(c);
        bar.setGravity(Gravity.CENTER);
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        bar.setBackground(ui.surface(0xF5111317, 28));
        bar.setPaddingRelative(ui.dp(20), ui.dp(8), ui.dp(8), ui.dp(8));
        bar.setClickable(true); // touches on the bar don't mark a place
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, -2, 1);
        wide.setMarginEnd(ui.dp(8));
        bar.addView(ui.text(hint, 14, Ui.REGULAR, Ui.ALABASTER), wide);
        View ok = ui.primary("تم", v -> done.run());
        ok.setMinimumHeight(ui.dp(48));
        ok.setMinimumWidth(ui.dp(80));
        bar.addView(ok);
        LayoutParams p = new LayoutParams(-1, -2, Gravity.TOP);
        p.setMargins(ui.dp(16), ui.dp(48), ui.dp(16), 0);
        addView(bar, p);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP) touched.at((int) e.getRawX(), (int) e.getRawY());
        return true;
    }
}
