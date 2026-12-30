package com.fastclick.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.Locale;
import java.util.function.IntConsumer;

/** The general click speed, set by turning a watch-like bezel. */
final class DialView extends View {
    private static final int TICKS = 72;
    private static final float START = 135, SWEEP = 270;
    private static final double SPAN = Math.log((double) Prefs.MAX_INTERVAL / Prefs.MIN_INTERVAL);

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), type = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Ui ui;
    private final IntConsumer save;
    private final RectF ring = new RectF();
    private float turn; // 0 slowest .. 1 fastest
    private float grabbed;

    DialView(Ui ui, int interval, IntConsumer save) {
        super(ui.c);
        this.ui = ui;
        this.save = save;
        turn = turn(interval);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        type.setTextAlign(Paint.Align.CENTER);
        type.setFontFeatureSettings("tnum");
        setFocusable(true);
        describe();
    }

    private static float turn(int interval) {
        return (float) (1 - Math.log((double) interval / Prefs.MIN_INTERVAL) / SPAN);
    }

    void interval(int v) {
        turn = Math.max(0, Math.min(1, turn(v)));
        describe();
        invalidate();
    }

    private int interval() {
        return (int) Math.round(Prefs.MIN_INTERVAL * Math.exp(SPAN * (1 - turn)));
    }

    private static String rate(int interval) {
        double r = 1000.0 / interval;
        return String.format(Locale.US, r >= 10 ? "%.0f" : "%.1f", r);
    }

    private void describe() {
        setContentDescription("السرعة العامة: " + rate(interval()) + " ضغطة في الثانية");
    }

    @Override
    protected void onMeasure(int w, int h) {
        int size = Math.min(MeasureSpec.getSize(w), ui.dp(280));
        setMeasuredDimension(size, size);
    }

    @Override
    protected void onDraw(Canvas c) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f, r = cx - ui.dp(4);
        for (int i = 0; i <= TICKS; i++) {
            boolean major = i % 12 == 0;
            double a = Math.toRadians(START + SWEEP * i / TICKS);
            float in = r - ui.dp(major ? 12 : 7);
            line.setStrokeWidth(ui.dp(1.5f) * (major ? 1 : 0.6f));
            boolean lit = (float) i / TICKS <= turn + 0.001f;
            line.setColor(lit ? (major ? Ui.ALABASTER : 0xFF9A9BA0) : 0xFF33353A);
            float x = (float) Math.cos(a), y = (float) Math.sin(a);
            c.drawLine(cx + x * in, cy + y * in, cx + x * r, cy + y * r, line);
        }
        float q = r - ui.dp(24);
        ring.set(cx - q, cy - q, cx + q, cy + q);
        line.setStrokeWidth(1.5f * ui.density);
        line.setColor(Ui.TRACK);
        c.drawArc(ring, START, SWEEP, false, line);
        line.setColor(Ui.CHAMPAGNE);
        c.drawArc(ring, START, SWEEP * turn, false, line);
        double a = Math.toRadians(START + SWEEP * turn);
        type.setColor(Ui.CHAMPAGNE);
        c.drawCircle(cx + (float) Math.cos(a) * q, cy + (float) Math.sin(a) * q, 5 * ui.density, type);

        int ms = interval();
        type.setTypeface(ui.face(Ui.LIGHT));
        type.setTextSize(72 * ui.density);
        type.setLetterSpacing(-0.03f); // digits only
        type.setColor(Ui.ALABASTER);
        c.drawText(rate(ms), cx, cy + 20 * ui.density, type);
        type.setLetterSpacing(0);
        type.setTypeface(ui.face(Ui.REGULAR));
        type.setTextSize(14 * ui.density);
        type.setColor(Ui.PEWTER);
        c.drawText("ضغطة في الثانية", cx, cy + 50 * ui.density, type);
        type.setTextSize(12 * ui.density);
        c.drawText("كل " + ms + " مللي ثانية", cx, cy + q * 0.86f + 12 * ui.density, type);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX() - getWidth() / 2f, y = e.getY() - getHeight() / 2f;
        float angle = (float) Math.toDegrees(Math.atan2(y, x));
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // Only the bezel turns; the middle is left for scrolling the page.
                if (Math.hypot(x, y) < getWidth() * 0.27f || Math.hypot(x, y) > getWidth() * 0.55f) return false;
                getParent().requestDisallowInterceptTouchEvent(true);
                grabbed = angle;
                return true;
            case MotionEvent.ACTION_MOVE:
                float by = angle - grabbed;
                if (by > 180) by -= 360;
                if (by < -180) by += 360;
                grabbed = angle;
                set(turn + by / SWEEP);
                return true;
            default:
                return true;
        }
    }

    private void set(float t) {
        int before = Math.round(turn * TICKS);
        turn = Math.max(0, Math.min(1, t));
        if (Math.round(turn * TICKS) != before) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        save.accept(interval());
        describe();
        invalidate();
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo i) {
        super.onInitializeAccessibilityNodeInfo(i);
        i.setClassName("android.widget.SeekBar");
        i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
    }

    @Override
    public boolean performAccessibilityAction(int action, Bundle args) {
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) set(turn + 1f / 24);
        else if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) set(turn - 1f / 24);
        else return super.performAccessibilityAction(action, args);
        return true;
    }
}
