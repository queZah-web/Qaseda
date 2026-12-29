package com.qaseda.commander;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;

/** شاشة التعليم: تعرض لقطة مجمدة من اللعبة، والمستخدم يحيط الشيء بإصبعه ثم يختار نوعه. */
@SuppressLint("ViewConstructor")
final class TeachView extends FrameLayout {
    enum Mode { TROOP, BUILDING, CORNERS }
    private static final String[] CORNER = {"العليا", "اليمنى", "السفلى", "اليسرى"};
    private final Bitmap shot; private final Mode mode; private final Store store; private final TextView tip; private final HorizontalScrollView types;
    private final float[] pts = new float[8]; private int n; private RectF box; private float sx, sy; private final Board board; private final LinearLayout top;

    TeachView(Context c, Bitmap shot, Mode mode, Store store, Runnable close) {
        super(c);
        this.shot = shot; this.mode = mode; this.store = store;
        setLayoutDirection(LAYOUT_DIRECTION_RTL);
        board = new Board(c); addView(board, new LayoutParams(-1, -1));
        top = new LinearLayout(c); top.setGravity(Gravity.CENTER_VERTICAL); top.setBackgroundColor(0xE615301B); top.setPadding(Ui.dp(c, 12), Ui.dp(c, 4), Ui.dp(c, 12), Ui.dp(c, 4));
        tip = Ui.text(c, "", 15, Color.WHITE); top.addView(tip, new LinearLayout.LayoutParams(0, -2, 1));
        Button done = Ui.button(c, "تم", 0xFFD92D1C); done.setOnClickListener(v -> close.run()); top.addView(done);
        addView(top, new LayoutParams(-1, -2, mode == Mode.TROOP ? Gravity.TOP : Gravity.BOTTOM));
        types = new HorizontalScrollView(c); types.setBackgroundColor(0xE615301B); types.setVisibility(GONE);
        LinearLayout row = new LinearLayout(c);
        if (mode != Mode.CORNERS) for (String[] t : mode == Mode.TROOP ? Store.TROOPS : Store.BUILDINGS) { Button b = Ui.button(c, t[1], 0xFF4C7A28); b.setOnClickListener(v -> save(t)); row.addView(b); }
        types.addView(row); addView(types, new LayoutParams(-1, -2, Gravity.CENTER));
        say();
    }
    private void say() {
        // الشريط يبتعد عن الزاوية المطلوبة
        if (mode == Mode.CORNERS) { ((LayoutParams) top.getLayoutParams()).gravity = n == 2 ? Gravity.TOP : Gravity.BOTTOM; top.requestLayout(); }
        tip.setText(mode == Mode.TROOP ? "ارسم مربعاً حول صورة جندي في شريط الجنود، دون الرقم" : mode == Mode.BUILDING ? "ارسم مربعاً ضيقاً حول مبنى واحد" : n < 4 ? "المس زاوية منطقة الإنزال " + CORNER[n] + "، خارج القاعدة مباشرة" : "حُفظت الحدود. اضغط تم");
    }
    private void save(String[] t) {
        Rect r = new Rect(); box.round(r);
        if (!r.intersect(0, 0, shot.getWidth(), shot.getHeight())) return;
        try { store.add(mode == Mode.TROOP, t[0], Math.min(shot.getWidth(), shot.getHeight()), Bitmap.createBitmap(shot, r.left, r.top, r.width(), r.height())); tip.setText("حُفظ: " + t[1] + ". ارسم حول شيء آخر أو اضغط تم"); }
        catch (IOException e) { tip.setText("تعذر الحفظ. هل الذاكرة ممتلئة؟"); }
        box = null; types.setVisibility(GONE); board.invalidate();
    }

    private final class Board extends View {
        private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG); private final int[] at = new int[2];
        Board(Context c) { super(c); pen.setStrokeWidth(Ui.dp(c, 3)); }
        @Override protected void onDraw(Canvas c) {
            getLocationOnScreen(at); c.translate(-at[0], -at[1]);
            c.drawBitmap(shot, 0, 0, null);
            pen.setStyle(Paint.Style.STROKE); pen.setColor(0xFFFFD84D);
            if (box != null) c.drawRect(box, pen);
            Path p = new Path();
            for (int i = 0; i < n; i++) { if (i == 0) p.moveTo(pts[0], pts[1]); else p.lineTo(pts[i * 2], pts[i * 2 + 1]); c.drawCircle(pts[i * 2], pts[i * 2 + 1], Ui.dp(getContext(), 9), pen); }
            if (n == 4) p.close();
            c.drawPath(p, pen);
        }
        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            float x = e.getRawX(), y = e.getRawY(); int a = e.getActionMasked();
            if (mode == Mode.CORNERS) {
                if (a != MotionEvent.ACTION_DOWN) return true;
                if (n == 4) n = 0;
                pts[n * 2] = x; pts[n * 2 + 1] = y; n++;
                say();
                if (n == 4) { if (Geo.valid(pts, shot.getWidth(), shot.getHeight())) store.corners(pts, shot.getWidth(), shot.getHeight()); else { n = 0; tip.setText("الشكل غير صحيح. أعد: العليا، اليمنى، السفلى، اليسرى"); } }
            } else {
                if (a == MotionEvent.ACTION_DOWN) { sx = x; sy = y; types.setVisibility(GONE); }
                box = new RectF(Math.min(sx, x), Math.min(sy, y), Math.max(sx, x), Math.max(sy, y));
                if (a == MotionEvent.ACTION_UP) {
                    float min = Math.min(shot.getWidth(), shot.getHeight()) * .03f;
                    if (box.width() < min || box.height() < min) { box = null; tip.setText("المربع صغير جداً. اسحب إصبعك حول الشيء كله"); }
                    else { ((LayoutParams) types.getLayoutParams()).gravity = y > getHeight() / 2f ? Gravity.TOP : Gravity.BOTTOM; ((LayoutParams) types.getLayoutParams()).setMargins(0, Ui.dp(getContext(), 60), 0, Ui.dp(getContext(), 60)); types.requestLayout(); types.setVisibility(VISIBLE); tip.setText("ما هذا؟"); }
                }
            }
            invalidate(); return true;
        }
    }
}
