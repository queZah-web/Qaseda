package com.fastclick.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/** The visual language of the app: colours, type and the few controls everything is built from. */
final class Ui {
    static final int OBSIDIAN = 0xFF07080A, CHARCOAL = 0xFF111317, GLASS = 0xEB111317, WELL = 0xFF0B0C0F;
    static final int ALABASTER = 0xFFF4F1EC, PEWTER = 0xFF8A8C91, CHAMPAGNE = 0xFFC9B89E, TRACK = 0xFF2A2C31;
    static final int LIGHT = R.font.plex_light, REGULAR = R.font.plex_regular, MEDIUM = R.font.plex_medium;
    /** Settles like a weighted dial: quick to start, no overshoot. */
    static final Interpolator SETTLE = new PathInterpolator(0.2f, 0, 0, 1);

    final Context c;
    final float density;

    Ui(Context c) {
        this.c = c;
        density = c.getResources().getDisplayMetrics().density;
    }

    int dp(float v) {
        return Math.round(v * density);
    }

    /** One crisp physical hairline. */
    float hair() {
        return Math.max(1, density * 0.5f);
    }

    Typeface face(int font) {
        return c.getResources().getFont(font);
    }

    Surface surface(int color, float radius) {
        return new Surface(color, dp(radius), hair());
    }

    TextView text(String s, float size, int font, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(size);
        t.setTypeface(face(font));
        t.setTextColor(color);
        t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        t.setTextDirection(View.TEXT_DIRECTION_RTL); // also when a line starts with a Latin name
        // Numbers keep their width while they change. Arabic letters join, so spacing is never altered.
        t.setFontFeatureSettings("tnum");
        return t;
    }

    TextView label(String s) {
        return text(s, 12, MEDIUM, PEWTER);
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        return l;
    }

    static LinearLayout.LayoutParams wide(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = top;
        return p;
    }

    /** The one prominent action of a screen: matte alabaster, obsidian text. */
    TextView primary(String s, View.OnClickListener click) {
        TextView t = pill(s, OBSIDIAN, click);
        t.setBackground(new Surface(ALABASTER, dp(28), hair(), 0x80FFFFFF, 0x14000000));
        t.setMinHeight(dp(56));
        t.setTextSize(16);
        return t;
    }

    TextView secondary(String s, View.OnClickListener click) {
        TextView t = pill(s, ALABASTER, click);
        t.setBackground(surface(0xFF17191E, 24));
        t.setMinHeight(dp(48));
        return t;
    }

    /** Text-only action. */
    TextView quiet(String s, View.OnClickListener click) {
        TextView t = pill(s, PEWTER, click);
        t.setMinHeight(dp(48));
        return t;
    }

    private TextView pill(String s, int color, View.OnClickListener click) {
        TextView t = text(s, 14, MEDIUM, color);
        t.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), 0, dp(16), 0);
        t.setOnClickListener(click);
        t.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo i) {
                super.onInitializeAccessibilityNodeInfo(v, i);
                i.setClassName("android.widget.Button");
            }
        });
        detent(t);
        return t;
    }

    /** Presses in slightly, like a mechanical key. */
    @SuppressLint("ClickableViewAccessibility")
    static void detent(View v) {
        v.setOnTouchListener((x, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                x.animate().scaleX(0.97f).scaleY(0.97f).alpha(0.85f).setDuration(90).setInterpolator(SETTLE);
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                x.animate().scaleX(1).scaleY(1).alpha(1).setDuration(260).setInterpolator(SETTLE);
            }
            return false;
        });
    }

    /** Asks for a second press on the same button before doing something that cannot be undone. */
    void confirmOnButton(TextView b, String question, Runnable action) {
        if (b.getTag() != null) {
            b.setTag(null);
            action.run();
            return;
        }
        CharSequence was = b.getText();
        int color = b.getCurrentTextColor();
        b.setTag(this);
        b.setText(question);
        if (color != OBSIDIAN) b.setTextColor(CHAMPAGNE);
        b.postDelayed(() -> {
            b.setTag(null);
            b.setText(was);
            b.setTextColor(color);
        }, 3500);
    }

    /** Divider that fades away at both ends. */
    View divider() {
        View v = new View(c) {
            private final Paint p = new Paint();

            @Override
            protected void onSizeChanged(int w, int h, int ow, int oh) {
                p.setShader(new LinearGradient(0, 0, w, 0, new int[] {0, 0x17FFFFFF, 0x17FFFFFF, 0},
                        new float[] {0, 0.2f, 0.8f, 1}, Shader.TileMode.CLAMP));
            }

            @Override
            protected void onDraw(Canvas g) {
                g.drawRect(0, 0, getWidth(), getHeight(), p);
            }
        };
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.round(hair())));
        return v;
    }

    /** A list row: title and quiet note on one side, a control on the other. */
    LinearLayout row(LinearLayout parent, String title, String note, View control, int width) {
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(12), 0, dp(12));
        r.setMinimumHeight(dp(64));
        LinearLayout words = column();
        words.addView(text(title, 15, REGULAR, ALABASTER));
        if (note != null) words.addView(text(note, 12, REGULAR, PEWTER));
        r.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, -2);
        p.setMarginStart(dp(16));
        if (control != null) r.addView(control, p);
        parent.addView(r, new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    EditText field(String value) {
        EditText e = new EditText(c);
        e.setTextSize(16);
        e.setTypeface(face(REGULAR));
        e.setFontFeatureSettings("tnum");
        e.setTextColor(ALABASTER);
        e.setHintTextColor(0xFF6E7075);
        e.setBackground(surface(WELL, 12));
        e.setPadding(dp(12), 0, dp(12), 0);
        e.setMinimumHeight(dp(48)); // the view's own minimum: single-line input resets the text one
        e.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        e.setSelectAllOnFocus(true);
        e.setText(value);
        return e;
    }

    /** A row with a number field. onChange gets 0 when the field is empty, and may be null. */
    EditText number(LinearLayout parent, String title, String note, String value, IntConsumer onChange) {
        EditText e = field(value);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setTypeface(face(REGULAR)); // the input type resets it
        e.setFilters(new InputFilter[] {new InputFilter.LengthFilter(8)});
        e.setGravity(Gravity.CENTER);
        e.setContentDescription(title);
        if (onChange != null) {
            e.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
                @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
                @Override public void afterTextChanged(Editable s) {
                    onChange.accept(value(e, 0));
                }
            });
        }
        row(parent, title, note, e, dp(104));
        return e;
    }

    /** A row with a value and a slider under it. */
    void slider(LinearLayout p, String title, String note, int max, int value, IntConsumer save,
                        IntFunction<String> label) {
        TextView v = text(label.apply(value), 15, Ui.REGULAR, Ui.ALABASTER);
        LinearLayout r = row(p, title, note, v, -2);
        r.setPadding(0, dp(24), 0, 0);
        SliderView s = new SliderView(c, max, value);
        s.setContentDescription(title);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar b, int x, boolean user) {
                v.setText(label.apply(x));
                if (user) save.accept(x);
            }
            @Override public void onStartTrackingTouch(SeekBar b) { b.invalidate(); }
            @Override public void onStopTrackingTouch(SeekBar b) { b.invalidate(); }
        });
        p.addView(s);
    }

    static int value(EditText e, int empty) {
        try {
            return Integer.parseInt(e.getText().toString());
        } catch (NumberFormatException x) {
            return empty;
        }
    }
}
