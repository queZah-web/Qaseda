package com.qaseda.aimline;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/** Power bar and spin ball in one floating panel; the strip on top moves the panel. */
final class PadView extends View {
    interface Listener {
        void changed();
        void done();
        void movePad(float dx, float dy);
    }

    static final int WIDTH = 150, HEIGHT = 150;
    private static final int GRIP = 22, NONE = 0, MOVE = 1, POWER = 2, SPIN = 3;
    private final Model model;
    private final Listener listener;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private int mode;
    private float lastX, lastY;

    PadView(Context c, Model model, Listener listener) {
        super(c);
        this.model = model;
        this.listener = listener;
        dp = getResources().getDisplayMetrics().density;
        paint.setTextAlign(Paint.Align.CENTER);
    }

    // Layout in dp: power bar x 10..36, y 30..130; spin ball centred at 95,80 with radius 46.
    @Override
    protected void onDraw(Canvas canvas) {
        canvas.scale(dp, dp);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xE6101A40);
        canvas.drawRoundRect(0, 0, WIDTH, HEIGHT, 10, 10, paint);
        paint.setColor(0xFF6F86C9);
        canvas.drawRoundRect(55, 9, 95, 13, 2, 2, paint);

        paint.setColor(0xFF050A1E);
        canvas.drawRoundRect(10, 30, 36, 130, 5, 5, paint);
        paint.setColor(0xFFB537FF);
        canvas.drawRoundRect(10, 130 - 100 * model.power, 36, 130, 5, 5, paint);
        paint.setColor(0xFFFFFFFF);
        canvas.drawCircle(95, 80, 46, paint);
        paint.setColor(0xFFB9C2DA);
        canvas.drawRect(94.5f, 40, 95.5f, 120, paint);
        canvas.drawRect(55, 79.5f, 135, 80.5f, paint);
        paint.setColor(0xFFE5263C);
        canvas.drawCircle(95 + 38 * model.spinX, 80 - 38 * model.spinY, 7, paint);

        paint.setColor(0xFFFFFFFF);
        paint.setTextSize(11);
        canvas.drawText(Math.round(model.power * 100) + "%", 23, 144, paint);
        canvas.drawText("SPIN", 95, 144, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f);
        canvas.drawRoundRect(10, 30, 36, 130, 5, 5, paint);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX() / dp, y = e.getY() / dp;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mode = y < GRIP ? MOVE : x < 43 ? POWER : SPIN;
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mode = NONE;
                listener.done();
                break;
            default:
        }
        if (mode == MOVE && e.getActionMasked() == MotionEvent.ACTION_MOVE) {
            listener.movePad(e.getRawX() - lastX, e.getRawY() - lastY);
        } else if (mode == POWER) {
            model.power = Math.max(0, Math.min(1, (130 - y) / 100));
        } else if (mode == SPIN) {
            float sx = (x - 95) / 38, sy = (80 - y) / 38;
            // Snap to the centre: a plain shot has to be easy to return to.
            if (Math.hypot(sx, sy) < 0.15) sx = sy = 0;
            model.spin(sx, sy);
        }
        if (mode == POWER || mode == SPIN) {
            invalidate();
            listener.changed();
        }
        lastX = e.getRawX();
        lastY = e.getRawY();
        return true;
    }
}
