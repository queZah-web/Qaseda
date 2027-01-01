package com.qaseda.aimline;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.function.IntConsumer;

/** The look shared by the floating menu and the app's own screen. */
final class Ui {
    static final int CARD = 0xF50D1322, FIELD = 0xFF1A2338, LINE = 0x22FFFFFF, TEXT = 0xFFF2F5FF, FAINT = 0xFF93A0C0;
    static final int GREEN = 0xFF22C55E, GREEN_2 = 0xFF0E9F6E, BLUE = 0xFF3B82F6, BLUE_2 = 0xFF6D5BF6, RED = 0xFFFF6B7A, YELLOW = 0xFFFFD86B;
    final Context context;
    private final float dp;

    Ui(Context context) {
        this.context = context;
        dp = context.getResources().getDisplayMetrics().density;
    }

    int px(float d) {
        return Math.round(d * dp);
    }

    Drawable box(int from, int to, float radius, int stroke) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {from, to});
        g.setCornerRadius(radius * dp);
        if (stroke != 0) g.setStroke(px(1), stroke);
        return g;
    }

    /** A background that shows each touch. */
    Drawable pressable(int from, int to, float radius, int stroke) {
        return new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), box(from, to, radius, stroke), box(-1, -1, radius, 0));
    }

    TextView text(CharSequence s, float size, int color, boolean bold) {
        TextView t = new TextView(context);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    TextView button(CharSequence s, int from, int to, View.OnClickListener click) {
        TextView t = text(s, 14, TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(px(44));
        t.setPadding(px(10), px(4), px(10), px(4));
        t.setBackground(pressable(from, to, 12, from == FIELD ? LINE : 0));
        t.setOnClickListener(click);
        springy(t);
        return t;
    }

    /** Gives a little under the finger. */
    @SuppressLint("ClickableViewAccessibility")
    private static void springy(View v) {
        v.setOnTouchListener((x, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) x.animate().scaleX(0.96f).scaleY(0.96f).setDuration(70).start();
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) x.animate().scaleX(1).scaleY(1).setDuration(120).start();
            return false;
        });
    }

    LinearLayout row(View... views) {
        LinearLayout r = new LinearLayout(context);
        r.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < views.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            if (i > 0) p.setMarginStart(px(8));
            r.addView(views[i], p);
        }
        return r;
    }

    /** Adds to a column, with space above. */
    static void add(LinearLayout column, View v, int above) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = above;
        column.addView(v, p);
    }

    LinearLayout column() {
        LinearLayout c = new LinearLayout(context);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        return c;
    }

    /** One of several choices, all in sight. */
    final class Choice extends LinearLayout {
        private final TextView[] parts;

        Choice(CharSequence title, String[] names, IntConsumer chosen) {
            super(context);
            setOrientation(VERTICAL);
            addView(text(title, 12, FAINT, false));
            LinearLayout bar = new LinearLayout(context);
            bar.setBackground(box(FIELD, FIELD, 12, LINE));
            bar.setPadding(px(3), px(3), px(3), px(3));
            parts = new TextView[names.length];
            for (int i = 0; i < names.length; i++) {
                int at = i;
                TextView t = text(names[i], 13, TEXT, true);
                t.setGravity(Gravity.CENTER);
                t.setMinHeight(px(34));
                t.setSingleLine();
                t.setOnClickListener(v -> chosen.accept(at));
                parts[i] = t;
                bar.addView(t, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            }
            add(this, bar, px(4));
        }

        void show(int chosen) {
            for (int i = 0; i < parts.length; i++) {
                parts[i].setBackground(i == chosen ? box(BLUE, BLUE_2, 10, 0) : null);
                parts[i].setTextColor(i == chosen ? 0xFFFFFFFF : FAINT);
            }
        }
    }

    /** A line that is either on or off. */
    final class Toggle extends LinearLayout {
        private final View track, knob;

        Toggle(CharSequence title, Runnable flip) {
            super(context);
            setGravity(Gravity.CENTER_VERTICAL);
            TextView t = text(title, 14, TEXT, false);
            t.setMinHeight(px(40));
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setOnClickListener(v -> flip.run());
            addView(t, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            LinearLayout sw = new LinearLayout(context);
            sw.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            sw.setPadding(px(3), px(3), px(3), px(3));
            knob = new View(context);
            knob.setBackground(box(-1, -1, 20, 0));
            sw.addView(knob, new LayoutParams(px(18), px(18)));
            sw.setOnClickListener(v -> flip.run());
            track = sw;
            addView(sw, new LayoutParams(px(44), px(24)));
        }

        void show(boolean on) {
            track.setBackground(box(on ? GREEN : 0xFF3A4663, on ? GREEN_2 : 0xFF3A4663, 20, 0));
            knob.animate().translationX(on ? px(20) : 0).setDuration(120).start();
        }
    }

    /** A value with a button on either side of it. */
    final class Stepper extends LinearLayout {
        private final TextView value;

        Stepper(CharSequence title, CharSequence less, CharSequence more, IntConsumer step) {
            super(context);
            setGravity(Gravity.CENTER_VERTICAL);
            addView(text(title, 14, TEXT, false), new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            for (int way = -1; way <= 1; way += 2) {
                int by = way;
                TextView b = button(way < 0 ? "−" : "+", FIELD, FIELD, v -> step.accept(by));
                b.setContentDescription(way < 0 ? less : more);
                b.setMinHeight(px(36));
                if (way > 0) {
                    addView(value(), new LayoutParams(px(52), ViewGroup.LayoutParams.WRAP_CONTENT));
                }
                addView(b, new LayoutParams(px(44), ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            value = (TextView) getChildAt(2);
        }

        private TextView value() {
            TextView t = text("", 14, TEXT, true);
            t.setGravity(Gravity.CENTER);
            return t;
        }

        void show(String s) {
            value.setText(s);
        }
    }

    /** Scrolls once its content is taller than this. */
    static final class Shade extends ScrollView {
        int tallest;

        Shade(Context c) {
            super(c);
            setVerticalScrollBarEnabled(false);
        }

        @Override
        protected void onMeasure(int w, int h) {
            super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(tallest, View.MeasureSpec.AT_MOST));
        }
    }
}
