package com.fastclick.app;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** Thin outline around a number's place. */
final class RuleFrame extends Drawable {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Ui ui;

    RuleFrame(Ui ui) {
        this.ui = ui;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(ui.dp(1.5f));
        p.setColor(Ui.CHAMPAGNE);
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        float r = ui.dp(4), e = ui.dp(1);
        c.drawRoundRect(b.left + e, b.top + e, b.right - e, b.bottom - e, r, r, p);
    }

    @Override public void setAlpha(int a) {}

    @Override public void setColorFilter(ColorFilter f) {}

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
