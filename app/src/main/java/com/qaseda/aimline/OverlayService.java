package com.qaseda.aimline;

import com.qaseda.engine.Planner;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Owns the overlay windows: the lines, one small window per handle, the power/spin pad and the menu. */
public class OverlayService extends Service {
    static final String STOP = "com.qaseda.aimline.STOP";
    static final String CONSENT = "com.qaseda.aimline.CONSENT";
    private static final String CHANNEL = "overlay";
    /**
     * Android 12+ discards touches that pass through another app's overlay when it is more than
     * 80% opaque, which would leave the game underneath unresponsive.
     */
    private static final float PASS_THROUGH_ALPHA = 0.78f;

    final Model model = new Model();
    private final HandleView[] handles = new HandleView[Model.COUNT];
    private WindowManager wm;
    private SharedPreferences prefs;
    private LinesView lines;
    private PadView pad;
    private WindowManager.LayoutParams padParams;
    private Screen screen;
    private boolean scanning;
    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout menu;
    private TextView menuButton;
    private LinearLayout items;
    private WindowManager.LayoutParams menuParams;
    private TextView lockItem, tableItem, padItem, levelItem, speedItem, marksItem, spinItem, blackItem;
    private AutoPlayer auto;
    private boolean autoAfterConsent;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private int w, h;
    private float dp;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        boolean consent = intent != null && CONSENT.equals(intent.getAction());
        startInForeground(consent || screen != null);
        if ((intent != null && STOP.equals(intent.getAction())) || !Settings.canDrawOverlays(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (lines == null) showOverlay();
        if (consent) openScreen(intent);
        return START_STICKY;
    }

    private void startInForeground(boolean capture) {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, OverlayService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_app)
                .setContentTitle(getString(R.string.running))
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, getString(R.string.stop), stop).build())
                .build();
        if (Build.VERSION.SDK_INT < 29) {
            startForeground(1, n);
            return;
        }
        // The capture type may only be claimed once the user has agreed to it.
        int type = capture ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION : 0;
        if (Build.VERSION.SDK_INT >= 34) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
        startForeground(1, n, type);
    }

    private void showOverlay() {
        wm = getSystemService(WindowManager.class);
        prefs = getSharedPreferences("aim2", Context.MODE_PRIVATE);
        model.load(prefs);
        dp = getResources().getDisplayMetrics().density;
        measureScreen();

        lines = new LinesView(this, model);
        WindowManager.LayoutParams p = params(w, h, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        p.alpha = PASS_THROUGH_ALPHA;
        wm.addView(lines, p);

        for (int i = 0; i < Model.COUNT; i++) {
            final int kind = i;
            handles[i] = new HandleView(this, model, i, new HandleView.OnDrag() {
                @Override
                public void drag(float dx, float dy) {
                    model.move(kind, model.x[kind] + dx / w, model.y[kind] + dy / h);
                    wm.updateViewLayout(handles[kind], handleParams(kind));
                    lines.changed();
                }

                @Override
                public void done() {
                    model.save(prefs);
                }
            });
            wm.addView(handles[i], handleParams(i));
        }
        buildPad();
        buildMenu();
        refresh();
    }

    @SuppressWarnings("deprecation")
    private void measureScreen() {
        if (Build.VERSION.SDK_INT >= 30) {
            w = wm.getMaximumWindowMetrics().getBounds().width();
            h = wm.getMaximumWindowMetrics().getBounds().height();
        } else {
            Point size = new Point();
            wm.getDefaultDisplay().getRealSize(size);
            w = size.x;
            h = size.y;
        }
    }

    /** All windows share the same origin: the physical top-left corner, ignoring bars and cutouts. */
    private WindowManager.LayoutParams params(int width, int height, int extraFlags) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | extraFlags,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= 30) {
            p.setFitInsetsTypes(0);
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        } else if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return p;
    }

    private WindowManager.LayoutParams handleParams(int i) {
        int size = Math.round((i >= Model.FIRST_BALL && i < Model.POWER_ZERO ? 30 : 40) * dp);
        WindowManager.LayoutParams p = params(size, size, 0);
        p.x = Math.round(model.x[i] * w - size / 2f);
        p.y = Math.round(model.y[i] * h - size / 2f);
        return p;
    }

    private void buildPad() {
        pad = new PadView(this, model, new PadView.Listener() {
            @Override
            public void changed() {
                lines.changed();
            }

            @Override
            public void done() {
                model.save(prefs);
            }

            @Override
            public void movePad(float dx, float dy) {
                placePad(padParams.x + Math.round(dx), padParams.y + Math.round(dy));
            }
        });
        padParams = params(Math.round(PadView.WIDTH * dp), Math.round(PadView.HEIGHT * dp), 0);
        wm.addView(pad, padParams);
        placePad(w - padParams.width, h - padParams.height);
    }

    private void placePad(int x, int y) {
        padParams.x = Math.max(0, Math.min(w - padParams.width, x));
        padParams.y = Math.max(0, Math.min(h - padParams.height, y));
        wm.updateViewLayout(pad, padParams);
    }

    private void openScreen(Intent consent) {
        if (screen != null) screen.close();
        Intent data = consent.getParcelableExtra("data");
        screen = new Screen(this, consent.getIntExtra("code", 0), data, w, h, () -> screen = null);
        // Give the consent dialog time to leave the screen.
        main.postDelayed(autoAfterConsent ? this::startAuto : this::scan, 700);
        autoAfterConsent = false;
    }

    /** Hides the overlay for a moment, so the picture holds only the game. */
    private void scan() {
        if (lines == null || scanning || auto != null) return;
        if (screen == null) {
            autoAfterConsent = false;
            askForScreen();
            return;
        }
        scanning = true;
        items.setVisibility(View.GONE);
        setShown(false);
        main.postDelayed(() -> {
            if (screen == null) scanned(null);
            else screen.grab(w, h, this::scanned);
        }, 250);
    }

    private void askForScreen() {
        startActivity(new Intent(this, ScanActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void startAuto() {
        if (lines == null || scanning || auto != null) return;
        if (GestureService.instance == null) {
            Toast.makeText(this, R.string.need_gestures, Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        if (screen == null) {
            autoAfterConsent = true;
            askForScreen();
            return;
        }
        // Find the table first, so nothing needs placing by hand.
        scanning = true;
        items.setVisibility(View.GONE);
        setShown(false);
        main.postDelayed(() -> {
            if (screen == null) beginAuto(null);
            else screen.grab(w, h, this::beginAuto);
        }, 250);
    }

    private void beginAuto(int[] px) {
        scanning = false;
        if (lines == null) return;
        if (px != null && px.length == w * h) model.fit(Layout.find(px, w, h), w, h);
        model.marks = false;
        menuButton.setText("■");
        // The button stays visible as the way to stop, so keep it clear of the cloth being scanned.
        placeMenu(0, 0);
        auto = new AutoPlayer(new GamePort(), model.level, model.speed,
                controls(), model.neverBlack, Math.max(0.3, model.spinScale), new Random());
        showForAuto(false);
        auto.start();
    }

    private AutoPlayer.Controls controls() {
        AutoPlayer.Controls c = new AutoPlayer.Controls();
        c.zero = at(Model.POWER_ZERO);
        c.full = at(Model.POWER_FULL);
        c.spinMode = model.spinMode;
        c.spinCenter = at(Model.SPIN_CENTER);
        c.spinEdge = at(Model.SPIN_EDGE);
        c.spinOpen = at(Model.SPIN_OPEN);
        c.spinClose = at(Model.SPIN_CLOSE);
        return c;
    }

    private double[] at(int i) {
        return new double[] {model.x[i] * w, model.y[i] * h};
    }

    private void showForAuto(boolean linesToo) {
        setShown(false);
        menu.setVisibility(View.VISIBLE);
        lines.setVisibility(linesToo ? View.VISIBLE : View.GONE);
    }

    private final class GamePort implements AutoPlayer.Port {
        @Override
        public void look(Consumer<Planner.Scene> then) {
            showForAuto(false);
            int gw = w, gh = h;
            main.postDelayed(() -> {
                if (screen == null) then.accept(null);
                else screen.grab(gw, gh, px -> {
                    if (px == null || worker.isShutdown()) {
                        then.accept(null);
                        return;
                    }
                    worker.execute(() -> {
                        Layout l = model.players(px, gw, gh);
                        Planner.Scene scene = model.scene(model.detect(px, gw, gh, l.turn != Layout.UNKNOWN), l, gw, gh);
                        main.post(() -> then.accept(scene));
                    });
                });
            }, 80);
        }

        @Override
        public void drag(double[][] points, int ms, Consumer<Boolean> then) {
            if (GestureService.instance == null) then.accept(false);
            else GestureService.instance.drag(points, ms, then);
        }

        @Override
        public void later(long ms, Runnable then) {
            main.postDelayed(then, ms);
        }

        @Override
        public void compute(Supplier<Planner.Shot> work, Consumer<Planner.Shot> then) {
            worker.execute(() -> {
                Planner.Shot shot = work.get();
                main.post(() -> then.accept(shot));
            });
        }

        @Override
        public void show(Planner.Scene s, Planner.Shot shot) {
            model.move(Model.CUE, (float) s.cue[0] / w, (float) s.cue[1] / h);
            model.move(Model.AIM, (float) (s.cue[0] + 0.15 * h * Math.cos(shot.angle)) / w,
                    (float) (s.cue[1] + 0.15 * h * Math.sin(shot.angle)) / h);
            model.balls = Math.min(Model.MAX_BALLS, s.balls.size());
            for (int i = 0; i < model.balls; i++) {
                model.move(Model.FIRST_BALL + i, (float) s.balls.get(i)[0] / w, (float) s.balls.get(i)[1] / h);
            }
            model.power = (float) shot.power;
            model.spin((float) (shot.spinX * s.spin), (float) (shot.spinY * s.spin));
            showForAuto(true);
            lines.fadeIn();
            lines.changed();
        }

        @Override
        public long now() {
            return SystemClock.uptimeMillis();
        }

        @Override
        public void learned(double maxSpeed, double spin) {
            if (model.spinMode != AutoPlayer.SPIN_OFF) model.spinScale = (float) spin;
            model.maxSpeed = (float) Math.max(0.6, Math.min(8, maxSpeed));
        }

        @Override
        public void ended(AutoPlayer.End why) {
            auto = null;
            if (lines == null) return;
            model.save(prefs);
            menuButton.setText("🎱");
            for (int i = 0; i < Model.COUNT; i++) wm.updateViewLayout(handles[i], handleParams(i));
            pad.invalidate();
            refresh();
            int[] text = {R.string.auto_stopped, R.string.auto_cleared, R.string.auto_no_picture,
                    R.string.auto_no_cue, R.string.auto_not_shooting, R.string.auto_cannot_aim, R.string.auto_touched,
                    R.string.auto_black_left, R.string.auto_no_black,
                    R.string.auto_no_turn};
            Toast.makeText(OverlayService.this, text[why.ordinal()], Toast.LENGTH_LONG).show();
        }
    }

    private void scanned(int[] px) {
        scanning = false;
        if (lines == null) return;
        setShown(true);
        int found = 0;
        if (px != null && px.length == w * h) {
            model.fit(Layout.find(px, w, h), w, h);
            Detector d = model.detect(px, w, h, model.players(px, w, h).turn != Layout.UNKNOWN);
            found = d.balls.size();
            model.apply(d, w, h);
            model.save(prefs);
            for (int i = 0; i < Model.COUNT; i++) {
                wm.updateViewLayout(handles[i], handleParams(i));
                handles[i].invalidate();
            }
        }
        refresh();
        Toast.makeText(this, found == 0 ? getString(R.string.scan_failed)
                : getString(R.string.scan_found, found), Toast.LENGTH_SHORT).show();
    }

    private void setShown(boolean shown) {
        int v = shown ? View.VISIBLE : View.GONE;
        lines.setVisibility(v);
        lines.animate().cancel();
        lines.setAlpha(1);
        menu.setVisibility(v);
        pad.setVisibility(shown && model.pad ? View.VISIBLE : View.GONE);
        for (int i = 0; i < Model.COUNT; i++) {
            handles[i].setVisibility(shown && model.handleVisible(i) ? View.VISIBLE : View.GONE);
        }
    }

    private void buildMenu() {
        menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        TextView button = item("🎱", null);
        button.setTextSize(20);
        menu.addView(button);
        menuButton = button;

        items = new LinearLayout(this);
        items.setOrientation(LinearLayout.VERTICAL);
        items.setVisibility(View.GONE);
        menu.addView(items);
        TextView[] row = addPair(R.string.auto, v -> startAuto(), R.string.level,
                v -> model.level = (model.level + 1) % 3);
        levelItem = row[1];
        row = addPair(R.string.speed, v -> model.speed = (model.speed + 1) % 3, R.string.marks, v -> {
            model.marks = !model.marks || model.locked;
            model.locked = false;
        });
        speedItem = row[0];
        marksItem = row[1];
        row = addPair(R.string.scan, v -> scan(), R.string.lock, v -> model.locked = !model.locked);
        lockItem = row[1];
        row = addPair(R.string.table, v -> {
            model.table = !model.table || model.locked;
            model.locked = false;
        }, R.string.pad, v -> model.pad = !model.pad);
        tableItem = row[0];
        padItem = row[1];
        addPair(R.string.ball_add, v -> model.balls = Math.min(Model.MAX_BALLS, model.balls + 1),
                R.string.ball_remove, v -> model.balls = Math.max(0, model.balls - 1));
        addPair(R.string.speed_up, v -> model.maxSpeed = Math.min(8f, model.maxSpeed * 1.06f),
                R.string.speed_down, v -> model.maxSpeed = Math.max(0.6f, model.maxSpeed / 1.06f));
        addPair(R.string.size_up, v -> model.ball = Math.min(0.04f, model.ball + 0.001f),
                R.string.size_down, v -> model.ball = Math.max(0.006f, model.ball - 0.001f));
        row = addPair(R.string.spin_off, v -> {
            model.spinMode = (model.spinMode + 1) % 3;
            model.marks = model.spinMode != AutoPlayer.SPIN_OFF;
            model.locked = false;
        }, R.string.black_never, v -> model.neverBlack = !model.neverBlack);
        spinItem = row[0];
        blackItem = row[1];
        add(v -> stopSelf()).setText(R.string.close);

        menuParams = params(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, 0);
        menuParams.x = Math.round(8 * dp);
        menuParams.y = Math.round(8 * dp);
        makeDraggable(button);
        wm.addView(menu, menuParams);
    }

    private TextView add(View.OnClickListener action) {
        TextView t = action(action);
        items.addView(t);
        return t;
    }

    /** Two buttons side by side, to keep the menu short enough for a landscape phone. */
    private TextView[] addPair(int plus, View.OnClickListener onPlus, int minus, View.OnClickListener onMinus) {
        LinearLayout row = new LinearLayout(this);
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        TextView a = action(onPlus), b = action(onMinus);
        a.setText(plus);
        b.setText(minus);
        row.addView(a, half);
        row.addView(b, half);
        items.addView(row);
        return new TextView[] {a, b};
    }

    private TextView action(View.OnClickListener action) {
        return item("", v -> {
            action.onClick(v);
            if (!scanning && auto == null) refresh();
            model.save(prefs);
        });
    }

    private TextView item(String text, View.OnClickListener click) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(13);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(Math.round(44 * dp));
        t.setMinHeight(Math.round(32 * dp));
        t.setPadding(Math.round(10 * dp), 0, Math.round(10 * dp), 0);
        t.setOnClickListener(click);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE6101A40);
        bg.setStroke(Math.round(dp), 0xFF3D63D8);
        bg.setCornerRadius(8 * dp);
        t.setBackground(bg);
        return t;
    }

    /** Tap opens or closes the menu; drag moves it. */
    @SuppressLint("ClickableViewAccessibility")
    private void makeDraggable(View button) {
        int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        button.setOnClickListener(v -> {
            if (auto != null) auto.stop();
            else items.setVisibility(items.getVisibility() == View.GONE ? View.VISIBLE : View.GONE);
        });
        button.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startX, startY;
            private boolean dragging;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = menuParams.x;
                        startY = menuParams.y;
                        dragging = false;
                        break;
                    case MotionEvent.ACTION_MOVE:
                        dragging |= Math.hypot(dx, dy) > slop;
                        if (dragging) placeMenu(startX + Math.round(dx), startY + Math.round(dy));
                        break;
                    case MotionEvent.ACTION_UP:
                        if (!dragging) v.performClick();
                        break;
                    default:
                }
                return true;
            }
        });
    }

    /** Keeps the button itself on screen, so the menu can always be reached. */
    private void placeMenu(int x, int y) {
        int size = Math.round(44 * dp);
        menuParams.x = Math.max(0, Math.min(w - size, x));
        menuParams.y = Math.max(0, Math.min(h - size, y));
        wm.updateViewLayout(menu, menuParams);
    }

    private void refresh() {
        lockItem.setText(model.locked ? R.string.unlock : R.string.lock);
        tableItem.setAlpha(model.table ? 1f : 0.6f);
        padItem.setAlpha(model.pad ? 1f : 0.6f);
        marksItem.setAlpha(model.marks ? 1f : 0.6f);
        spinItem.setText(new int[] {R.string.spin_off, R.string.spin_direct, R.string.spin_popup}[model.spinMode]);
        blackItem.setText(model.neverBlack ? R.string.black_never : R.string.black_last);
        levelItem.setText(new int[] {R.string.level_natural, R.string.level_pro, R.string.level_perfect}[model.level]);
        speedItem.setText(new int[] {R.string.speed_slow, R.string.speed_normal, R.string.speed_fast}[model.speed]);
        setShown(true);
        lines.changed();
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (lines == null) return;
        if (auto != null) auto.stop();
        measureScreen();
        WindowManager.LayoutParams p = (WindowManager.LayoutParams) lines.getLayoutParams();
        p.width = w;
        p.height = h;
        wm.updateViewLayout(lines, p);
        for (int i = 0; i < Model.COUNT; i++) wm.updateViewLayout(handles[i], handleParams(i));
        placePad(padParams.x, padParams.y);
        placeMenu(menuParams.x, menuParams.y);
    }

    @Override
    public void onDestroy() {
        if (auto != null) auto.stop();
        worker.shutdown();
        main.removeCallbacksAndMessages(null);
        if (screen != null) screen.close();
        if (lines != null) {
            lines.close();
            wm.removeView(lines);
            wm.removeView(pad);
            for (HandleView v : handles) wm.removeView(v);
            wm.removeView(menu);
            lines = null;
        }
        super.onDestroy();
    }
}
