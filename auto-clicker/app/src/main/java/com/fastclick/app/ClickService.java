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
import android.os.VibrationEffect;
import android.os.Vibrator;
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
import java.util.function.Supplier;

/** The floating panel, the click targets, and the engine that performs the clicks. */
public class ClickService extends AccessibilityService {
    static ClickService instance;
    /** Lets an open settings screen know that the service has just been enabled. */
    static Runnable onConnected;

    private static final int BATCH_MS = 100, IDLE_MS = 100, WATCHDOG_MS = 3000, CANCELLED = -1,
            STEADY_MS = 150;

    private final Handler main = new Handler(Looper.getMainLooper());
    /** The buttons to click, and their circles on the screen, in the same order. */
    private final List<Step> steps = new ArrayList<>();
    private final List<TextView> targets = new ArrayList<>();
    /** Numbers mode: buttons that search further, and the places where the numbers are. */
    private final List<Step> search = new ArrayList<>();
    private final List<TextView> searchTargets = new ArrayList<>();
    private final List<Rule> rules = new ArrayList<>();
    private final List<TextView> ruleViews = new ArrayList<>();
    private NumberReader reader; // scanner thread only
    private Handler scanner;
    private HandlerThread scanThread;
    private WindowManager wm;
    private Prefs prefs;
    private float density;
    private Ui ui;

    private LinearLayout panel;
    private TextView handle;
    private LinearLayout play, mode, number, add, work, remove, files, settings, close;
    private CropView crop;
    private boolean covered;

    /** Changes on every start and stop, so callbacks from an older run are ignored. */
    private volatile int run;
    private volatile boolean running;
    /** Running, but still waiting for the right numbers. */
    private boolean searching;
    private volatile long[] lastRead;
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
        if (scanThread != null) {
            scanner.post(() -> {
                if (reader != null) reader.close();
                reader = null;
            });
            scanThread.quitSafely();
        }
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
        replace(steps, targets, s);
        replace(search, searchTargets, s);
        moveInside(panel, s);
        refresh();
    }

    /** Puts circles back where they belong after the screen turned. */
    private void replace(List<Step> list, List<TextView> views, Point screen) {
        for (int i = 0; i < views.size(); i++) {
            LayoutParams p = (LayoutParams) views.get(i).getLayoutParams();
            p.x = list.get(i).x - p.width / 2;
            p.y = list.get(i).y - p.height / 2;
            moveInside(views.get(i), screen);
        }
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
            prefs.mode((prefs.mode() + 1) % 3);
            refresh();
            toast(new String[] {"الوضع: اضغط على النقاط", "الوضع: اضغط على الصورة إذا ظهرت",
                    "الوضع: ابحث حتى تكفي الأرقام، ثم اضغط الأزرار"}[prefs.mode()]);
        });
        number = button(R.drawable.ic_number, "رقم", v -> withCapture(() -> beginCrop("الرقم وحده", this::addNumber)));
        add = button(R.drawable.ic_add, "إضافة", v -> {
            if (prefs.mode() == Prefs.IMAGE) {
                withCapture(() -> beginCrop("الصورة", this::addImage));
            } else if (prefs.mode() == Prefs.NUMBERS) {
                Point s = CaptureService.screenSize(this);
                Step next = new Step(s.x / 2, s.y * 2 / 3);
                next.wait = 3000; // time for the next numbers to appear
                search.add(next);
                addTarget(search, searchTargets, search.size() - 1);
                prefs.search(search);
                toast("اسحب «ب" + search.size() + "» إلى زر البحث، واضغط عليه لتحديد مدة الانتظار");
            } else {
                addStep();
            }
        });
        work = button(R.drawable.ic_point, "زر عمل", v -> addStep());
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

    private void addStep() {
        Point s = CaptureService.screenSize(this);
        int shift = targets.size() % 5 * ui.dp(56);
        steps.add(new Step(s.x / 2, s.y / 3 + shift));
        addTarget(steps, targets, steps.size() - 1);
        prefs.steps(steps);
        if (steps.size() == 1) toast("اسحب الدائرة لنقلها، واضغط عليها لتعديل إعداداتها");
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
        int m = prefs.mode();
        boolean image = m == Prefs.IMAGE, numbers = m == Prefs.NUMBERS;
        boolean show = prefs.panelVisible() && crop == null && !covered;
        panel.setVisibility(show ? View.VISIBLE : View.GONE);
        look(play, running ? R.drawable.ic_stop : R.drawable.ic_play, running ? "إيقاف" : "تشغيل",
                Ui.CHAMPAGNE);
        look(mode, image ? R.drawable.ic_image : numbers ? R.drawable.ic_number : R.drawable.ic_point,
                image ? "صورة" : numbers ? "أرقام" : "نقاط", Ui.ALABASTER);
        look(number, R.drawable.ic_frame, "حدد رقم", Ui.ALABASTER);
        look(add, R.drawable.ic_add, numbers ? "زر بحث" : "إضافة", Ui.ALABASTER);
        int idle = running ? View.GONE : View.VISIBLE;
        for (View b : new View[] {mode, add, settings, close}) b.setVisibility(idle);
        number.setVisibility(running || !numbers ? View.GONE : View.VISIBLE);
        work.setVisibility(running || !numbers ? View.GONE : View.VISIBLE);
        remove.setVisibility(running || m != Prefs.POINTS ? View.GONE : View.VISIBLE);
        files.setVisibility(running || image ? View.GONE : View.VISIBLE);
        handle.setText(running ? clicks + progress : "");
        handle.setPadding(0, running ? ui.dp(12) : 0, 0, running ? ui.dp(4) : 0);
        // Nothing of ours may cover the numbers while they are being read.
        showTargets(targets, show && !image && !searching);
        showTargets(searchTargets, show && numbers && !running);
        for (View v : ruleViews) v.setVisibility(show && numbers && !running ? View.VISIBLE : View.GONE);
    }

    private void showTargets(List<TextView> views, boolean show) {
        for (TextView t : views) {
            t.setVisibility(show ? View.VISIBLE : View.GONE);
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
        search.addAll(prefs.search());
        rules.addAll(prefs.rules());
        for (int i = 0; i < rules.size(); i++) addRule(i);
        for (int i = 0; i < search.size(); i++) addTarget(search, searchTargets, i);
        for (int i = 0; i < steps.size(); i++) addTarget(steps, targets, i);
        refresh();
    }

    private void clearTargets() {
        for (List<TextView> views : Arrays.asList(targets, searchTargets, ruleViews)) {
            for (View v : views) wm.removeView(v);
            views.clear();
        }
        steps.clear();
        search.clear();
        rules.clear();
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

    /**
     * Outlines a number's place, with its minimum beside it. The minimum never covers any number's place:
     * a screenshot taken before it is hidden would otherwise read it as the number itself.
     */
    private void addRule(int i) {
        Rule r = rules.get(i);
        int edge = ui.dp(3), gap = ui.dp(4);
        Rect b = new Rect(r.box);
        b.inset(-edge, -edge);
        TextView frame = new TextView(this);
        frame.setBackground(new RuleFrame(ui));
        addRuleView(i, frame, b);

        TextView t = ui.text(Numbers.show(r.min) + "+", 11, Ui.MEDIUM, Ui.CHAMPAGNE);
        t.setTextDirection(View.TEXT_DIRECTION_LTR);
        t.setGravity(Gravity.CENTER);
        t.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
        t.setSingleLine();
        t.setIncludeFontPadding(false);
        t.setBackground(ui.surface(0xE607080A, 6));
        int w = Math.round(t.getPaint().measureText(t.getText().toString())) + ui.dp(16), h = ui.dp(24);
        Point s = CaptureService.screenSize(this);
        int y = b.centerY() - h / 2, x = b.centerX() - w / 2;
        int[][] places = {{b.right + gap, y}, {b.left - gap - w, y}, {x, b.bottom + gap}, {x, b.top - gap - h}};
        for (int[] at : places) {
            Rect p = new Rect(at[0], at[1], at[0] + w, at[1] + h);
            if (!new Rect(0, 0, s.x, s.y).contains(p)) continue;
            if (rules.stream().anyMatch(o -> Rect.intersects(p, o.box))) continue;
            addRuleView(i, t, p);
            return;
        }
    }

    private void addRuleView(int i, TextView v, Rect at) {
        v.setContentDescription("الرقم " + (i + 1));
        v.setOnClickListener(x -> startActivity(new Intent(this, NumberActivity.class)
                .putExtra(NumberActivity.INDEX, i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        ruleViews.add(v);
        wm.addView(v, overlay(at.width(), at.height(), at.left, at.top));
    }

    private void addTarget(List<Step> list, List<TextView> views, int i) {
        boolean searches = list == search;
        Step s = list.get(i);
        TextView t = new TextView(this);
        t.setText((searches ? "ب" : "") + (i + 1));
        t.setTextColor(searches ? Ui.CHAMPAGNE : Ui.ALABASTER);
        t.setTextSize(16);
        t.setTypeface(ui.face(Ui.MEDIUM));
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER);
        t.setContentDescription((searches ? "زر البحث " : "الزر ") + (i + 1));
        // Dark glass with a bright rim stays visible on any app, light or dark.
        t.setBackground(new Surface(0xB307080A, ui.dp(23), ui.dp(1.5f),
                searches ? Ui.CHAMPAGNE : Ui.ALABASTER, searches ? 0x80C9B89E : 0x80F4F1EC));
        int size = ui.dp(46);
        LayoutParams p = overlay(size, size, s.x - size / 2, s.y - size / 2);
        makeDraggable(t, t, p, () -> {
            s.x = p.x + size / 2;
            s.y = p.y + size / 2;
            if (searches) prefs.search(search); else prefs.steps(steps);
        }, () -> startActivity(new Intent(this, StepActivity.class)
                .putExtra(StepActivity.SEARCH, searches).putExtra(StepActivity.INDEX, i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        views.add(t);
        wm.addView(t, p);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // ---- Choosing an image or a number ----

    private void withCapture(Runnable action) {
        if (CaptureService.active()) {
            action.run();
            return;
        }
        CaptureService.whenReady = action;
        startActivity(new Intent(this, ProjectionActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private interface Chosen {
        void at(Bitmap shot, Rect box);
    }

    private void beginCrop(String what, Chosen chosen) {
        if (panel == null || crop != null) return;
        panel.setVisibility(View.GONE);
        for (List<TextView> views : Arrays.asList(targets, searchTargets, ruleViews)) {
            for (View v : views) v.setVisibility(View.GONE);
        }
        CaptureService.takeFrame(); // drop the frame that still shows the panel
        main.postDelayed(() -> {
            Bitmap shot = CaptureService.takeFrame();
            if (panel == null) return;
            if (shot == null) {
                refresh();
                toast("تعذر التقاط الشاشة، حاول مرة أخرى");
                return;
            }
            crop = new CropView(this, shot, what, box -> {
                closeCrop();
                refresh();
                if (box != null) chosen.at(shot, box);
            });
            wm.addView(crop, overlay(-1, -1, 0, 0));
        }, 700);
    }

    private void addNumber(Bitmap shot, Rect box) {
        scanner.post(() -> {
            if (reader == null) reader = new NumberReader();
            long read = reader.readSurely(Bitmap.createBitmap(shot, box.left, box.top, box.width(), box.height()));
            main.post(() -> startActivity(new Intent(this, NumberActivity.class)
                    .putExtra(NumberActivity.BOX, box).putExtra(NumberActivity.READ, read)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        });
    }

    private void addImage(Bitmap shot, Rect box) {
        try {
            Templates.save(this, Bitmap.createBitmap(shot, box.left, box.top, box.width(), box.height()));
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
        if (prefs.mode() == Prefs.NUMBERS) {
            startNumbers();
            return;
        }
        if (prefs.mode() == Prefs.IMAGE) {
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
        clickButtons(begin());
    }

    private void clickButtons(int id) {
        int rounds = prefs.rounds();
        Sequence q = new Sequence(new ArrayList<>(steps), rounds, prefs.interval());
        // Give the targets a moment to become transparent to touches.
        main.postDelayed(() -> clickNext(id, q,
                () -> "\nدورة " + q.round() + (rounds > 0 ? "/" + rounds : ""),
                // Don't make the user sit through the last button's wait when nothing follows it.
                false, () -> stop("اكتملت الدورات: " + q.round())), 150);
    }

    private int begin() {
        running = true;
        clicks = scans = 0;
        progress = "";
        lastRead = null;
        scanNanos = 0;
        refresh();
        return ++run;
    }

    private void stop(String message) {
        run++;
        if (!running) return;
        running = searching = false;
        refresh();
        if (message == null && lastRead != null) message = "آخر قراءة: " + showRead();
        String speed = scans == 0 ? null : String.format(Locale.US,
                "سرعة التعرف على هاتفك: %.0f مللي ثانية", scanNanos / 1e6 / scans);
        if (message != null) toast(speed == null ? message : message + "\n" + speed);
        else if (speed != null) toast(speed);
    }

    /** Clicks through a sequence, then runs done; waitAtEnd keeps the last button's wait. */
    private void clickNext(int id, Sequence q, Supplier<String> note, boolean waitAtEnd, Runnable done) {
        if (id != run) return;
        if (q.finished()) {
            done.run();
            return;
        }
        progress = note.get();
        handle.setText(clicks + progress);
        long now = SystemClock.uptimeMillis();
        List<Tap> taps = q.next(BATCH_MS, GestureDescription.getMaxStrokeCount());
        taps.removeIf(t -> onPanel(new Point(t.x, t.y)));
        long due = q.finished() && !waitAtEnd ? now : now + q.duration();
        clickBatch(id, taps, () -> main.postAtTime(() -> clickNext(id, q, note, waitAtEnd, done), due));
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
        int limit = searching ? 0 : prefs.limit(); // looking further doesn't use up the limit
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

    // ---- Numbers ----

    private void startNumbers() {
        if (rules.isEmpty()) {
            toast("حدد مكان رقم أولاً بزر «حدد رقم»");
            return;
        }
        withCapture(() -> {
            if (panel == null || running) return;
            int[] at = new int[2];
            panel.getLocationOnScreen(at);
            Rect p = new Rect(at[0], at[1], at[0] + panel.getWidth(), at[1] + panel.getHeight());
            if (rules.stream().anyMatch(r -> Rect.intersects(p, r.box))) {
                toast("أبعد اللوحة عن الأرقام");
                return;
            }
            if (!search.isEmpty() && search.stream().allMatch(s -> p.contains(s.x, s.y))) {
                toast("أبعد اللوحة عن أزرار البحث");
                return;
            }
            searching = true;
            int id = begin();
            progress = "\nبحث 1";
            handle.setText(clicks + progress);
            List<Rule> wanted = new ArrayList<>(rules);
            List<Step> next = new ArrayList<>(search);
            // Let our own circles and outlines leave the screen first.
            scanner.postDelayed(() -> hunt(id, wanted, next), 500);
        });
    }

    /** Reads the numbers and presses the search buttons until they are high enough. Scanner thread only. */
    private void hunt(int id, List<Rule> wanted, List<Step> next) {
        if (reader == null) reader = new NumberReader();
        ImageMatcher.Picture[] screen = new ImageMatcher.Picture[1];
        for (int round = 1; id == run; round++) {
            if (enough(id, wanted, screen)) {
                main.post(() -> found(id));
                return;
            }
            if (id != run || next.isEmpty()) continue; // without search buttons, just keep watching
            CountDownLatch done = new CountDownLatch(1);
            String note = "\nبحث " + (round + 1);
            main.post(() -> clickNext(id, new Sequence(next, 1, prefs.interval()), () -> note, true, done::countDown));
            await(id, done);
        }
    }

    /**
     * Whether the numbers now on the screen are high enough. A number counts once two readings agree. They
     * are taken moments apart, so values still counting up are not trusted, and each prepares the picture
     * differently, so one that is misread once is not simply misread again.
     */
    private boolean enough(int id, List<Rule> wanted, ImageMatcher.Picture[] screen) {
        long[] min = new long[wanted.size()], before = null, earlier = null;
        for (int i = 0; i < min.length; i++) min[i] = wanted.get(i).min;
        boolean any = prefs.anyNumber();
        long deadline = SystemClock.uptimeMillis() + prefs.readTime();
        int reads = 0, sinceChange = 0;
        while (id == run) {
            if (!CaptureService.active()) {
                main.post(() -> {
                    if (id == run) stop("توقف عرض الشاشة");
                });
                return false;
            }
            ImageMatcher.Picture frame = CaptureService.awaitFrame(screen[0], reads == 0 ? 0 : STEADY_MS);
            if (frame != null) {
                screen[0] = frame;
                sinceChange = 0;
            }
            // However slow the phone is, take enough readings before giving up.
            boolean late = SystemClock.uptimeMillis() > deadline;
            if (screen[0] == null) {
                if (late) return false;
                SystemClock.sleep(STEADY_MS);
                continue;
            }
            // More readings of the same picture than this would only repeat themselves.
            if (sinceChange > NumberReader.WAYS) {
                if (late) return false;
                continue;
            }
            long started = SystemClock.elapsedRealtimeNanos();
            long[] now = new long[min.length];
            for (int i = 0; i < now.length; i++) now[i] = reader.read(screen[0], wanted.get(i).box, reads);
            scanNanos += SystemClock.elapsedRealtimeNanos() - started;
            scans++;
            reads++;
            sinceChange++;
            lastRead = now;
            int verdict = Numbers.decide(Numbers.stable(now, before, earlier), min, any,
                    late && reads > NumberReader.WAYS);
            if (verdict != 0) return verdict > 0;
            earlier = before;
            before = now;
            if (frame != null) SystemClock.sleep(STEADY_MS);
        }
        return false;
    }

    private void found(int id) {
        if (id != run) return;
        searching = false;
        clicks = 0;
        Vibrator v = getSystemService(Vibrator.class);
        if (v != null) v.vibrate(VibrationEffect.createOneShot(300, VibrationEffect.DEFAULT_AMPLITUDE));
        String message = "وجدت المطلوب: " + showRead();
        if (steps.isEmpty()) {
            lastRead = null;
            stop(message);
            return;
        }
        toast(message);
        refresh();
        clickButtons(id);
    }

    private String showRead() {
        StringBuilder b = new StringBuilder();
        for (long v : lastRead) b.append(b.length() > 0 ? " · " : "").append(Numbers.show(v));
        return b.toString();
    }

    private void await(int id, CountDownLatch done) {
        try {
            while (id == run && !done.await(50, TimeUnit.MILLISECONDS)) {}
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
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
        await(id, done);
        return ok[0];
    }
}
