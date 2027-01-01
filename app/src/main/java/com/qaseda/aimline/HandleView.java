package com.qaseda.aimline;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/** A draggable marker. Dragging is relative, so the point never jumps under the finger. */
final class HandleView extends View {
    interface OnDrag {
        void drag(float dx, float dy);
        void done();
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Model model;
    private final int kind;
    private final float dp;
    private final OnDrag onDrag;
    private float lastX, lastY;

    HandleView(Context c, Model model, int kind, OnDrag onDrag) {
        super(c);
        this.model = model;
        this.kind = kind;
        this.onDrag = onDrag;
        dp = getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float c = getWidth() / 2f, r = c - 3 * dp;
        boolean corner = kind == Model.TOP_LEFT || kind == Model.BOTTOM_RIGHT || kind >= Model.POWER_ZERO;
        int color = model.color[kind];
        for (int pass = 0; pass < 3; pass++) {
            paint.setStyle(pass == 0 ? Paint.Style.FILL : Paint.Style.STROKE);
            paint.setStrokeWidth(pass == 1 ? 4 * dp : 2 * dp);
            paint.setColor(pass == 0 ? (color & 0x22FFFFFF) : pass == 1 ? 0xAA000000 : color);
            if (corner) canvas.drawRect(c - r, c - r, c + r, c + r, paint);
            else canvas.drawCircle(c, c, r, paint);
        }
        if (kind >= Model.POWER_ZERO) {
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(11 * dp);
            paint.setFakeBoldText(true);
            canvas.drawText(getResources().getStringArray(R.array.mark_names)[kind - Model.POWER_ZERO],
                    c, c - 4 * dp, paint);
            canvas.drawCircle(c, c + 2 * dp, 2 * dp, paint);
            return;
        }
        canvas.drawLine(c - 4 * dp, c, c + 4 * dp, c, paint);
        canvas.drawLine(c, c - 4 * dp, c, c + 4 * dp, paint);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                onDrag.drag(e.getRawX() - lastX, e.getRawY() - lastY);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                onDrag.done();
                break;
            default:
        }
        lastX = e.getRawX();
        lastY = e.getRawY();
        return true;
    }
}
