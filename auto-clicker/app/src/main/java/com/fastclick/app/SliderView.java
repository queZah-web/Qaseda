package com.fastclick.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.widget.SeekBar;

/** Razor-thin track that fills from the right, with one small metal index. */
@SuppressLint("AppCompatCustomView")
final class SliderView extends SeekBar {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;

    SliderView(Context c, int max, int value) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        setMax(max);
        setProgress(value);
        setThumb(null);
        setBackground(null);
        setLayoutDirection(LAYOUT_DIRECTION_RTL);
        setPadding(Math.round(8 * d), 0, Math.round(8 * d), 0);
        p.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), Math.round(48 * d));
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int before = getProgress();
        boolean used = super.onTouchEvent(e);
        if (getProgress() != before) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        return used;
    }

    @Override
    protected void onDraw(Canvas c) {
        float l = getPaddingLeft(), r = getWidth() - getPaddingRight(), y = getHeight() / 2f;
        float x = r - (r - l) * getProgress() / getMax();
        p.setStrokeWidth(1.5f * d);
        p.setColor(Ui.TRACK);
        c.drawLine(l, y, r, y, p);
        p.setColor(Ui.CHAMPAGNE);
        c.drawLine(x, y, r, y, p);
        p.setColor(Ui.ALABASTER);
        c.drawCircle(x, y, (isPressed() ? 8 : 6.5f) * d, p);
    }
}
