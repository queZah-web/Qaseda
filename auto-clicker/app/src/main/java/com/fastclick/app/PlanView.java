package com.fastclick.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.util.List;

/** The steps in order, and the loading screens that pause them. Shared by the app and the floating window. */
final class PlanView extends LinearLayout {
    /** By step type. */
    static final String[] NAMES = {"زر", "صورة", "بحث عن أرقام", "انتظار Loading", "إنزال جيش"};
    static final int[] ICONS = {R.drawable.ic_point, R.drawable.ic_image, R.drawable.ic_number, R.drawable.ic_loading,
            R.drawable.ic_troops};

    private final Ui ui;
    private final Prefs prefs;

    /** One item for each step, in the order shown. */
    private final LinearLayout rows;
    /** The item being dragged, or null; where it came from and where it would land. */
    private View held;
    private int from, to;
    private float finger, start;
    private boolean released;

    PlanView(Activity a) {
        super(a);
        ui = new Ui(a);
        prefs = new Prefs(a);
        rows = ui.column();
        setOrientation(VERTICAL);
        setLayoutDirection(LAYOUT_DIRECTION_RTL);
    }

    /** Shows what is stored now; other windows may have changed it. */
    void refresh() {
        removeAllViews();
        rows.removeAllViews();
        held = null;
        boolean any = prefs.mode() == Prefs.ANY_IMAGE;
        TextView way = ui.secondary(any ? "أي صورة" : "بالترتيب", v -> {
            prefs.mode(any ? Prefs.PLAN : Prefs.ANY_IMAGE);
            changed();
        });
        ui.row(this, "طريقة العمل", any ? "يضغط أي صورة محفوظة فور ظهورها" : "خطوة بعد خطوة", way, ui.dp(112));
        List<Step> steps = prefs.steps();
        if (!any) {
            if (steps.isEmpty()) {
                addView(ui.text("الخطة فارغة. اضغط «إضافة» في اللوحة العائمة، وأضف الخطوات بالترتيب.",
                        14, Ui.REGULAR, Ui.PEWTER), Ui.wide(ui.dp(8)));
            }
            for (int i = 0; i < steps.size(); i++) {
                LinearLayout item = ui.column();
                item.addView(ui.divider());
                item.addView(step(steps, i));
                rows.addView(item);
            }
            addView(rows, new LayoutParams(-1, -2));
        }
        showImages(any, steps);
        List<File> loading = Templates.files(getContext(), Templates.LOADING);
        if (loading.isEmpty()) return;
        addView(ui.label("يتوقف كلما ظهرت، ثم يكمل"), Ui.wide(ui.dp(24)));
        for (File f : loading) addView(saved(f, "Loading"));
    }

    /** Images that are pressed in any order. They must never seem lost, whichever way is chosen. */
    private void showImages(boolean any, List<Step> steps) {
        List<File> images = Templates.files(getContext(), Templates.IMAGES);
        if (any) {
            if (images.isEmpty()) {
                addView(ui.text("لا توجد صور بعد. اضغط «إضافة» ثم «صورة».", 14, Ui.REGULAR, Ui.PEWTER), Ui.wide(ui.dp(8)));
            }
            for (int i = 0; i < images.size(); i++) {
                addView(ui.divider());
                addView(saved(images.get(i), "صورة " + (i + 1)));
            }
            if (!steps.isEmpty()) {
                addView(ui.text("خطوات الخطة محفوظة (" + steps.size() + ")، وتعود عندما تختار «بالترتيب».",
                        12, Ui.REGULAR, Ui.PEWTER), Ui.wide(ui.dp(16)));
            }
        } else if (!images.isEmpty()) {
            addView(ui.divider());
            ui.row(this, "صور خارج الخطة: " + images.size(), "حُفظت لطريقة «أي صورة»",
                    ui.secondary("أضفها", v -> {
                        for (File f : images) {
                            Step s = Step.of(Step.IMAGE);
                            s.image = f.getName();
                            s.steady = prefs.steady();
                            if (f.renameTo(Templates.file(getContext(), Templates.STEPS, s.image))) steps.add(s);
                        }
                        prefs.steps(steps);
                        changed();
                    }), ui.dp(112));
        }
    }

    /** A picture with its name and a way to delete it. */
    private View saved(File f, String name) {
        LinearLayout r = new LinearLayout(getContext());
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, ui.dp(8), 0, ui.dp(8));
        r.addView(picture(ui, f), new LayoutParams(ui.dp(96), ui.dp(48)));
        TextView t = ui.text(name, 15, Ui.REGULAR, Ui.ALABASTER);
        t.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        r.addView(t, new LayoutParams(0, -2, 1));
        TextView delete = ui.quiet("حذف", null);
        delete.setOnClickListener(v -> ui.confirmOnButton(delete, "تأكيد؟", () -> {
            f.delete();
            changed();
        }));
        r.addView(delete);
        return r;
    }

    private View step(List<Step> steps, int i) {
        Step s = steps.get(i);
        LinearLayout r = new LinearLayout(getContext());
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(ui.dp(64));
        TextView n = ui.text(String.valueOf(i + 1), 20, Ui.LIGHT, Ui.PEWTER);
        n.setTag("number");
        r.addView(n, new LayoutParams(ui.dp(28), -2));
        if (s.type == Step.IMAGE || s.type == Step.TROOPS) {
            r.addView(picture(ui, Templates.file(getContext(), Templates.STEPS, s.image)),
                    new LayoutParams(ui.dp(48), ui.dp(40)));
        } else {
            ImageView icon = new ImageView(getContext());
            icon.setImageResource(ICONS[s.type]);
            icon.setColorFilter(Ui.ALABASTER);
            icon.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8));
            r.addView(icon, new LayoutParams(ui.dp(48), ui.dp(40)));
        }
        LinearLayout words = ui.column();
        words.setPadding(ui.dp(12), ui.dp(10), ui.dp(8), ui.dp(10));
        words.addView(ui.text(NAMES[s.type], 15, Ui.REGULAR, Ui.ALABASTER));
        words.addView(ui.text(note(s), 12, Ui.REGULAR, Ui.PEWTER));
        r.addView(words, new LayoutParams(0, -2, 1));
        if (steps.size() > 1) r.addView(grip(steps, i));
        r.setOnClickListener(v -> getContext().startActivity(
                new Intent(getContext(), StepActivity.class).putExtra(StepActivity.INDEX, i)));
        r.setOnLongClickListener(v -> {
            hold(i);
            return true;
        });
        Ui.detent(r);
        return r;
    }

    // ---- Changing the order: drag by the grip at once, or by the whole row after a long press ----

    @SuppressLint("ClickableViewAccessibility")
    private View grip(List<Step> steps, int i) {
        ImageView b = new ImageView(getContext());
        b.setImageResource(R.drawable.ic_grip);
        b.setColorFilter(Ui.PEWTER);
        b.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12));
        b.setContentDescription("نقل الخطوة " + (i + 1));
        b.setLayoutParams(new LayoutParams(ui.dp(48), ui.dp(56)));
        b.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) hold(i);
            return true;
        });
        // Dragging is impossible with a screen reader, so it offers these instead.
        b.setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View v, AccessibilityNodeInfo n) {
                super.onInitializeAccessibilityNodeInfo(v, n);
                if (i > 0) n.addAction(new AccessibilityNodeInfo.AccessibilityAction(R.id.move_up, "تقديم"));
                if (i < steps.size() - 1) n.addAction(new AccessibilityNodeInfo.AccessibilityAction(R.id.move_down, "تأخير"));
            }

            @Override
            public boolean performAccessibilityAction(View v, int action, Bundle args) {
                if (action != R.id.move_up && action != R.id.move_down) return super.performAccessibilityAction(v, action, args);
                move(i, action == R.id.move_up ? i - 1 : i + 1);
                changed();
                return true;
            }
        });
        return b;
    }

    private void move(int from, int to) {
        List<Step> steps = prefs.steps();
        if (from >= steps.size() || to < 0 || to >= steps.size()) return;
        steps.add(to, steps.remove(from));
        prefs.steps(steps);
    }

    private void hold(int i) {
        if (held != null || rows.getChildCount() < 2) return;
        held = rows.getChildAt(i);
        from = to = i;
        released = false;
        start = finger + scrolled();
        held.setBackground(ui.surface(0xFF1D2026, 14));
        held.setTranslationZ(ui.dp(1));
        getParent().requestDisallowInterceptTouchEvent(true);
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        postOnAnimation(this::scrollAlong);
    }

    /** While a step is held, all of the finger's movement belongs to it. */
    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        finger = e.getRawY();
        if (held == null) return super.dispatchTouchEvent(e);
        if (released) return true;
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_MOVE) {
            follow();
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            MotionEvent c = MotionEvent.obtain(e);
            c.setAction(MotionEvent.ACTION_CANCEL); // so that the row doesn't take this for a click
            super.dispatchTouchEvent(c);
            c.recycle();
            release(a == MotionEvent.ACTION_UP);
        }
        return true;
    }

    /** Puts the held step under the finger and lets the others make room. */
    private void follow() {
        float top = held.getTop(), low = -top, high = rows.getHeight() - held.getBottom();
        float by = Math.max(low, Math.min(high, finger + scrolled() - start));
        held.setTranslationY(by);
        int now = from;
        for (int i = 0; i < rows.getChildCount(); i++) {
            View v = rows.getChildAt(i);
            float middle = (v.getTop() + v.getBottom()) / 2f;
            if (i > from && held.getBottom() + by > middle) now = i;
            if (i < from && top + by < middle) now = Math.min(now, i);
        }
        if (now == to) return;
        to = now;
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        for (int i = 0; i < rows.getChildCount(); i++) {
            View v = rows.getChildAt(i);
            int place = i == from ? to : i > from && i <= to ? i - 1 : i < from && i >= to ? i + 1 : i;
            ((TextView) v.findViewWithTag("number")).setText(String.valueOf(place + 1));
            if (v != held) v.animate().translationY((place - i) * held.getHeight()).setDuration(160).setInterpolator(Ui.SETTLE);
        }
    }

    private void release(boolean keep) {
        released = true;
        if (!keep) to = from;
        float rest = 0;
        for (int i = from + 1; i <= to; i++) rest += rows.getChildAt(i).getHeight();
        for (int i = to; i < from; i++) rest -= rows.getChildAt(i).getHeight();
        if (from != to) move(from, to); // stored now, even if the window closes before the row has settled
        View v = held;
        v.animate().translationY(rest).setDuration(140).setInterpolator(Ui.SETTLE);
        postDelayed(() -> {
            if (held == v) changed();
        }, 150);
    }

    /** Scrolls the page while the finger rests near its top or bottom edge. */
    private void scrollAlong() {
        if (held == null || released) return;
        ScrollView s = page();
        if (s != null) {
            int[] at = new int[2];
            s.getLocationOnScreen(at);
            int edge = ui.dp(64), before = s.getScrollY();
            if (finger < at[1] + edge) s.scrollBy(0, -ui.dp(6));
            else if (finger > at[1] + s.getHeight() - edge) s.scrollBy(0, ui.dp(6));
            if (s.getScrollY() != before) follow();
        }
        postOnAnimation(this::scrollAlong);
    }

    private int scrolled() {
        ScrollView s = page();
        return s == null ? 0 : s.getScrollY();
    }

    private ScrollView page() {
        ViewParent p = getParent();
        while (p != null && !(p instanceof ScrollView)) p = p.getParent();
        return (ScrollView) p;
    }

    private void changed() {
        if (ClickService.instance != null) ClickService.instance.reload();
        refresh();
    }

    private String note(Step s) {
        StringBuilder b = new StringBuilder();
        if (s.type == Step.TAP) b.append(s.count == 1 ? "ضغطة واحدة" : "الضغطات " + s.count);
        if (s.type == Step.IMAGE) b.append(s.count == 1 ? "ينتظرها ثم يضغطها" : "ينتظرها ثم يضغطها " + s.count);
        if (s.type == Step.TROOPS) b.append("في المكان المسموح حتى ينتهي");
        if (s.type == Step.LOADING) b.append("حتى تظهر وتنتهي");
        if (s.type == Step.NUMBERS) {
            for (Rule r : prefs.rules()) b.append(b.length() == 0 ? "" : " · ").append(Numbers.show(r.min));
            b.append(" فأكثر");
        }
        if (s.wait > 0) b.append(" · ثم انتظار ").append(seconds(s.wait));
        return b.toString();
    }

    private static String seconds(int ms) {
        return ms % 1000 == 0 ? ms / 1000 + " ث" : ms / 1000.0 + " ث";
    }

    static ImageView picture(Ui ui, File f) {
        ImageView v = new ImageView(ui.c);
        v.setImageBitmap(BitmapFactory.decodeFile(f.getPath()));
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setPadding(ui.dp(5), ui.dp(5), ui.dp(5), ui.dp(5));
        v.setBackground(ui.surface(Ui.WELL, 10));
        return v;
    }
}
