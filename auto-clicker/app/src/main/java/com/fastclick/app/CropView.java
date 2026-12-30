package com.fastclick.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Full-screen frozen screenshot on which the user drags a box around the wanted image. */
@SuppressLint("ViewConstructor")
final class CropView extends FrameLayout {
    interface Listener {
        /** Receives the chosen part, or null when cancelled. */
        void done(Bitmap part);
    }

    private final Bitmap shot;
    private final Paint dim = new Paint(), line = new Paint();
    private final int[] origin = new int[2];
    private final LinearLayout bar;
    private final TextView hint;
    private final Button save;
    private int x0, y0;
    private Rect box;

    CropView(Context c, Bitmap shot, Listener listener) {
        super(c);
        this.shot = shot;
        setWillNotDraw(false);
        float d = getResources().getDisplayMetrics().density;
        dim.setColor(0x99000000);
        line.setColor(0xFF22C58B);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2 * d);

        bar = new LinearLayout(c);
        bar.setGravity(Gravity.CENTER);
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        bar.setBackgroundColor(0xF0171E2B);
        int pad = (int) (10 * d);
        bar.setPadding(pad, pad, pad, pad);
        hint = new TextView(c);
        hint.setTextColor(Color.WHITE);
        hint.setTextSize(15);
        hint.setText("اسحب إصبعك حول الصورة");
        bar.addView(hint, new LinearLayout.LayoutParams(0, -2, 1));
        save = new Button(c);
        save.setText("حفظ");
        save.setEnabled(false);
        save.setOnClickListener(v -> listener.done(
                Bitmap.createBitmap(shot, box.left, box.top, box.width(), box.height())));
        bar.addView(save);
        Button cancel = new Button(c);
        cancel.setText("إلغاء");
        cancel.setOnClickListener(v -> listener.done(null));
        bar.addView(cancel);
        placeBar(Gravity.BOTTOM);
    }

    private void placeBar(int gravity) {
        LayoutParams p = new LayoutParams(-1, -2, gravity);
        p.topMargin = p.bottomMargin = (int) (56 * getResources().getDisplayMetrics().density);
        if (bar.getParent() == null) addView(bar, p); else bar.setLayoutParams(p);
    }

    @Override
    protected void onDraw(Canvas c) {
        getLocationOnScreen(origin);
        c.translate(-origin[0], -origin[1]);
        c.drawBitmap(shot, 0, 0, null);
        int w = shot.getWidth(), h = shot.getHeight();
        if (box == null) {
            c.drawColor(0x55000000);
            return;
        }
        c.drawRect(0, 0, w, box.top, dim);
        c.drawRect(0, box.bottom, w, h, dim);
        c.drawRect(0, box.top, box.left, box.bottom, dim);
        c.drawRect(box.right, box.top, w, box.bottom, dim);
        c.drawRect(box, line);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int x = Math.max(0, Math.min(shot.getWidth(), (int) e.getRawX()));
        int y = Math.max(0, Math.min(shot.getHeight(), (int) e.getRawY()));
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                x0 = x;
                y0 = y;
                bar.setVisibility(INVISIBLE);
                // fall through
            case MotionEvent.ACTION_MOVE:
                box = new Rect(Math.min(x0, x), Math.min(y0, y), Math.max(x0, x), Math.max(y0, y));
                break;
            case MotionEvent.ACTION_UP:
                box = new Rect(Math.min(x0, x), Math.min(y0, y), Math.max(x0, x), Math.max(y0, y));
                // fall through
            case MotionEvent.ACTION_CANCEL:
                check();
                break;
        }
        invalidate();
        return true;
    }

    private void check() {
        boolean ok = false;
        if (box.width() < ImageMatcher.MIN_SIDE || box.height() < ImageMatcher.MIN_SIDE) {
            hint.setText("المربع صغير جداً، حاول مرة أخرى");
        } else if (ImageMatcher.isPlain(Templates.picture(
                Bitmap.createBitmap(shot, box.left, box.top, box.width(), box.height())))) {
            hint.setText("هذه المنطقة لون واحد، اختر جزءاً فيه تفاصيل");
        } else {
            hint.setText("احفظ الصورة أو ارسم المربع من جديد");
            ok = true;
        }
        save.setEnabled(ok);
        placeBar(box.centerY() > shot.getHeight() / 2 ? Gravity.TOP : Gravity.BOTTOM);
        bar.setVisibility(VISIBLE);
    }
}
