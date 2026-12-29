package com.qaseda.commander;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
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
import java.util.List;

/** شاشة التعليم: تعرض لقطة مجمدة من اللعبة، والمستخدم يحيط الشيء بإصبعه ثم يختار نوعه. */
@SuppressLint("ViewConstructor")
final class TeachView extends FrameLayout {
    enum Mode { TROOP, BUILDING }
    private final Bitmap shot; private final Mode mode; private final Store store; private final TextView tip; private final HorizontalScrollView types;
    private final List<float[]> ask; private RectF box; private float sx, sy; private final Board board;

    TeachView(Context c, Bitmap shot, Mode mode, Store store, List<float[]> ask, Runnable close) {
        super(c);
        this.shot = shot; this.mode = mode; this.store = store; this.ask = ask;
        setLayoutDirection(LAYOUT_DIRECTION_RTL);
        board = new Board(c); addView(board, new LayoutParams(-1, -1));
        LinearLayout top = new LinearLayout(c); top.setGravity(Gravity.CENTER_VERTICAL); top.setBackgroundColor(0xE615301B); top.setPadding(Ui.dp(c, 12), Ui.dp(c, 4), Ui.dp(c, 12), Ui.dp(c, 4));
        tip = Ui.text(c, "", 15, Color.WHITE); top.addView(tip, new LinearLayout.LayoutParams(0, -2, 1));
        Button done = Ui.button(c, "تم", 0xFFD92D1C); done.setOnClickListener(v -> close.run()); top.addView(done);
        addView(top, new LayoutParams(-1, -2, mode == Mode.TROOP ? Gravity.TOP : Gravity.BOTTOM));
        types = new HorizontalScrollView(c); types.setBackgroundColor(0xE615301B); types.setVisibility(GONE);
        LinearLayout row = new LinearLayout(c);
        for (String[] t : mode == Mode.TROOP ? Store.TROOPS : Store.BUILDINGS) { Button b = Ui.button(c, t[1], 0xFF4C7A28); b.setOnClickListener(v -> save(t)); row.addView(b); }
        Button skip = Ui.button(c, "تخطَّ", 0xFF777D83); skip.setOnClickListener(v -> next("")); row.addView(skip);
        types.addView(row); addView(types, new LayoutParams(-1, -2, Gravity.CENTER));
        next("");
    }
    /** البطاقات التي وجدها التطبيق بنفسه: نسأل عن اسم كل واحدة. ثم يمكن الرسم يدوياً. */
    private void next(String said) {
        if (!ask.isEmpty()) { float[] b = ask.remove(0); box = new RectF(b[0], b[1], b[2], b[3]); choose(b[3], said + "ما اسم هذا الجندي؟"); }
        else { box = null; types.setVisibility(GONE); tip.setText(said + (mode == Mode.TROOP ? "ارسم مربعاً حول أي جندي ناقص، دون الرقم، أو اضغط تم" : "ارسم مربعاً ضيقاً حول مبنى واحد")); }
        board.invalidate();
    }
    private void choose(float y, String q) {
        LayoutParams p = (LayoutParams) types.getLayoutParams(); p.gravity = y > shot.getHeight() / 2f ? Gravity.TOP : Gravity.BOTTOM; p.setMargins(0, Ui.dp(getContext(), 60), 0, Ui.dp(getContext(), 60));
        types.requestLayout(); types.setVisibility(VISIBLE); tip.setText(q);
    }
    private void save(String[] t) {
        Rect r = new Rect(); box.round(r);
        if (!r.intersect(0, 0, shot.getWidth(), shot.getHeight())) return;
        try { store.add(mode == Mode.TROOP, t[0], Math.min(shot.getWidth(), shot.getHeight()), Bitmap.createBitmap(shot, r.left, r.top, r.width(), r.height())); next("حُفظ " + t[1] + ". "); }
        catch (IOException e) { tip.setText("تعذر الحفظ. هل الذاكرة ممتلئة؟"); }
    }

    private final class Board extends View {
        private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG); private final int[] at = new int[2];
        Board(Context c) { super(c); pen.setStrokeWidth(Ui.dp(c, 3)); }
        @Override protected void onDraw(Canvas c) {
            getLocationOnScreen(at); c.translate(-at[0], -at[1]);
            c.drawBitmap(shot, 0, 0, null);
            pen.setStyle(Paint.Style.STROKE); pen.setColor(0xFFFFD84D);
            if (box != null) c.drawRect(box, pen);
        }
        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            float x = e.getRawX(), y = e.getRawY(); int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) { sx = x; sy = y; types.setVisibility(GONE); }
            box = new RectF(Math.min(sx, x), Math.min(sy, y), Math.max(sx, x), Math.max(sy, y));
            if (a == MotionEvent.ACTION_UP) {
                float min = Math.min(shot.getWidth(), shot.getHeight()) * .03f;
                if (box.width() < min || box.height() < min) { box = null; tip.setText("المربع صغير جداً. اسحب إصبعك حول الشيء كله"); } else choose(y, "ما هذا؟");
            }
            invalidate(); return true;
        }
    }
}
