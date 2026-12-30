package com.fastclick.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.WindowManager.LayoutParams;
import android.view.accessibility.AccessibilityEvent;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.fastclick.app.Sequence.Tap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;

/** The floating panel, the click targets, and the engine that performs the clicks. */
public class ClickService extends AccessibilityService {
    static ClickService instance;
    /** Lets an open settings screen know that the service has just been enabled. */
    static Runnable onConnected;

    private static final int BATCH_MS = 100, IDLE_MS = 100, WATCHDOG_MS = 3000, CANCELLED = -1;

    private final Handler main = new Handler(Looper.getMainLooper());
    /** The buttons to click, and their circles on the screen, in the same order. */
    private final List<Step> steps = new ArrayList<>();
    private final List<TextView> targets = new ArrayList<>();
    private Handler scanner;
    private HandlerThread scanThread;
    private WindowManager wm;
    private Prefs prefs;
    private float density;
    private Ui ui;

    private LinearLayout panel;
    private TextView handle;
    private LinearLayout play, mode, add, remove, files, settings, close;
    private CropView crop;
    private boolean covered;

    /** Changes on every start and stop, so callbacks from an older run are ignored. */
    private volatile int run;
    private volatile boolean running;
    private int clicks;
    private String progress = "";
    /** Time spent recognising images in this run, shown to the user when it stops. */
    private volatile long scanNanos;
    private volatile int scans;

    // ---- Lifecycle ----

    @Override
    protected void onServiceConnected() {
        instance = this;
        prefs = new Prefs(this);
        wm = getSystemService(WindowManager.class);
        density = getResources().getDisplayMetrics().density;
        ui = new Ui(this);
        scanThread = new HandlerThread("scanner");
        scanThread.start();
        scanner = new Handler(scanThread.getLooper());
        buildPanel();
        reload();
        if (onConnected != null) onConnected.run();
    }

    @Override
    public boolean onUnbind(Intent i) {
        stop(null);
        instance = null;
        closeCrop();
        clearTargets();
        if (panel != null) wm.removeView(panel);
        panel = null;
        if (scanThread != null) scanThread.quitSafely();
        stopService(new Intent(this, CaptureService.class));
        return super.onUnbind(i);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}

    @Override public void onInterrupt() {}

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (panel == null) return;
        stop(null);
        closeCrop();
        float now = getResources().getDisplayMetrics().density;
        if (now != density) {
            density = now;
            ui = new Ui(this);
            wm.removeView(panel);
            buildPanel();
        }
        Point s = CaptureService.screenSize(this);
        for (int i = 0; i < targets.size(); i++) {
            LayoutParams p = (LayoutParams) targets.get(i).getLayoutParams();
            p.x = steps.get(i).x - p.width / 2;
            p.y = steps.get(i).y - p.height / 2;
            moveInside(targets.get(i), s);
        }
        moveInside(panel, s);
        refresh();
    }

    /** Volume-down is an emergency stop: it works even when clicks land everywhere. */
    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        if (running && e.getKeyCode() == KeyEvent.KEYCODE_VOLUME_DOWN && e.getAction() == KeyEvent.ACTION_DOWN) {
            stop("تم الإيقاف");
            return true;
        }
        return false;
    }

    // ---- Floating panel ----

    private LayoutParams overlay(int w, int h, int x, int y) {
        LayoutParams p = new LayoutParams(w, h, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                LayoutParams.FLAG_NOT_FOCUSABLE | LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.x = x;
        p.y = y;
        if (Build.VERSION.SDK_INT >= 30) {
            p.layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        } else if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return p;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void buildPanel() {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setBackground(ui.surface(Ui.GLASS, 26));
        panel.setPadding(0, 0, 0, ui.dp(8));

        handle = new TextView(this) {
            private final Paint grip = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas c) {
                super.onDraw(c);
                if (getText().length() > 0) return;
                grip.setColor(0xFF55575C);
                grip.setStrokeWidth(ui.dp(2));
                grip.setStrokeCap(Paint.Cap.ROUND);
                float x = getWidth() / 2f, y = getHeight() / 2f;
                c.drawLine(x - ui.dp(8), y, x + ui.dp(8), y, grip);
            }
        };
        handle.setGravity(Gravity.CENTER);
        handle.setTextColor(Ui.ALABASTER);
        handle.setTextSize(11);
        handle.setTypeface(ui.face(Ui.MEDIUM));
        handle.setFontFeatureSettings("tnum");
        handle.setIncludeFontPadding(false);
        handle.setMinHeight(ui.dp(26));
        handle.setContentDescription("نقل اللوحة");
        panel.addView(handle, new LinearLayout.LayoutParams(ui.dp(52), -2));
        play = button(R.drawable.ic_play, "تشغيل", null);
        // React on touch-down: very fast clicks can cancel a finger's touch before it lifts.
        play.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                if (running) stop(null); else start();
            }
            return true;
        });
        mode = button(R.drawable.ic_point, "نقاط", v -> {
            prefs.imageMode(!prefs.imageMode());
            refresh();
            toast(prefs.imageMode() ? "الوضع: اضغط على الصورة إذا ظهرت" : "الوضع: اضغط على النقاط");
        });
        add = button(R.drawable.ic_add, "إضافة", v -> {
            if (prefs.imageMode()) {
                withCapture(this::beginCrop);
            } else {
                Point s = CaptureService.screenSize(this);
                int shift = targets.size() % 5 * ui.dp(56);
                steps.add(new Step(s.x / 2, s.y / 3 + shift));
                addTarget(steps.size() - 1);
                prefs.steps(steps);
                if (steps.size() == 1) toast("اسحب الدائرة لنقلها، واضغط عليها لتعديل إعداداتها");
            }
        });
        remove = button(R.drawable.ic_remove, "حذف", v -> {
            if (targets.isEmpty()) return;
            wm.removeView(targets.remove(targets.size() - 1));
            steps.remove(steps.size() - 1);
            prefs.steps(steps);
        });
        files = button(R.drawable.ic_files, "ملفات", v -> startActivity(
                new Intent(this, FilesActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        settings = button(R.drawable.ic_settings, "إعدادات", v -> startActivity(
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        close = button(R.drawable.ic_close, "إخفاء", v -> showPanel(false));
        LayoutParams p = overlay(-2, -2, ui.dp(8), ui.dp(140));
        makeDraggable(handle, panel, p, () -> {}, () -> {});
        // The panel grows back when clicking stops; keep all of its buttons reachable.
        panel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) {
                main.post(() -> {
                    if (v == panel) moveInside(v, CaptureService.screenSize(this));
                });
            }
        });
        wm.addView(panel, p);
    }

    private LinearLayout button(int icon, String label, View.OnClickListener click) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        ImageView i = new ImageView(this);
        i.setImageResource(icon);
        i.setColorFilter(Ui.ALABASTER);
        b.addView(i, new LinearLayout.LayoutParams(ui.dp(22), ui.dp(22)));
        TextView t = ui.text(label, 9.5f, Ui.MEDIUM, Ui.PEWTER);
        t.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        t.setIncludeFontPadding(false);
        b.addView(t, new LinearLayout.LayoutParams(-1, -2));
        b.setContentDescription(label);
        if (click != null) {
            b.setOnClickListener(click);
            Ui.detent(b);
        }
        panel.addView(b, new LinearLayout.LayoutParams(ui.dp(52), ui.dp(44)));
        return b;
    }

    private static void look(LinearLayout b, int icon, String label, int tint) {
        ((ImageView) b.getChildAt(0)).setImageResource(icon);
        ((ImageView) b.getChildAt(0)).setColorFilter(tint);
        ((TextView) b.getChildAt(1)).setText(label);
        b.setContentDescription(label);
    }

    /** Brings every overlay in line with the current state. */
    private void refresh() {
        if (panel == null) return;
        boolean image = prefs.imageMode(), show = prefs.panelVisible() && crop == null && !covered;
        panel.setVisibility(show ? View.VISIBLE : View.GONE);
        look(play, running ? R.drawable.ic_stop : R.drawable.ic_play, running ? "إيقاف" : "تشغيل",
                Ui.CHAMPAGNE);
        look(mode, image ? R.drawable.ic_image : R.drawable.ic_point, image ? "صورة" : "نقاط", Ui.ALABASTER);
        int idle = running ? View.GONE : View.VISIBLE;
        for (View b : new View[] {mode, add, settings, close}) b.setVisibility(idle);
        remove.setVisibility(running || image ? View.GONE : View.VISIBLE);
        files.setVisibility(running || image ? View.GONE : View.VISIBLE);
        handle.setText(running ? clicks + progress : "");
        handle.setPadding(0, running ? ui.dp(12) : 0, 0, running ? ui.dp(4) : 0);
        for (TextView t : targets) {
            t.setVisibility(show && !image ? View.VISIBLE : View.GONE);
            t.setAlpha(running ? 0.35f : 1);
            // Targets must let the clicks through to the app below.
            LayoutParams p = (LayoutParams) t.getLayoutParams();
            p.flags = running ? p.flags | LayoutParams.FLAG_NOT_TOUCHABLE : p.flags & ~LayoutParams.FLAG_NOT_TOUCHABLE;
            wm.updateViewLayout(t, p);
        }
    }

    void showPanel(boolean show) {
        prefs.panelVisible(show);
        if (!show) {
            stop(null);
            stopService(new Intent(this, CaptureService.class));
        }
        refresh();
    }

    /** Hides the overlays while one of this app's own windows is open. */
    void covered(boolean on) {
        if (on) stop(null);
        covered = on;
        refresh();
    }

    /** Shows the buttons as they are stored now. */
    void reload() {
        if (panel == null) return;
        stop(null);
        clearTargets();
        steps.addAll(prefs.steps());
        for (int i = 0; i < steps.size(); i++) addTarget(i);
        refresh();
    }

    private void clearTargets() {
        for (View t : targets) wm.removeView(t);
        targets.clear();
        steps.clear();
    }

    @SuppressLint("ClickableViewAccessibility")
    private void makeDraggable(View grip, View window, LayoutParams p, Runnable moved, Runnable tapped) {
        float[] from = new float[2], down = new float[2];
        boolean[] dragging = new boolean[1];
        int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        grip.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                from[0] = p.x - e.getRawX();
                from[1] = p.y - e.getRawY();
                down[0] = e.getRawX();
                down[1] = e.getRawY();
                dragging[0] = false;
            } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                if (Math.hypot(e.getRawX() - down[0], e.getRawY() - down[1]) > slop) dragging[0] = true;
                if (!dragging[0]) return true;
                p.x = Math.round(from[0] + e.getRawX());
                p.y = Math.round(from[1] + e.getRawY());
                moveInside(window, CaptureService.screenSize(this));
            } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                (dragging[0] ? moved : tapped).run();
            }
            return true;
        });
    }

    /** Applies a window's position: the panel stays fully visible, a target keeps its centre on the screen. */
    private void moveInside(View window, Point screen) {
        LayoutParams p = (LayoutParams) window.getLayoutParams();
        int w = window.getWidth(), h = window.getHeight();
        if (window == panel) {
            p.x = Math.max(0, Math.min(screen.x - w, p.x));
            p.y = Math.max(0, Math.min(screen.y - h, p.y));
        } else {
            p.x = Math.max(-w / 2, Math.min(screen.x - 1 - w / 2, p.x));
            p.y = Math.max(-h / 2, Math.min(screen.y - 1 - h / 2, p.y));
        }
        wm.updateViewLayout(window, p);
    }

    private void addTarget(int i) {
        Step s = steps.get(i);
        TextView t = new TextView(this);
        t.setText(String.valueOf(i + 1));
        t.setTextColor(Ui.ALABASTER);
        t.setTextSize(16);
        t.setTypeface(ui.face(Ui.MEDIUM));
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER);
        t.setContentDescription("الزر " + (i + 1));
        // Dark glass with a bright rim stays visible on any app, light or dark.
        t.setBackground(new Surface(0xB307080A, ui.dp(23), ui.dp(1.5f), 0xFFF4F1EC, 0x80F4F1EC));
        int size = ui.dp(46);
        LayoutParams p = overlay(size, size, s.x - size / 2, s.y - size / 2);
        makeDraggable(t, t, p, () -> {
            s.x = p.x + size / 2;
            s.y = p.y + size / 2;
            prefs.steps(steps);
        }, () -> startActivity(new Intent(this, StepActivity.class)
                .putExtra(StepActivity.INDEX, i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        targets.add(t);
        wm.addView(t, p);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // ---- Choosing an image ----

    private void withCapture(Runnable action) {
        if (CaptureService.active()) {
            action.run();
            return;
        }
        CaptureService.whenReady = action;
        startActivity(new Intent(this, ProjectionActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void beginCrop() {
        if (panel == null || crop != null) return;
        panel.setVisibility(View.GONE);
        CaptureService.takeFrame(); // drop the frame that still shows the panel
        main.postDelayed(() -> {
            Bitmap shot = CaptureService.takeFrame();
            if (panel == null) return;
            if (shot == null) {
                refresh();
                toast("تعذر التقاط الشاشة، حاول مرة أخرى");
                return;
            }
            crop = new CropView(this, shot, this::finishCrop);
            wm.addView(crop, overlay(-1, -1, 0, 0));
        }, 400);
    }

    private void finishCrop(Bitmap part) {
        closeCrop();
        refresh();
        if (part == null) return;
        try {
            Templates.save(this, part);
            toast("تم حفظ الصورة. اضغط تشغيل");
        } catch (java.io.IOException e) {
            toast("تعذر حفظ الصورة");
        }
    }

    private void closeCrop() {
        if (crop != null) wm.removeView(crop);
        crop = null;
    }

    // ---- Click engine ----

    private void start() {
        if (prefs.imageMode()) {
            if (Templates.files(this).isEmpty()) {
                toast("أضف صورة أولاً بزر الإضافة");
                return;
            }
            withCapture(() -> {
                if (panel == null || running) return;
                int id = begin();
                scanner.post(() -> watch(id));
            });
            return;
        }
        if (steps.isEmpty()) {
            toast("أضف نقطة أولاً بزر الإضافة");
            return;
        }
        if (steps.stream().allMatch(s -> onPanel(new Point(s.x, s.y)))) {
            toast("أبعد اللوحة عن النقاط");
            return;
        }
        int id = begin();
        Sequence q = new Sequence(new ArrayList<>(steps), prefs.rounds(), prefs.interval());
        // Give the targets a moment to become transparent to touches.
        main.postDelayed(() -> clickNext(id, q), 150);
    }

    private int begin() {
        running = true;
        clicks = scans = 0;
        progress = "";
        scanNanos = 0;
        refresh();
        return ++run;
    }

    private void stop(String message) {
        run++;
        if (!running) return;
        running = false;
        refresh();
        String speed = scans == 0 ? null : String.format(Locale.US,
                "سرعة التعرف على هاتفك: %.0f مللي ثانية", scanNanos / 1e6 / scans);
        if (message != null) toast(speed == null ? message : message + "\n" + speed);
        else if (speed != null) toast(speed);
    }

    private void clickNext(int id, Sequence q) {
        if (id != run) return;
        if (q.finished()) {
            stop("اكتملت الدورات: " + q.round());
            return;
        }
        progress = "\nدورة " + q.round() + (prefs.rounds() > 0 ? "/" + prefs.rounds() : "");
        handle.setText(clicks + progress);
        long now = SystemClock.uptimeMillis();
        List<Tap> taps = q.next(BATCH_MS, GestureDescription.getMaxStrokeCount());
        taps.removeIf(t -> onPanel(new Point(t.x, t.y)));
        // Don't make the user sit through the last button's wait when nothing follows it.
        long due = q.finished() ? now : now + q.duration();
        clickBatch(id, taps, () -> main.postAtTime(() -> clickNext(id, q), due));
    }

    private void clickBatch(int id, List<Tap> taps, Runnable next) {
        if (id != run) return;
        if (taps.isEmpty()) {
            next.run();
            return;
        }
        tap(id, taps, result -> {
            // A finger on the screen cancels clicks. Repeat a single one so the sequence stays exact.
            if (result == CANCELLED && taps.size() == 1) main.postDelayed(() -> clickBatch(id, taps, next), 50);
            else next.run();
        });
    }

    /** Clicks on the panel itself would press its own buttons. */
    private boolean onPanel(Point p) {
        int[] at = new int[2];
        panel.getLocationOnScreen(at);
        return new Rect(at[0], at[1], at[0] + panel.getWidth(), at[1] + panel.getHeight()).contains(p.x, p.y);
    }

    /** Performs the taps, then passes on how many were done, or CANCELLED. Main thread only. */
    private void tap(int id, List<Tap> taps, IntConsumer next) {
        int limit = prefs.limit();
        List<Tap> todo = limit > 0 && taps.size() > limit - clicks ? taps.subList(0, limit - clicks) : taps;
        GestureDescription.Builder g = new GestureDescription.Builder();
        int first = todo.get(0).at;
        for (Tap t : todo) {
            Path path = new Path();
            path.moveTo(Math.max(0, t.x), Math.max(0, t.y));
            g.addStroke(new GestureDescription.StrokeDescription(path, t.at - first, t.press));
        }
        boolean[] finished = new boolean[1];
        IntConsumer end = result -> {
            if (finished[0]) return;
            finished[0] = true;
            if (id != run) return;
            clicks += Math.max(0, result);
            handle.setText(clicks + progress);
            if (limit > 0 && clicks >= limit) stop("اكتمل العدد: " + clicks);
            else next.accept(result);
        };
        boolean sent = dispatchGesture(g.build(), new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription d) {
                end.accept(todo.size());
            }

            @Override
            public void onCancelled(GestureDescription d) {
                end.accept(CANCELLED);
            }
        }, main);
        // Some phones occasionally never report back; don't get stuck.
        main.postDelayed(() -> end.accept(0), sent ? WATCHDOG_MS : 100);
    }

    /**
     * Watches the screen until this run ends. Scanner thread only; wakes the moment the screen changes.
     * An image that stays in place is pressed again only after the chosen wait, but one that appears
     * somewhere else is pressed immediately.
     */
    private void watch(int id) {
        List<ImageMatcher.Picture> images = Templates.load(this);
        ImageMatcher.Match[] seen = new ImageMatcher.Match[images.size()];
        ImageMatcher.Match[] last = new ImageMatcher.Match[images.size()];
        Point[] pressed = new Point[images.size()];
        long[] pressedAt = new long[images.size()];
        boolean[] checked = new boolean[images.size()]; // whether seen[i] is about the current screen
        ImageMatcher.Picture screen = null;
        long pause = IDLE_MS;
        while (id == run) {
            if (!CaptureService.active()) {
                main.post(() -> {
                    if (id == run) stop("توقف عرض الشاشة");
                });
                return;
            }
            ImageMatcher.Picture frame = CaptureService.awaitFrame(screen, pause);
            // The picture is known to match the screen at this moment; searching it takes time.
            long current = SystemClock.uptimeMillis();
            if (frame != null) {
                screen = frame;
                Arrays.fill(checked, false);
            }
            if (screen == null) continue;
            pause = IDLE_MS;
            for (int i = 0; i < images.size() && id == run; i++) {
                ImageMatcher.Picture t = images.get(i);
                // On an unchanged screen, whatever was found before is still there.
                if (!checked[i]) {
                    long started = SystemClock.elapsedRealtimeNanos();
                    checked[i] = true;
                    seen[i] = ImageMatcher.find(screen, t, prefs.similarity() / 100.0, last[i]);
                    if (seen[i] != null) last[i] = seen[i];
                    scanNanos += SystemClock.elapsedRealtimeNanos() - started;
                    scans++;
                }
                ImageMatcher.Match m = seen[i];
                if (m == null) continue;
                Point p = new Point(m.x + t.w / 2, m.y + t.h / 2);
                // Compare with every image's press: two saved images may show the same button.
                long left = 0;
                for (int j = 0; j < pressed.length; j++) {
                    if (pressed[j] != null && Math.abs(p.x - pressed[j].x) < t.w / 2
                            && Math.abs(p.y - pressed[j].y) < t.h / 2) {
                        left = Math.max(left, pressedAt[j] + prefs.imageWait() - current);
                    }
                }
                if (left > 0) {
                    pause = Math.min(pause, left);
                    continue;
                }
                if (press(id, p)) {
                    pressed[i] = p;
                    pressedAt[i] = SystemClock.uptimeMillis();
                    pause = 1;
                    break; // the press may have changed the screen, so look again
                }
            }
        }
    }

    /** Presses one point and waits for the press to finish. False when it could not be pressed. */
    private boolean press(int id, Point p) {
        CountDownLatch done = new CountDownLatch(1);
        boolean[] ok = new boolean[1];
        main.post(() -> {
            if (id != run || onPanel(p)) {
                done.countDown();
                return;
            }
            tap(id, Collections.singletonList(new Tap(p.x, p.y, 0, 25)), result -> {
                ok[0] = result > 0;
                done.countDown();
            });
        });
        try {
            while (id == run && !done.await(50, TimeUnit.MILLISECONDS)) {}
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return ok[0];
    }
}
