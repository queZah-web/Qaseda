package com.fastclick.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Full-screen frozen screenshot on which the user drags a box around the wanted image. */
@SuppressLint("ViewConstructor")
final class CropView extends FrameLayout {
    interface Listener {
        /** Receives the chosen part of the screenshot, or null when cancelled. */
        void done(Rect box);
    }

    private final Bitmap shot;
    private final Paint dim = new Paint(), line = new Paint();
    private final int[] origin = new int[2];
    private final LinearLayout bar;
    private final TextView hint;
    private final TextView save;
    private final Ui ui;
    private int x0, y0;
    private Rect box;
    private final boolean plainToo;

    /** An area without any detail is fine as well; what is wanted is probably at the bottom, so keep the bar away. */
    static final int PLAIN_TOO = 1, BAR_ON_TOP = 2;

    CropView(Context c, Bitmap shot, String what, int options, Listener listener) {
        super(c);
        plainToo = (options & PLAIN_TOO) != 0;
        this.shot = shot;
        setWillNotDraw(false);
        ui = new Ui(c);
        dim.setColor(0x99000000);
        line.setColor(Ui.CHAMPAGNE);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(ui.dp(1.5f));

        bar = new LinearLayout(c);
        bar.setGravity(Gravity.CENTER);
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        bar.setBackground(ui.surface(0xF5111317, 28));
        bar.setPaddingRelative(ui.dp(20), ui.dp(8), ui.dp(8), ui.dp(8));
        hint = ui.text("اسحب إصبعك حول " + what, 14, Ui.REGULAR, Ui.ALABASTER);
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, -2, 1);
        wide.setMarginEnd(ui.dp(8));
        bar.addView(hint, wide);
        bar.addView(ui.quiet("إلغاء", v -> listener.done(null)));
        save = ui.primary("حفظ", v -> listener.done(new Rect(box)));
        save.setMinHeight(ui.dp(48));
        save.setMinWidth(ui.dp(80));
        enable(false);
        bar.addView(save);
        placeBar((options & BAR_ON_TOP) != 0 ? Gravity.TOP : Gravity.BOTTOM);
    }

    private void enable(boolean on) {
        save.setVisibility(on ? VISIBLE : GONE);
    }

    private void placeBar(int gravity) {
        LayoutParams p = new LayoutParams(-1, -2, gravity);
        p.topMargin = p.bottomMargin = ui.dp(56);
        p.leftMargin = p.rightMargin = ui.dp(16);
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
        } else if (!plainToo && ImageMatcher.isPlain(Templates.picture(
                Bitmap.createBitmap(shot, box.left, box.top, box.width(), box.height())))) {
            hint.setText("هذه المنطقة لون واحد، اختر جزءاً فيه تفاصيل");
        } else {
            hint.setText("احفظ أو ارسم المربع من جديد");
            ok = true;
        }
        enable(ok);
        placeBar(box.centerY() > shot.getHeight() / 2 ? Gravity.TOP : Gravity.BOTTOM);
        bar.setVisibility(VISIBLE);
    }
}
