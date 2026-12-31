package com.fastclick.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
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
import com.fastclick.app.Sequence.Tap;
import android.provider.Settings;
import android.widget.Toast;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** The floating panel, the circles on the screen, and the engine that carries out the plan. */
public class ClickService extends AccessibilityService {
    static ClickService instance;
    /** Lets an open settings screen know that the service has just been enabled. */
    static Runnable onConnected;

    private static final int BATCH_MS = 100, IDLE_MS = 100, WATCHDOG_MS = 3000, CANCELLED = -1,
            STEADY_MS = 150, LOADING_SETTLE_MS = 400,
            /* The longest a game takes to show that a troop landed. */ LANDING_MS = 700;
    /** What the user can add. */
    static final int ADD_TAP = 0, ADD_IMAGE = 1, ADD_LOADING = 2, ADD_LOADING_STEP = 3, ADD_NUMBER = 4, ADD_SEARCH = 5, ADD_TROOPS = 6, ADD_ZONE = 7;

    private final Handler main = new Handler(Looper.getMainLooper());
    /** The plan, and the circles of its buttons; each circle's tag is its step. */
    private final List<Step> steps = new ArrayList<>();
    private final List<TextView> targets = new ArrayList<>();
    /** Buttons that search further, and the places where the numbers are. */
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
    private PanelStyle style;
    private TextView handle, bubble;
    private LinearLayout play, add, plan, files, tune, fold, shoot, cancel;
    private View line;
    /** Screen edges that the panel can belong to. */
    private static final int LEFT = 0, RIGHT = 1, TOP = 2, BOTTOM = 3;
    private int edge;
    /** Another edge just for this run, so that the panel is out of the way; or -1. */
    private int runEdge = -1;
    private boolean draggingPanel;
    private ValueAnimator gliding;
    private float fingerX, fingerY;
    private long startedAt;
    private CropView crop;
    private PickView pick;
    /** Waiting for the user to catch a loading screen. */
    private boolean armed;
    private boolean covered;
    private boolean toldToRestart;

    /** Changes on every start and stop, so callbacks from an older run are ignored. */
    private volatile int run;
    private volatile boolean running;
    /** Pressing search buttons, which don't count as clicks. */
    private volatile boolean searching;
    /** This run looks at the screen, so nothing of ours may cover it. */
    private volatile boolean watching;
    /** A loading screen is showing: nothing is pressed. */
    private volatile boolean loading;
    /** Loading screens that came and went since the last press. */
    private volatile int loadingsPassed;
    // Scanner thread only: the newest picture of the screen, and the loading screens to look for in it.
    private ImageMatcher.Picture screen;
    private long shotAt, loadingSeen;
    private boolean loadingShown;
    private List<ImageMatcher.Picture> loadings = new ArrayList<>();
    /** Where each loading screen's picture was cut from, or last seen. */
    private Point[] loadingAt = {};
    private long searchAgainAt;
    /** What the number of troops looked like last, and when it was certain. */
    private long lastLook, knownLook, knownCount;
    private volatile long[] lastRead;
    private int clicks;
    private String progress = "";
    /** Troops that could not be put down in this run, for the message at its end. Main thread only. */
    private final List<String> trouble = new ArrayList<>();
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
        hideBubble();
        if (gliding != null) gliding.cancel();
        instance = null;
        closeCrop();
        clearTargets();
        if (panel != null) take(panel);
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
            take(panel);
            buildPanel();
        }
        Point s = CaptureService.screenSize(this);
        replace(targets, s);
        replace(searchTargets, s);
        refresh();
    }

    /** Puts circles back where they belong after the screen turned. */
    private void replace(List<TextView> views, Point screen) {
        for (TextView v : views) {
            LayoutParams p = (LayoutParams) v.getLayoutParams();
            Step s = (Step) v.getTag();
            p.x = s.x - p.width / 2;
            p.y = s.y - p.height / 2;
            moveInside(v, screen);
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

    // ---- Windows. A view that could not be shown has no parent and is left alone. ----

    /**
     * Shows a window. When Android restarts this service after its app was killed, by an update for example, it
     * sometimes withholds the right to show any; only turning the service off and on again helps then.
     */
    private void put(View v, LayoutParams p) {
        try {
            wm.addView(v, p);
        } catch (WindowManager.BadTokenException e) {
            if (toldToRestart) return;
            toldToRestart = true;
            Toast.makeText(this, "أطفئ «كليك سريع» من إمكانية الوصول ثم شغّله من جديد", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }

    private void take(View v) {
        if (v.getParent() != null) wm.removeViewImmediate(v);
    }

    private void move(View v, LayoutParams p) {
        if (v.getParent() != null) wm.updateViewLayout(v, p);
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
        style = new PanelStyle(ui, prefs);
        panel = new LinearLayout(this);
        panel.setGravity(Gravity.CENTER);
        panel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        handle = new TextView(this) {
            private final Paint grip = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas c) {
                super.onDraw(c);
                if (getText().length() > 0) return;
                grip.setColor(0xFF55575C);
                grip.setStrokeWidth(ui.dp(2));
                grip.setStrokeCap(Paint.Cap.ROUND);
                float x = getWidth() / 2f, y = getHeight() / 2f, half = style.px(8);
                if (getWidth() > getHeight()) c.drawLine(x - half, y, x + half, y, grip);
                else c.drawLine(x, y - half, x, y + half, grip);
            }
        };
        handle.setGravity(Gravity.CENTER);
        handle.setTextColor(Ui.ALABASTER);
        handle.setTextSize(11 * style.scale);
        handle.setTypeface(ui.face(Ui.MEDIUM));
        handle.setFontFeatureSettings("tnum");
        handle.setIncludeFontPadding(false);
        handle.setContentDescription("نقل اللوحة");
        panel.addView(handle);
        LayoutParams p = overlay(-2, -2, prefs.panelX(ui.dp(6)), prefs.panelY(ui.dp(140)));
        int middle = CaptureService.screenSize(this).x / 2;
        edge = prefs.panelEdge() >= 0 ? prefs.panelEdge() : p.x < middle - ui.dp(30) ? LEFT : RIGHT;
        play = button(p, R.drawable.ic_play, "تشغيل", () -> {
            if (running) stop(null); else start();
        });
        add = button(p, R.drawable.ic_add, "إضافة", () -> open(AddActivity.class));
        plan = button(p, R.drawable.ic_plan, "الخطة", () -> open(PlanActivity.class));
        files = button(p, R.drawable.ic_files, "خططي", () -> open(FilesActivity.class));
        tune = button(p, R.drawable.ic_tune, "إعدادات", () -> open(PanelActivity.class));
        fold = button(p, R.drawable.ic_less, "تصغير", () -> {
            prefs.folded(!prefs.folded());
            refresh();
        });
        shoot = button(p, R.drawable.ic_camera, "التقط", this::shootLoading);
        cancel = button(p, R.drawable.ic_close, "إلغاء", () -> {
            armed = false;
            refresh();
        });
        line = style.line();
        line.setContentDescription("إظهار اللوحة");
        Runnable unfold = () -> {
            prefs.folded(false);
            refresh();
        };
        line.setOnClickListener(v -> unfold.run());
        drag(line, p, unfold);
        panel.addView(line);
        drag(handle, p, () -> {});
        arrange(running);
        // Its size changes with the state; keep it where it belongs.
        panel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) {
                main.post(() -> {
                    if (v == panel && !draggingPanel && gliding == null) dock(false);
                });
            }
        });
        put(panel, p);
        dock(false);
    }

    /** Applies the look chosen in the settings. */
    void restyle() {
        if (panel == null) return;
        stop(null);
        if (gliding != null) gliding.cancel();
        take(panel);
        buildPanel();
        reload();
    }

    // ---- Where the panel is and which way it runs ----

    private int edge() {
        return running && runEdge >= 0 ? runEdge : edge;
    }

    /** Height of the status bar or the navigation bar. */
    private int bar(String name) {
        int id = getResources().getIdentifier(name + "_bar_height", "dimen", "android");
        int size = id == 0 ? 0 : getResources().getDimensionPixelSize(id);
        // Phones on their side keep the navigation buttons at the side, or only a thin line at the bottom.
        Point s = CaptureService.screenSize(this);
        boolean side = s.x > s.y && getResources().getConfiguration().smallestScreenWidthDp < 600;
        return name.equals("navigation") && side ? Math.min(size, ui.dp(20)) : size;
    }

    /** Shows the buttons for a state, in a row or a column, whichever suits the edge. */
    private void arrange(boolean run) {
        Point s = CaptureService.screenSize(this);
        boolean folded = prefs.folded(), thin = folded && prefs.line() && !run && !armed;
        boolean across = prefs.direction() == 2 || (prefs.direction() == 0 && edge() >= TOP);
        for (View b : new View[] {add, plan, files, tune}) b.setVisibility(armed || run || folded ? View.GONE : View.VISIBLE);
        for (View b : new View[] {shoot, cancel}) b.setVisibility(armed ? View.VISIBLE : View.GONE);
        play.setVisibility(armed || thin ? View.GONE : View.VISIBLE);
        fold.setVisibility(armed || run || thin ? View.GONE : View.VISIBLE);
        line.setVisibility(thin ? View.VISIBLE : View.GONE);
        handle.setVisibility(thin || (run && handle.getText().length() == 0) ? View.GONE : View.VISIBLE);

        int buttons = 0;
        for (View b : new View[] {play, add, plan, files, tune, fold, shoot, cancel}) {
            if (b.getVisibility() == View.VISIBLE) buttons++;
        }
        int w = style.cellWidth(), h = style.cellHeight(), grip = style.px(26);
        // Lying phones are often too low for a column, and small ones too narrow for full-width buttons.
        if (prefs.direction() != 2 && buttons * h + grip > s.y - bar("status")) across = true;
        if (across) w = Math.min(w, (s.x - grip - style.px(8) - ui.dp(12)) / Math.max(1, buttons));
        for (View b : new View[] {play, add, plan, files, tune, fold, shoot, cancel}) size(b, w, h);
        size(line, across ? style.px(96) : style.px(24), across ? style.px(24) : style.px(96));
        size(handle, across ? (run ? -2 : grip) : w, across ? h : (run ? -2 : grip));
        handle.setPadding(run && across ? style.px(12) : 0, run && !across ? style.px(12) : 0,
                run && across ? style.px(12) : 0, run && !across ? style.px(4) : 0);
        panel.setOrientation(across ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        panel.setBackground(thin ? null : style.glass());
        panel.setPadding(across && !thin ? style.px(8) : 0, 0, 0, across || thin ? 0 : style.px(8));
        panel.setAlpha((run ? prefs.runOpacity() : prefs.opacity()) / 100f);
    }

    private static void size(View v, int w, int h) {
        v.setLayoutParams(new LinearLayout.LayoutParams(w, h));
    }

    /** Where the panel, as it is arranged now, belongs. */
    private Rect place(int at) {
        LayoutParams p = (LayoutParams) panel.getLayoutParams();
        Point s = CaptureService.screenSize(this);
        panel.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int w = panel.getMeasuredWidth(), h = panel.getMeasuredHeight();
        int gap = line.getVisibility() == View.VISIBLE ? 0 : ui.dp(6);
        int top = bar("status") + gap, bottom = Math.max(top, s.y - bar("navigation") - gap - h);
        int x = prefs.panelX(ui.dp(6)), y = prefs.panelY(ui.dp(140));
        if (draggingPanel) {
            x = p.x;
            y = p.y;
        } else if (prefs.snap() || at != edge) {
            if (at == LEFT) x = gap;
            if (at == RIGHT) x = s.x - w - gap;
            // In a row it stays centred where it was put, however wide it is at the moment.
            if (at >= TOP) x = Math.round(prefs.panelMiddle() * s.x) - w / 2;
            if (at == TOP) y = top;
            if (at == BOTTOM) y = bottom;
        }
        x = Math.max(gap, Math.min(Math.max(gap, s.x - w - gap), x));
        y = Math.max(prefs.snap() ? top : 0, Math.min(bottom, y));
        return new Rect(x, y, x + w, y + h);
    }

    private void dock(boolean glide) {
        if (panel == null) return;
        if (gliding != null) gliding.cancel();
        LayoutParams p = (LayoutParams) panel.getLayoutParams();
        Rect to = place(edge());
        int x = p.x, y = p.y;
        if (!glide) {
            if (x == to.left && y == to.top) return;
            p.x = to.left;
            p.y = to.top;
            move(panel, p);
            return;
        }
        View moving = panel;
        ValueAnimator a = ValueAnimator.ofFloat(0, 1).setDuration(220);
        a.setInterpolator(Ui.SETTLE);
        a.addUpdateListener(v -> {
            if (panel != moving || gliding != a) return;
            float t = (float) v.getAnimatedValue();
            p.x = Math.round(x + (to.left - x) * t);
            p.y = Math.round(y + (to.top - y) * t);
            move(moving, p);
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator v) {
                if (gliding == a) gliding = null;
            }
        });
        gliding = a;
        a.start();
    }

    /** The user let go of the panel: it belongs to the edge it was brought to. */
    private void dropPanel() {
        LayoutParams p = (LayoutParams) panel.getLayoutParams();
        Point s = CaptureService.screenSize(this);
        int near = ui.dp(28), direction = prefs.direction();
        boolean top = p.y < bar("status") + near, low = p.y + panel.getHeight() > s.y - bar("navigation") - near;
        int side = fingerX < s.x / 2f ? LEFT : RIGHT;
        boolean was = panel.getOrientation() == LinearLayout.HORIZONTAL;
        if (direction == 1) edge = side;
        else if (direction == 2) edge = fingerY < s.y / 2f ? TOP : BOTTOM;
        else edge = top ? TOP : low ? BOTTOM : side;
        runEdge = -1;
        arrange(running);
        boolean turned = was != (panel.getOrientation() == LinearLayout.HORIZONTAL);
        // After turning, its first buttons end up near the finger.
        int x = turned && !prefs.snap() ? Math.round(fingerX) - style.px(30) : p.x;
        int y = turned ? Math.round(fingerY) - style.px(40) : p.y;
        prefs.panelEdge(edge);
        prefs.panelAt(x, y, edge < TOP ? prefs.panelMiddle()
                : (turned ? fingerX : p.x + panel.getWidth() / 2f) / s.x);
        draggingPanel = false;
        dock(true);
    }

    /**
     * Finds an edge where the panel, as small as it is while running, covers none of the places. True when there is one.
     */
    private boolean clear(Predicate<Rect> covers) {
        CharSequence shown = handle.getText();
        handle.setText(statusText("99999", "\nدورة 99/99\nخطوة 99", "00:00"));
        boolean found = false;
        for (int at : new int[] {edge, edge ^ 1, edge ^ 2, edge ^ 3}) {
            int was = edge;
            runEdge = at;
            running = true; // only so that edge() answers for a run
            arrange(true);
            Rect r = place(at);
            running = false;
            edge = was;
            r.inset(-ui.dp(4), -ui.dp(4));
            if (covers.test(r)) continue;
            found = true;
            break;
        }
        if (!found) runEdge = -1;
        handle.setText(shown);
        arrange(false);
        return found;
    }

    private void open(Class<?> window) {
        startActivity(new Intent(this, window).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void drag(View grip, LayoutParams p, Runnable tapped) {
        makeDraggable(grip, panel, p, this::dropPanel, tapped);
    }

    /** A panel button. The panel can be dragged by any of them. */
    private LinearLayout button(LayoutParams window, int icon, String label, Runnable click) {
        LinearLayout b = style.button(icon, label);
        b.setOnClickListener(v -> click.run()); // for screen readers; touches go to the listener below
        drag(b, window, click);
        panel.addView(b);
        return b;
    }

    /** Brings every overlay in line with the current state. */
    private void refresh() {
        if (panel == null) return;
        boolean ordered = prefs.mode() == Prefs.PLAN, folded = prefs.folded();
        boolean show = prefs.panelVisible() && crop == null && !covered;
        panel.setVisibility(show && pick == null ? View.VISIBLE : View.GONE);
        PanelStyle.show(play, running ? R.drawable.ic_stop : R.drawable.ic_play, running ? "إيقاف" : "تشغيل", Ui.CHAMPAGNE);
        PanelStyle.show(fold, folded ? R.drawable.ic_more : R.drawable.ic_less, folded ? "توسيع" : "تصغير", Ui.ALABASTER);
        PanelStyle.show(shoot, R.drawable.ic_camera, "التقط", Ui.CHAMPAGNE);
        showStatus();
        arrange(running);
        showStatus(); // its form depends on the arrangement
        if (!draggingPanel && gliding == null) dock(false);
        // Nothing of ours may cover the screen while it is being watched.
        boolean circles = show && ordered && !armed && (pick != null || !folded) && !(running && watching);
        showTargets(targets, circles);
        showTargets(searchTargets, circles && !running);
        boolean numbers = circles && !running && steps.stream().anyMatch(s -> s.type == Step.NUMBERS);
        for (View v : ruleViews) v.setVisibility(numbers ? View.VISIBLE : View.GONE);
    }

    private void showStatus() {
        if (handle == null) return;
        String now = !running ? "" : statusText(String.valueOf(clicks), loading ? roundOnly() + "\nLoading" : progress, elapsed());
        if (!now.contentEquals(handle.getText())) handle.setText(now);
    }

    /** What the panel says while running, as much of it as the user wants. */
    private String statusText(String clicks, String progress, String time) {
        if (prefs.details() == 0) return "";
        String[] part = progress.split("\n"); // starts with an empty one
        if (prefs.details() == 1) return part.length > 1 ? part[1] : clicks;
        List<String> all = new ArrayList<>();
        all.add(clicks.length() < 5 ? clicks + " ضغطة" : clicks);
        for (int i = 1; i < part.length; i++) all.add(part[i]);
        all.add(time);
        if (panel.getOrientation() == LinearLayout.VERTICAL) return String.join("\n", all);
        int half = (all.size() + 1) / 2;
        return String.join(" · ", all.subList(0, half)) + "\n" + String.join(" · ", all.subList(half, all.size()));
    }

    private String roundOnly() {
        String[] part = progress.split("\n");
        return part.length > 1 ? "\n" + part[1] : "";
    }

    private String elapsed() {
        long s = (SystemClock.uptimeMillis() - startedAt) / 1000;
        return s < 3600 ? String.format(Locale.US, "%d:%02d", s / 60, s % 60)
                : String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }

    private void tick(int id) {
        if (id != run) return;
        showStatus();
        main.postDelayed(() -> tick(id), 1000);
    }

    private void showTargets(List<TextView> views, boolean show) {
        for (TextView t : views) {
            t.setVisibility(show ? View.VISIBLE : View.GONE);
            t.setAlpha((running ? 0.35f : 1) * prefs.circleOpacity() / 100f);
            // Circles must let touches through to the app below, or to the place picker.
            LayoutParams p = (LayoutParams) t.getLayoutParams();
            p.flags = running || pick != null ? p.flags | LayoutParams.FLAG_NOT_TOUCHABLE : p.flags & ~LayoutParams.FLAG_NOT_TOUCHABLE;
            move(t, p);
        }
    }

    void showPanel(boolean show) {
        prefs.panelVisible(show);
        if (!show) {
            armed = false;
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
        for (int i = 0; i < steps.size(); i++) {
            if (steps.get(i).type == Step.TAP) addTarget(steps, targets, i);
        }
        raisePanel();
        refresh();
    }

    /** Puts the panel above the circles, which would otherwise take the touches meant for its buttons. */
    private void raisePanel() {
        if (gliding != null) gliding.cancel();
        take(panel);
        put(panel, (LayoutParams) panel.getLayoutParams());
    }

    private void clearTargets() {
        for (List<TextView> views : Arrays.asList(targets, searchTargets, ruleViews)) {
            for (View v : views) take(v);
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
            fingerX = e.getRawX();
            fingerY = e.getRawY();
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                if (window == panel && gliding != null) gliding.cancel();
                from[0] = p.x - e.getRawX();
                from[1] = p.y - e.getRawY();
                down[0] = e.getRawX();
                down[1] = e.getRawY();
                dragging[0] = false;
                // These act on touch-down: very fast clicks can cancel a finger's touch before it lifts,
                // and a loading screen may be gone by then.
                if (grip == shoot || (grip == play && running)) {
                    tapped.run();
                    down[0] = Float.NaN; // the rest of this touch does nothing
                    return true;
                }
                grip.setAlpha(0.6f);
            } else if (Float.isNaN(down[0])) {
                return true;
            } else if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                grip.setAlpha(1);
                if (window == panel && dragging[0]) dropPanel();
            } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                if (Math.hypot(e.getRawX() - down[0], e.getRawY() - down[1]) > slop) dragging[0] = true;
                if (!dragging[0]) return true;
                if (window == panel) draggingPanel = true;
                p.x = Math.round(from[0] + e.getRawX());
                p.y = Math.round(from[1] + e.getRawY());
                moveInside(window, CaptureService.screenSize(this));
            } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                grip.setAlpha(1);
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
        move(window, p);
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
        put(v, overlay(at.width(), at.height(), at.left, at.top));
    }

    private void addTarget(List<Step> list, List<TextView> views, int i) {
        boolean searches = list == search;
        Step s = list.get(i);
        TextView t = new TextView(this);
        t.setTag(s);
        t.setText((searches ? "ب" : "") + (i + 1));
        t.setTextColor(searches ? Ui.CHAMPAGNE : Ui.ALABASTER);
        t.setTextSize(16 * prefs.circleScale() / 100f);
        t.setTypeface(ui.face(Ui.MEDIUM));
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER);
        t.setContentDescription((searches ? "زر البحث " : "الزر ") + (i + 1));
        // Dark glass with a bright rim stays visible on any app, light or dark.
        t.setBackground(new Surface(0xB307080A, ui.dp(23 * prefs.circleScale() / 100f), ui.dp(1.5f),
                searches ? Ui.CHAMPAGNE : Ui.ALABASTER, searches ? 0x80C9B89E : 0x80F4F1EC));
        int size = ui.dp(46 * prefs.circleScale() / 100f);
        LayoutParams p = overlay(size, size, s.x - size / 2, s.y - size / 2);
        makeDraggable(t, t, p, () -> {
            s.x = p.x + size / 2;
            s.y = p.y + size / 2;
            if (searches) prefs.search(search); else prefs.steps(steps);
        }, () -> startActivity(new Intent(this, StepActivity.class)
                .putExtra(StepActivity.SEARCH, searches).putExtra(StepActivity.INDEX, i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        views.add(t);
        put(t, p);
    }

    /** Shows a message for a moment. Android hides toasts of apps whose notifications are off, so this is our own. */
    private void toast(String s) {
        hideBubble();
        if (panel == null) return;
        TextView t = ui.text(s, 14, Ui.REGULAR, Ui.ALABASTER);
        t.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        t.setBackground(ui.surface(0xF5111317, 22));
        t.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
        t.setMaxWidth(CaptureService.screenSize(this).x - ui.dp(48));
        t.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LayoutParams p = overlay(-2, -2, 0, bar("navigation") + ui.dp(72));
        p.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        p.flags |= LayoutParams.FLAG_NOT_TOUCHABLE;
        bubble = t;
        put(t, p);
        main.postDelayed(() -> {
            if (bubble == t) hideBubble();
        }, 2000 + 30L * s.length() + 1000L * s.split("\n").length); // time to read all of it
    }

    private void hideBubble() {
        if (bubble != null) take(bubble);
        bubble = null;
    }

    private void buzz(int ms) {
        Vibrator v = getSystemService(Vibrator.class);
        if (v != null && prefs.buzz()) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
    }

    // ---- Adding to the plan ----

    /** Starts adding one of the ADD_ things, once the window that asked has closed. */
    void add(int what) {
        add(what, 10);
    }

    private void add(int what, int tries) {
        main.postDelayed(() -> {
            if (panel == null) return;
            if (covered && tries > 0) {
                add(what, tries - 1);
                return;
            }
            prefs.panelVisible(true);
            // Everything but images and loading screens only makes sense in a plan.
            if (what == ADD_TAP || what == ADD_SEARCH || what == ADD_NUMBER || what == ADD_LOADING_STEP
                    || what == ADD_TROOPS) {
                prefs.mode(Prefs.PLAN);
            }
            refresh();
            switch (what) {
                case ADD_TAP:
                    beginPick("المس كل مكان تريد ضغطه، بالترتيب", (x, y) -> {
                        steps.add(new Step(x, y));
                        prefs.steps(steps);
                        addTarget(steps, targets, steps.size() - 1);
                        refresh();
                    });
                    break;
                case ADD_SEARCH:
                    beginPick("المس زر البحث أو التالي", (x, y) -> {
                        Step next = new Step(x, y);
                        next.wait = 3000; // time for the next numbers to appear
                        search.add(next);
                        prefs.search(search);
                        addTarget(search, searchTargets, search.size() - 1);
                        closePick();
                        toast("اضغط على الدائرة لتغيير مدة الانتظار بعد البحث");
                    });
                    break;
                case ADD_IMAGE:
                    withCapture(() -> beginCrop("الصورة", this::addImage));
                    break;
                case ADD_NUMBER:
                    withCapture(() -> beginCrop("الرقم وحده", this::addNumber));
                    break;
                case ADD_TROOPS:
                    withCapture(() -> beginCrop("سطر الجيوش كله", CropView.BAR_ON_TOP, this::addTroops));
                    break;
                case ADD_ZONE:
                    withCapture(() -> beginCrop("أرض المعركة", CropView.PLAIN_TOO, (shot, box) -> {
                        if (box == null) return;
                        for (Step s : steps) if (s.type == Step.TROOPS) s.zone = edges(box);
                        prefs.steps(steps);
                        toast("تم تغيير أرض المعركة");
                    }));
                    break;
                case ADD_LOADING_STEP:
                    steps.add(Step.of(Step.LOADING));
                    prefs.steps(steps);
                    toast("أضيفت الخطوة " + steps.size() + ": انتظار Loading");
                    break;
                case ADD_LOADING:
                    withCapture(() -> {
                        armed = true;
                        refresh();
                        toast("عندما تظهر شاشة Loading اضغط «التقط»");
                    });
                    break;
            }
        }, 350);
    }

    private void beginPick(String hint, PickView.Listener touched) {
        if (pick != null || crop != null) return;
        pick = new PickView(this, hint, touched, this::closePick);
        put(pick, overlay(-1, -1, 0, 0));
        if (pick.getParent() == null) pick = null;
        refresh();
    }

    private void closePick() {
        if (pick != null) {
            take(pick);
            raisePanel();
        }
        pick = null;
        refresh();
    }

    /** Loading screens are gone in a moment, so this takes what is on the screen right now. */
    private void shootLoading() {
        armed = false;
        Bitmap shot = CaptureService.takeFrame();
        if (shot == null) {
            refresh();
            toast("تعذر التقاط الشاشة، حاول مرة أخرى");
            return;
        }
        showCrop(shot, "جزء ثابت، مثل الشعار أو كلمة Loading", 0, (whole, box) -> {
            if (box != null) {
                addLoading(whole, box);
                return;
            }
            armed = true; // the wrong moment: let the user try again
            refresh();
        });
    }

    private void addLoading(Bitmap shot, Rect box) {
        try {
            Templates.save(this, Templates.LOADING, cut(shot, box), new Point(box.left, box.top));
            toast("تم. سيتوقف الضغط كلما ظهرت هذه الشاشة");
            open(PlanActivity.class);
        } catch (java.io.IOException e) {
            toast("تعذر حفظ الصورة");
        }
    }

    private static Bitmap cut(Bitmap shot, Rect box) {
        return Bitmap.createBitmap(shot, box.left, box.top, box.width(), box.height());
    }

    private void withCapture(Runnable action) {
        if (CaptureService.active()) {
            action.run();
            return;
        }
        CaptureService.whenReady = action;
        startActivity(new Intent(this, ProjectionActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private interface Chosen {
        /** box is null when the user cancelled. */
        void at(Bitmap shot, Rect box);
    }

    private void beginCrop(String what, Chosen chosen) {
        beginCrop(what, 0, chosen);
    }

    private void beginCrop(String what, int options, Chosen chosen) {
        if (panel == null || crop != null) return;
        panel.setVisibility(View.GONE);
        for (List<TextView> views : Arrays.asList(targets, searchTargets, ruleViews)) {
            for (View v : views) v.setVisibility(View.GONE);
        }
        hideBubble();
        // This one probably still shows the panel, but on a screen that never changes it may be the only one.
        Bitmap before = CaptureService.takeFrame();
        main.postDelayed(() -> cropWhenShot(before, what, options, chosen, 10), 700);
    }

    private void cropWhenShot(Bitmap before, String what, int options, Chosen chosen, int tries) {
        if (panel == null || crop != null) return;
        Bitmap shot = CaptureService.takeFrame();
        if (shot == null && tries > 0) {
            main.postDelayed(() -> cropWhenShot(before, what, options, chosen, tries - 1), 100);
            return;
        }
        if (shot == null) shot = before;
        if (shot == null) {
            refresh();
            toast("تعذر التقاط الشاشة، حاول مرة أخرى");
            return;
        }
        showCrop(shot, what, options, chosen);
    }

    private void showCrop(Bitmap shot, String what, int options, Chosen chosen) {
        crop = new CropView(this, shot, what, options, box -> {
            closeCrop();
            refresh();
            chosen.at(shot, box);
        });
        put(crop, overlay(-1, -1, 0, 0));
        if (crop.getParent() == null) crop = null;
        refresh();
    }

    private void addNumber(Bitmap shot, Rect box) {
        if (box == null) return;
        scanner.post(() -> {
            if (reader == null) reader = new NumberReader();
            long read = reader.readSurely(cut(shot, box));
            main.post(() -> startActivity(new Intent(this, NumberActivity.class)
                    .putExtra(NumberActivity.BOX, box).putExtra(NumberActivity.READ, read)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        });
    }

    private static int[] edges(Rect r) {
        return new int[] {r.left, r.top, r.right, r.bottom};
    }

    private static Rect rect(int[] e) {
        return new Rect(e[0], e[1], e[2], e[3]);
    }

    /** Makes a step for every amount in the row; around a single number it makes just one. */
    private void addTroops(Bitmap shot, Rect row) {
        if (row == null) return;
        toast("أقرأ أعداد الجيوش…");
        scanner.post(() -> {
            if (reader == null) reader = new NumberReader();
            Bitmap part = cut(shot, row);
            List<Rect> found = reader.amounts(part);
            // A wide box holds several troops; taking it for one number would mix them up.
            if (found.isEmpty() && row.width() < 4 * row.height() && row.height() < ui.dp(48)
                    && Numbers.count("" + reader.readSurely(part)) != Numbers.NONE) {
                found.add(new Rect(0, 0, row.width(), row.height()));
            }
            main.post(() -> {
                if (panel == null || crop != null) return;
                hideBubble();
                if (found.isEmpty()) {
                    showCrop(shot, "عدد الجيش وحده، لم أجد أرقاماً", CropView.BAR_ON_TOP, this::addTroops);
                    return;
                }
                // The ground is the same for all troops, so it is asked for only once in a plan.
                Step before = steps.stream().filter(s -> s.type == Step.TROOPS).findFirst().orElse(null);
                if (before != null) keepTroops(shot, row, found, before.zone);
                else showCrop(shot, "أرض المعركة", CropView.PLAIN_TOO, (same, zone) -> {
                    if (zone != null) keepTroops(shot, row, found, edges(zone));
                });
            });
        });
    }

    private void keepTroops(Bitmap shot, Rect row, List<Rect> found, int[] zone) {
        try {
            for (Rect r : found) {
                Rect box = new Rect(r);
                box.offset(row.left, row.top);
                Step s = Step.of(Step.TROOPS);
                s.box = edges(box);
                s.zone = zone.clone();
                s.x = box.centerX();
                s.y = row.centerY();
                // Its picture: as much of the row around the number as a card is likely to be wide.
                int half = Math.max(box.width(), row.height()) / 2;
                Rect card = new Rect(box.centerX() - half, row.top, box.centerX() + half, row.bottom);
                if (!card.intersect(row)) card = box;
                s.image = Templates.save(this, Templates.STEPS, cut(shot, card));
                steps.add(s);
            }
            prefs.steps(steps);
            toast("الجيوش المضافة: " + found.size());
            open(PlanActivity.class);
        } catch (java.io.IOException e) {
            toast("تعذر حفظ الجيش");
        }
    }

    private void addImage(Bitmap shot, Rect box) {
        if (box == null) return;
        try {
            if (prefs.mode() == Prefs.ANY_IMAGE) {
                Templates.save(this, Templates.IMAGES, cut(shot, box));
                toast("تم حفظ الصورة. اضغط تشغيل");
                open(PlanActivity.class);
                return;
            }
            Step s = Step.of(Step.IMAGE);
            s.image = Templates.save(this, Templates.STEPS, cut(shot, box));
            steps.add(s);
            prefs.steps(steps);
            toast("أضيفت الخطوة " + steps.size() + ": صورة");
            open(PlanActivity.class); // seeing it in the list is the surest sign that it was saved
        } catch (java.io.IOException e) {
            toast("تعذر حفظ الصورة");
        }
    }

    private void closeCrop() {
        if (crop != null) take(crop);
        crop = null;
        if (pick != null) take(pick);
        pick = null;
    }

    // ---- Click engine ----

    /** Starts the current plan once the window that asked has closed. */
    void startSoon() {
        prefs.panelVisible(true);
        refresh();
        startWhenUncovered(20);
    }

    private void startWhenUncovered(int tries) {
        main.postDelayed(() -> {
            if (panel == null) return;
            if (covered && tries > 0) startWhenUncovered(tries - 1); else if (!covered) start();
        }, 300);
    }

    private void start() {
        if (running) return;
        hideBubble();
        runEdge = -1;
        if (prefs.mode() == Prefs.ANY_IMAGE) {
            if (Templates.files(this, Templates.IMAGES).isEmpty()) {
                toast("أضف صورة أولاً بزر «إضافة»");
                return;
            }
            withCapture(() -> {
                if (panel == null || running) return;
                int id = begin(true);
                scanner.postDelayed(() -> {
                    prepare(true);
                    watch(id);
                }, 150);
            });
            return;
        }
        if (steps.isEmpty()) {
            toast("الخطة فارغة. اضغط «إضافة» أولاً");
            return;
        }
        boolean numbers = false, eyes = !Templates.files(this, Templates.LOADING).isEmpty();
        for (int i = 0; i < steps.size(); i++) {
            Step s = steps.get(i);
            eyes |= s.type != Step.TAP;
            numbers |= s.type == Step.NUMBERS;
            String wrong = s.type == Step.IMAGE && !Templates.file(this, Templates.STEPS, s.image).exists()
                    ? "صورتها غير موجودة، احذفها وأضفها من جديد"
                    : s.type == Step.NUMBERS && rules.isEmpty() ? "لا توجد أرقام محددة"
                    : s.type == Step.LOADING && Templates.files(this, Templates.LOADING).isEmpty()
                    ? "أضف شاشة Loading أولاً" : null;
            if (wrong != null) {
                toast("الخطوة " + (i + 1) + ": " + wrong);
                return;
            }
        }
        boolean reads = numbers;
        if (!clear(p -> steps.stream().anyMatch(s -> (s.type == Step.TAP || s.type == Step.TROOPS) && p.contains(s.x, s.y))
                || steps.stream().anyMatch(s -> s.type == Step.TROOPS && Rect.intersects(p, rect(s.box)))
                || (reads && (rules.stream().anyMatch(r -> Rect.intersects(p, r.box))
                || search.stream().anyMatch(s -> p.contains(s.x, s.y)))))) {
            toast("اللوحة تغطي أحد الأماكن. اسحبها بعيداً ثم اضغط تشغيل");
            return;
        }
        List<Step> todo = new ArrayList<>(steps), next = new ArrayList<>(search);
        List<Rule> wanted = new ArrayList<>(rules);
        boolean watch = eyes;
        Runnable go = () -> {
            if (panel == null || running) return;
            int id = begin(watch);
            // Let our own circles leave the screen, or at least become transparent to touches.
            scanner.postDelayed(() -> {
                prepare(watch);
                follow(id, todo, wanted, next);
            }, watch ? 500 : 150);
        };
        if (watch) withCapture(go); else go.run();
    }

    // ---- The plan. Everything here runs on the scanner thread, which waits for each step to finish. ----

    private void prepare(boolean watch) {
        loadings = new ArrayList<>();
        List<Point> places = new ArrayList<>();
        if (watch) {
            for (File f : Templates.files(this, Templates.LOADING)) {
                ImageMatcher.Picture p = Templates.load(f);
                if (p == null) continue;
                loadings.add(p);
                places.add(Templates.place(f));
            }
        }
        loadingAt = places.toArray(new Point[0]);
        searchAgainAt = 0;
        loadingShown = false;
        loadingSeen = -LOADING_SETTLE_MS;
        screen = null;
    }

    private void follow(int id, List<Step> plan, List<Rule> wanted, List<Step> next) {
        int rounds = prefs.rounds();
        if (watching) look(id, 200); // know about a loading screen before the first press
        if (plan.stream().allMatch(s -> s.type == Step.TAP)) {
            // One sequence for all rounds keeps the timing exact, even for a single very fast button.
            Sequence q = new Sequence(plan, rounds, prefs.interval());
            play(id, q, () -> round(q.round(), rounds), false);
            main.post(() -> {
                if (id != run) return;
                buzz(200);
                stop("اكتملت الدورات: " + q.round());
            });
            return;
        }
        List<ImageMatcher.Picture> pictures = new ArrayList<>();
        for (Step s : plan) {
            pictures.add(s.type != Step.IMAGE ? null : Templates.load(Templates.file(this, Templates.STEPS, s.image)));
        }
        for (int round = 1; id == run && (rounds == 0 || round <= rounds); round++) {
            String note = round(round, rounds);
            List<int[]> landed = new ArrayList<>(); // every battle has other ground
            for (int i = 0; i < plan.size() && id == run; i++) {
                Step s = plan.get(i);
                int number = i + 1;
                status(id, note + "\nخطوة " + number);
                if (s.type == Step.TAP) {
                    int from = i;
                    while (i + 1 < plan.size() && plan.get(i + 1).type == Step.TAP) i++;
                    // Don't make the user sit through the last wait when nothing follows it.
                    boolean last = round == rounds && i == plan.size() - 1;
                    play(id, new Sequence(plan.subList(from, i + 1), 1, prefs.interval()),
                            () -> note + "\nخطوة " + number, !last);
                    continue;
                }
                if (s.type == Step.IMAGE) pressImage(id, s, pictures.get(i));
                if (s.type == Step.NUMBERS) hunt(id, wanted, next, note);
                if (s.type == Step.LOADING) passLoading(id, s);
                if (s.type == Step.TROOPS) deploy(id, s, plan, landed, note + "\nخطوة " + number, number);
                if (round != rounds || i < plan.size() - 1) rest(id, s.wait);
            }
        }
        boolean found = plan.size() == 1 && plan.get(0).type == Step.NUMBERS;
        main.post(() -> {
            if (id != run) return;
            String message = found ? "وجدت المطلوب: " + showRead() : "اكتملت الدورات: " + rounds;
            lastRead = null;
            if (!found) buzz(200);
            stop(message);
        });
    }

    private static String round(int round, int rounds) {
        return "\nدورة " + round + (rounds > 0 ? "/" + rounds : "");
    }

    private void status(int id, String text) {
        main.post(() -> {
            if (id != run) return;
            progress = text;
            showStatus();
        });
    }

    /**
     * Takes the newest picture of the screen, waiting up to timeout for one, and notes whether a loading
     * screen is on it. True when there is a new picture.
     */
    private boolean look(int id, long timeout) {
        if (!CaptureService.active()) {
            main.post(() -> {
                if (id == run) stop("توقف عرض الشاشة");
            });
            SystemClock.sleep(20);
            return false;
        }
        ImageMatcher.Picture frame = CaptureService.awaitFrame(screen, timeout);
        // The picture is known to match the screen at this moment; searching it takes time.
        shotAt = SystemClock.uptimeMillis();
        if (frame != null) {
            screen = frame;
            loadingShown = findLoading();
        }
        if (loadingShown) loadingSeen = shotAt;
        // Loading screens fade and flicker; it is over only once it stays away.
        boolean on = shotAt - loadingSeen < LOADING_SETTLE_MS;
        if (on != loading && id == run) {
            if (!on) loadingsPassed++;
            loading = on;
            main.post(this::showStatus);
        }
        return frame != null;
    }

    private boolean findLoading() {
        double similar = prefs.similarity() / 100.0;
        // It nearly always shows in the same place, and looking there keeps up with every picture.
        for (int i = 0; i < loadings.size(); i++) {
            Point p = loadingAt[i];
            if (p != null && ImageMatcher.findAt(screen, loadings.get(i), similar, p.x, p.y) != null) return true;
        }
        // The slower search of the whole screen is for the odd one that moved, or a turned screen. It gets a
        // small share of the time, so that on a slow phone it doesn't delay noticing the usual place.
        if (shotAt < searchAgainAt) return false;
        for (int i = 0; i < loadings.size(); i++) {
            ImageMatcher.Match m = ImageMatcher.find(screen, loadings.get(i), similar, null);
            if (m == null) continue;
            loadingAt[i] = new Point(m.x, m.y);
            return true;
        }
        searchAgainAt = shotAt + 30 * (SystemClock.uptimeMillis() - shotAt);
        return false;
    }

    /** Waits for something done on the main thread, watching out for loading screens meanwhile. */
    private void await(int id, CountDownLatch done) {
        if (loadings.isEmpty()) {
            awaitOnly(id, done);
            return;
        }
        while (id == run && done.getCount() > 0) look(id, 15);
    }

    private void awaitOnly(int id, CountDownLatch done) {
        try {
            while (id == run && !done.await(50, TimeUnit.MILLISECONDS)) {}
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Waits, not counting the time that a loading screen shows. */
    private void rest(int id, long ms) {
        long last = SystemClock.uptimeMillis();
        while (id == run && ms > 0) {
            if (loadings.isEmpty()) SystemClock.sleep(Math.min(ms, 50)); else look(id, Math.min(ms, 50));
            long now = SystemClock.uptimeMillis();
            if (!loading) ms -= now - last;
            last = now;
        }
    }

    private void play(int id, Sequence q, Supplier<String> note, boolean waitAtEnd) {
        CountDownLatch done = new CountDownLatch(1);
        main.post(() -> clickNext(id, q, note, waitAtEnd, done::countDown));
        await(id, done);
    }

    /** Waits until the picture shows, then presses it. Goes on without it when the step's patience ends. */
    private void pressImage(int id, Step s, ImageMatcher.Picture picture) {
        if (picture == null) return;
        SystemClock.sleep(80); // let the screen react to the press before
        long waited = 0, last = SystemClock.uptimeMillis();
        boolean unseen = true;
        ImageMatcher.Match m = null;
        Steady steady = new Steady(s.steady);
        while (id == run && (s.patience == 0 || waited < s.patience)) {
            unseen |= look(id, unseen || m != null ? 10 : IDLE_MS);
            long now = SystemClock.uptimeMillis();
            if (!loading) waited += now - last;
            last = now;
            if (loading) {
                m = null;
                unseen = true;
                steady.ready(null, now);
                continue;
            }
            if (screen == null) continue;
            if (unseen) { // on an unchanged screen, whatever was found before is still there
                unseen = false;
                m = ImageMatcher.find(screen, picture, prefs.similarity() / 100.0, m);
                scanNanos += (SystemClock.uptimeMillis() - now) * 1_000_000;
                scans++;
            }
            if (!steady.ready(m, shotAt)) continue;
            Step at = new Step(m.x + picture.w / 2, m.y + picture.h / 2);
            at.count = s.count;
            at.interval = s.interval;
            if (panelBounds().contains(at.x, at.y)) {
                main.post(this::dodge);
                rest(id, 300);
                unseen = true;
                continue;
            }
            String note = progress;
            play(id, new Sequence(Collections.singletonList(at), 1, prefs.interval()), () -> note, true);
            return;
        }
    }

    /** Moves the panel to the other side of the screen, away from something that must be pressed. */
    private void dodge() {
        if (panel == null || !running) return;
        runEdge = edge() ^ 1;
        refresh();
    }

    /** Waits for a loading screen to come and go, unless one already did since the last press. */
    private void passLoading(int id, Step s) {
        long end = SystemClock.uptimeMillis() + s.patience;
        while (id == run && (loading || loadingsPassed == 0)) {
            look(id, 50);
            if (!loading && s.patience > 0 && SystemClock.uptimeMillis() > end) return;
        }
    }

    private int begin(boolean watch) {
        running = true;
        watching = watch;
        searching = loading = false;
        loadingsPassed = 0;
        clicks = scans = 0;
        progress = "";
        trouble.clear();
        lastRead = null;
        scanNanos = 0;
        startedAt = SystemClock.uptimeMillis();
        refresh();
        tick(++run);
        return run;
    }

    private void stop(String message) {
        run++;
        if (!running) return;
        running = searching = loading = false;
        runEdge = -1;
        String done = clicks + " ضغطة في " + elapsed();
        refresh();
        if (message == null && lastRead != null) message = "آخر قراءة: " + showRead();
        String speed = scans == 0 ? null : String.format(Locale.US,
                "سرعة التعرف على هاتفك: %.0f مللي ثانية", scanNanos / 1e6 / scans);
        String all = done;
        if (message != null) all = message + "\n" + all;
        if (!trouble.isEmpty()) all += "\n" + String.join("\n", trouble.subList(0, Math.min(3, trouble.size())));
        if (speed != null) all += "\n" + speed;
        toast(all);
    }

    /** Clicks through a sequence, then runs done; waitAtEnd keeps the last button's wait. */
    private void clickNext(int id, Sequence q, Supplier<String> note, boolean waitAtEnd, Runnable done) {
        if (id != run) return;
        if (q.finished()) {
            done.run();
            return;
        }
        if (loading) {
            main.postDelayed(() -> clickNext(id, q, note, waitAtEnd, done), 30);
            return;
        }
        progress = note.get();
        showStatus();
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
        return panelBounds().contains(p.x, p.y);
    }

    private Rect panelBounds() {
        int[] at = new int[2];
        View v = panel;
        if (v == null) return new Rect();
        v.getLocationOnScreen(at);
        return new Rect(at[0], at[1], at[0] + v.getWidth(), at[1] + v.getHeight());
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
            if (result > 0) loadingsPassed = 0;
            if (!searching) clicks += Math.max(0, result);
            showStatus();
            if (limit > 0 && clicks >= limit) {
                buzz(200);
                stop("اكتمل العدد المحدد");
            } else {
                next.accept(result);
            }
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
        List<ImageMatcher.Picture> images = Templates.load(this, Templates.IMAGES);
        ImageMatcher.Match[] seen = new ImageMatcher.Match[images.size()];
        ImageMatcher.Match[] last = new ImageMatcher.Match[images.size()];
        Point[] pressed = new Point[images.size()];
        long[] pressedAt = new long[images.size()];
        boolean[] checked = new boolean[images.size()]; // whether seen[i] is about the current screen
        Steady[] steady = new Steady[images.size()];
        Arrays.setAll(steady, i -> new Steady(prefs.steady()));
        long pause = IDLE_MS;
        while (id == run) {
            if (look(id, pause)) Arrays.fill(checked, false);
            long current = shotAt;
            if (screen == null) continue;
            if (loading) {
                pause = 50;
                for (Steady s : steady) s.ready(null, current);
                continue;
            }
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
                boolean ready = steady[i].ready(m, current);
                if (m == null) continue;
                if (!ready) {
                    pause = Math.min(pause, 10);
                    continue;
                }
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

    // ---- Troops ----

    /** Chooses a troop and puts it down where the game allows, until none are left. */
    private void deploy(int id, Step s, List<Step> plan, List<int[]> landed, String note, int number) {
        if (reader == null) reader = new NumberReader();
        knownCount = Numbers.NONE;
        long left = firstCount(id, s);
        if (id != run || left == 0) return;
        if (left == Numbers.NONE) {
            fail(id, "الخطوة " + number + ": لم أجد عدد الجيش");
            return;
        }
        List<int[]> ground = Landing.ground(s.zone[0], s.zone[1], s.zone[2], s.zone[3]);
        // Never choose another troop by accident, or press the panel.
        Rect ours = panelBounds();
        ground.removeIf(p -> ours.contains(p[0], p[1])
                || plan.stream().anyMatch(o -> o.type == Step.TROOPS && rect(o.box).contains(p[0], p[1])));
        List<int[]> known = new ArrayList<>(landed);
        known.removeIf(p -> !rect(s.zone).contains(p[0], p[1]));
        Landing plans = new Landing(ground, known, s.count);
        choose(id, s, note, left);
        int unread = 0;
        while (id == run && left > 0) {
            List<int[]> places = plans.next(left);
            if (places.isEmpty()) {
                if (!plans.restart()) break;
                choose(id, s, note, left); // perhaps it was not chosen
                continue;
            }
            List<Step> taps = new ArrayList<>();
            for (int[] p : places) {
                Step t = new Step(p[0], p[1]);
                t.interval = s.interval;
                taps.add(t);
            }
            String now = note + "\nبقي " + left;
            play(id, new Sequence(taps, 1, prefs.interval()), () -> now, true);
            long after = recount(id, s, left, places.size());
            if (after == Numbers.NONE) {
                if (++unread >= 5) break;
                plans.landed(0);
                continue;
            }
            unread = 0;
            plans.landed(left - after);
            left = after;
            status(id, note + "\nبقي " + left);
        }
        landed.removeIf(known::contains); // the ones that still work come back with the rest
        landed.addAll(plans.good());
        if (left > 0) fail(id, "الخطوة " + number + ": بقي " + left + " لم ينزل");
    }

    private void fail(int id, String what) {
        main.post(() -> {
            if (id == run && !trouble.contains(what)) trouble.add(what);
        });
    }

    private void choose(int id, Step s, String note, long left) {
        String now = note + "\nبقي " + left;
        play(id, new Sequence(Collections.singletonList(new Step(s.x, s.y)), 1, prefs.interval()), () -> now, true);
        rest(id, 150);
    }

    /** The number before anything is put down, as soon as two readings agree, or NONE when the patience ends. */
    private long firstCount(int id, Step s) {
        long before = Numbers.NONE, waited = 0, last = SystemClock.uptimeMillis();
        for (int reads = 0; id == run; reads++) {
            look(id, 60);
            long now = SystemClock.uptimeMillis();
            if (!loading) waited += now - last;
            last = now;
            if (loading || screen == null) {
                before = Numbers.NONE;
                continue;
            }
            long v = readCount(s, reads);
            if (v != Numbers.NONE && v == before) {
                remember(v);
                return v;
            }
            before = v;
            if (s.patience > 0 && waited > s.patience) break;
        }
        return Numbers.NONE;
    }

    /** The number after sending some, once it has settled; NONE when it can't be read. */
    private long recount(int id, Step s, long left, int sent) {
        Landing.Count count = new Landing.Count(left, sent);
        long started = SystemClock.uptimeMillis();
        for (int reads = 0; id == run; reads++) {
            look(id, 40);
            if (loading || screen == null) {
                count = new Landing.Count(left, sent);
                started = SystemClock.uptimeMillis();
                reads = 0;
                continue;
            }
            long v = readCount(s, reads);
            boolean settled = count.read(v);
            if (v != Numbers.NONE && v == count.value()) remember(v);
            if (settled) break;
            long passed = shotAt - started; // what matters is when the screen was seen, not when it was read
            if (passed > LANDING_MS && (count.value() != Numbers.NONE || (reads >= 5 && passed > 3 * LANDING_MS))) break;
        }
        return count.value();
    }

    /** The picture read last is certain to show this amount. */
    private void remember(long v) {
        knownLook = lastLook;
        knownCount = v;
    }

    /** Reading takes time, so a picture that is exactly the same as a known one is not read again. */
    private long readCount(Step s, int way) {
        long look = 17;
        for (int y = Math.max(0, s.box[1]); y < Math.min(screen.h, s.box[3]); y++) {
            for (int x = Math.max(0, s.box[0]); x < Math.min(screen.w, s.box[2]); x++) {
                look = look * 1_000_003 + screen.argb[y * screen.w + x];
            }
        }
        lastLook = look;
        if (knownCount != Numbers.NONE && look == knownLook) return knownCount;
        long started = SystemClock.elapsedRealtimeNanos();
        long v = reader.count(screen, rect(s.box), way);
        scanNanos += SystemClock.elapsedRealtimeNanos() - started;
        scans++;
        return v;
    }

    // ---- Numbers ----

    /** Reads the numbers and presses the search buttons until they are high enough. */
    private void hunt(int id, List<Rule> wanted, List<Step> next, String note) {
        if (reader == null) reader = new NumberReader();
        for (int round = 1; id == run; round++) {
            String now = note + "\nبحث " + round;
            status(id, now);
            if (enough(id, wanted)) {
                String message = "وجدت المطلوب: " + showRead();
                main.post(() -> {
                    if (id != run) return;
                    buzz(300);
                    toast(message);
                });
                return;
            }
            if (id != run || next.isEmpty()) continue; // without search buttons, just keep watching
            searching = true;
            play(id, new Sequence(next, 1, prefs.interval()), () -> now, true);
            searching = false;
        }
    }

    /**
     * Whether the numbers now on the screen are high enough. A number counts once two readings agree. They
     * are taken moments apart, so values still counting up are not trusted, and each prepares the picture
     * differently, so one that is misread once is not simply misread again.
     */
    private boolean enough(int id, List<Rule> wanted) {
        long[] min = new long[wanted.size()], before = null, earlier = null;
        for (int i = 0; i < min.length; i++) min[i] = wanted.get(i).min;
        boolean any = prefs.anyNumber();
        long deadline = SystemClock.uptimeMillis() + prefs.readTime();
        int reads = 0, sinceChange = 0;
        while (id == run) {
            boolean changed = look(id, reads == 0 ? 10 : STEADY_MS);
            if (changed) sinceChange = 0;
            if (loading) { // start over once it is gone
                before = earlier = null;
                reads = sinceChange = 0;
                deadline = SystemClock.uptimeMillis() + prefs.readTime();
                continue;
            }
            // However slow the phone is, take enough readings before giving up.
            boolean late = SystemClock.uptimeMillis() > deadline;
            if (screen == null) {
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
            for (int i = 0; i < now.length; i++) now[i] = reader.read(screen, wanted.get(i).box, reads);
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
            if (changed) SystemClock.sleep(STEADY_MS);
        }
        return false;
    }

    private String showRead() {
        StringBuilder b = new StringBuilder();
        for (long v : lastRead) b.append(b.length() > 0 ? " · " : "").append(Numbers.show(v));
        return b.toString();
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
        awaitOnly(id, done);
        return ok[0];
    }
}
