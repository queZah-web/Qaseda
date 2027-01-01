package com.qaseda.aimline;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/** Covers the game and asks, one place at a time, where its controls are. */
@SuppressLint("ViewConstructor")
final class TeachView extends View {
    interface Listener {
        /** The spin popup has to be opened in the game before the remaining steps. */
        void openSpin();
        void done(boolean finished);
    }

    /** The mark set by each step, in order. */
    static final int[] STEPS = {Model.TOP_LEFT, Model.BOTTOM_RIGHT, Model.POWER_ZERO, Model.POWER_FULL,
            Model.SPIN_OPEN, Model.SPIN_CENTER, Model.SPIN_EDGE, Model.SPIN_CLOSE};
    private static final int SPIN_STEP = 4, LAST = STEPS.length - 1;

    private final Model model;
    private final Listener listener;
    private final String[] questions = getResources().getStringArray(R.array.teach);
    private final float dp = getResources().getDisplayMetrics().density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF next = new RectF(), skip = new RectF(), cancel = new RectF();
    private int step;
    private boolean placed;
    private RectF pressed;

    TeachView(Context context, Model model, Listener listener) {
        super(context);
        this.model = model;
        this.listener = listener;
        // The cloth is usually found already, so it only needs confirming.
        placed = true;
    }

    int step() {
        return step;
    }

    RectF nextArea() {
        return next;
    }

    RectF skipArea() {
        return skip;
    }

    private boolean canSkip() {
        return step == SPIN_STEP || step == LAST;
    }

    @Override
    protected void onDraw(Canvas c) {
        c.drawColor(0x66000000);
        // Clear of whatever is being asked for: controls sit at the sides, a spin popup in the middle.
        float cx = getWidth() / 2f, top = step > SPIN_STEP ? 6 * dp : getHeight() * 0.36f, half = 210 * dp;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xF0101A40);
        c.drawRoundRect(cx - half, top, cx + half, top + 92 * dp, 14 * dp, 14 * dp, paint);
        text(c, (step + 1) + "/" + STEPS.length + "  " + questions[step], cx, top + 28 * dp, 15, 0xFFFFFFFF);
        float y = top + 44 * dp, h = 38 * dp;
        button(c, next, cx - 65 * dp, y, 130 * dp, h, R.string.teach_next, placed ? 0xFF1E9E4A : 0xFF3A4566);
        if (canSkip()) button(c, skip, cx + 75 * dp, y, 125 * dp, h, R.string.teach_skip, 0xFF8A5A12);
        else skip.setEmpty();
        button(c, cancel, cx - 200 * dp, y, 125 * dp, h, R.string.teach_cancel, 0xFF8A2430);
        if (step < 2) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * dp);
            paint.setColor(0xFFFF6BD6);
            c.drawRect(x(Model.TOP_LEFT), y(Model.TOP_LEFT), x(Model.BOTTOM_RIGHT), y(Model.BOTTOM_RIGHT), paint);
        }
        if (placed) cross(c, x(STEPS[step]), y(STEPS[step]));
    }

    private float x(int mark) {
        return model.x[mark] * getWidth();
    }

    private float y(int mark) {
        return model.y[mark] * getHeight();
    }

    private void cross(Canvas c, float x, float y) {
        paint.setStyle(Paint.Style.STROKE);
        for (int pass = 0; pass < 2; pass++) {
            paint.setStrokeWidth((pass == 0 ? 5 : 2) * dp);
            paint.setColor(pass == 0 ? 0xFF000000 : 0xFFFFE04A);
            c.drawCircle(x, y, 15 * dp, paint);
            c.drawLine(x - 24 * dp, y, x + 24 * dp, y, paint);
            c.drawLine(x, y - 24 * dp, x, y + 24 * dp, paint);
        }
    }

    private void button(Canvas c, RectF area, float x, float y, float w, float h, int label, int color) {
        area.set(x, y, x + w, y + h);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawRoundRect(area, 9 * dp, 9 * dp, paint);
        text(c, getResources().getString(label), area.centerX(), area.centerY() + 5 * dp, 14, 0xFFFFFFFF);
    }

    private void text(Canvas c, String s, float x, float y, float size, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(size * dp);
        paint.setColor(color);
        c.drawText(s, x, y, paint);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            pressed = next.contains(x, y) ? next : skip.contains(x, y) ? skip : cancel.contains(x, y) ? cancel : null;
        }
        if (pressed == null) {
            model.move(STEPS[step], x / getWidth(), y / getHeight());
            placed = true;
        } else if (e.getActionMasked() == MotionEvent.ACTION_UP && pressed.contains(x, y)) {
            if (pressed == cancel) listener.done(false);
            else if (pressed == skip) skipStep();
            else if (placed) advance();
        }
        invalidate();
        return true;
    }

    private void skipStep() {
        // No spin control at all, or one that is always on screen and never closes.
        model.spinMode = step == SPIN_STEP ? AutoPlayer.SPIN_OFF : AutoPlayer.SPIN_DIRECT;
        finish();
    }

    private void advance() {
        if (step == LAST) {
            model.spinMode = AutoPlayer.SPIN_POPUP;
            finish();
            return;
        }
        step++;
        placed = step == 1;
        if (step == SPIN_STEP + 1) listener.openSpin();
    }

    private void finish() {
        model.taught = true;
        listener.done(true);
    }
}
