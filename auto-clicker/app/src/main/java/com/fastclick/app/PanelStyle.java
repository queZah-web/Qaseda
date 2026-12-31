package com.fastclick.app;

import android.graphics.Paint;
import android.graphics.Canvas;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** How the floating panel looks, as chosen by the user. Shared by the panel and the preview in its settings. */
final class PanelStyle {
    private final Ui ui;
    final float scale;
    final boolean labels;

    PanelStyle(Ui ui, Prefs prefs) {
        this.ui = ui;
        scale = prefs.panelScale() / 100f;
        labels = prefs.labels();
    }

    int px(float dp) {
        return ui.dp(dp * scale);
    }

    int cellWidth() {
        return px(60);
    }

    int cellHeight() {
        return px(labels ? 54 : 44);
    }

    LinearLayout button(int icon, String label) {
        LinearLayout b = new LinearLayout(ui.c);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        ImageView i = new ImageView(ui.c);
        b.addView(i, new LinearLayout.LayoutParams(px(24), px(24)));
        TextView t = ui.text(label, 10.5f * scale, Ui.MEDIUM, Ui.PEWTER);
        t.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        t.setIncludeFontPadding(false);
        t.setSingleLine();
        t.setVisibility(labels ? View.VISIBLE : View.GONE);
        b.addView(t, new LinearLayout.LayoutParams(-1, -2));
        show(b, icon, label, Ui.ALABASTER);
        return b;
    }

    static void show(LinearLayout b, int icon, String label, int tint) {
        ((ImageView) b.getChildAt(0)).setImageResource(icon);
        ((ImageView) b.getChildAt(0)).setColorFilter(tint);
        ((TextView) b.getChildAt(1)).setText(label);
        b.setContentDescription(label);
    }

    Surface glass() {
        return ui.surface(Ui.GLASS, 26 * scale);
    }

    /** The folded panel as a thin line at the edge of the screen. The view around it is wider, to be easy to touch. */
    View line() {
        return new View(ui.c) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas c) {
                boolean across = getWidth() > getHeight();
                float x = getWidth() / 2f, y = getHeight() / 2f, half = (across ? x : y) - px(6);
                p.setStrokeCap(Paint.Cap.ROUND);
                for (int i = 0; i < 2; i++) { // a dark rim keeps it visible on light apps
                    p.setColor(i == 0 ? 0x9907080A : Ui.CHAMPAGNE);
                    p.setStrokeWidth(px(i == 0 ? 7 : 4));
                    if (across) c.drawLine(x - half, y, x + half, y, p); else c.drawLine(x, y - half, x, y + half, p);
                }
            }
        };
    }
}
