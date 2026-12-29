package com.qaseda.commander;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.widget.Button;
import android.widget.TextView;

final class Ui {
    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
    static TextView text(Context c, String s, float size, int color) { TextView t = new TextView(c); t.setText(s); t.setTextSize(size); t.setTextColor(color); t.setTextDirection(android.view.View.TEXT_DIRECTION_RTL); return t; }
    static GradientDrawable round(Context c, int color, float r) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(c, r)); return g; }
    static Button button(Context c, String s, int color) {
        Button b = new Button(c); b.setText(s); b.setTextColor(Color.WHITE); b.setTextSize(16); b.setAllCaps(false); b.setStateListAnimator(null);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), new android.graphics.drawable.InsetDrawable(round(c, color, 10), dp(c, 3)), null));
        b.setMinHeight(dp(c, 48)); b.setMinimumHeight(dp(c, 48)); b.setPadding(dp(c, 16), 0, dp(c, 16), 0);
        return b;
    }
}
