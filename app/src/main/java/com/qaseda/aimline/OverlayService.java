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
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Owns the overlay windows: the lines, one small window per handle, the power/spin pad and the menu. */
public class OverlayService extends Service {
    static final String STOP = "com.qaseda.aimline.STOP";
    static final String CONSENT = "com.qaseda.aimline.CONSENT", DECLINED = "com.qaseda.aimline.DECLINED";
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
    private TextView lockItem, tableItem, padItem, levelItem, speedItem, mineItem, marksItem, spinItem, blackItem;
    private AutoPlayer auto;
    /** What to do once the screen may be seen. */
    private Runnable afterConsent;
    private TeachView teach;
    private TextView banner;
    private TextView messageItem;
    private String settings;
    /** The last picture taken, kept only in memory unless the user saves it. */
    private int[] lastPicture;
    private int lastW, lastH;
    private String lastMessage = "";
    /** Whether the balls are being found and marked all the time. */
    private boolean live;
    private LiveReader reader;
    /** The power to show lines for while the game's own control is at rest. */
    private float restPower;
    private boolean askedToShare;
    private TextView liveItem;
    /** What the auto player has met so far, told when it stops. */
    private String seen = "";
    private final DisplayManager.DisplayListener rotation = new DisplayManager.DisplayListener() {
        @Override
        public void onDisplayAdded(int id) {
        }

        @Override
        public void onDisplayRemoved(int id) {
        }

        @Override
        public void onDisplayChanged(int id) {
            if (id == Display.DEFAULT_DISPLAY) fitScreen();
        }
    };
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
        boolean declined = intent != null && DECLINED.equals(intent.getAction());
        if (lines == null) showOverlay();
        else if (!consent && !declined) useSettings();
        if (declined && afterConsent != null) {
            Runnable next = afterConsent;
            afterConsent = null;
            // Where there is another way of looking it goes on without.
            if (canLook()) main.postDelayed(next, 500);
        }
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
        openSettings();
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
        getSystemService(DisplayManager.class).registerDisplayListener(rotation, main);
    }

    /** Each game keeps its own settings, as its controls are in different places. */
    private String settingsName() {
        String game = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).getString(MainActivity.GAME, null);
        return game == null ? "aim2" : "aim2-" + game;
    }

    private void openSettings() {
        settings = settingsName();
        prefs = getSharedPreferences(settings, Context.MODE_PRIVATE);
        model.load(prefs);
        File file = looksFile();
        model.looks = null;
        worker.execute(() -> {
            Taught t = Taught.load(file);
            main.post(() -> {
                // Meanwhile another game may have been chosen, or this one shown anew.
                if (t != null && file.equals(looksFile()) && model.looks == null) model.looks = t;
            });
        });
    }

    private File looksFile() {
        return new File(getFilesDir(), settings + ".looks");
    }

    /** Changes over if another game has been chosen since. */
    private void useSettings() {
        if (settingsName().equals(settings) || scanning || teach != null) return;
        if (auto != null) auto.stop();
        model.copy(new Model());
        openSettings();
        placeHandles();
        pad.invalidate();
        refresh();
    }

    private void placeHandles() {
        for (int i = 0; i < Model.COUNT; i++) {
            wm.updateViewLayout(handles[i], handleParams(i));
            handles[i].invalidate();
        }
    }

    /** From the display itself: a service's own window metrics can lag behind the game's rotation. */
    @SuppressWarnings("deprecation")
    private void measureScreen() {
        Point size = new Point();
        getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(size);
        w = size.x;
        h = size.y;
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
                restPower = model.power;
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
        main.postDelayed(afterConsent == null ? this::scan : afterConsent, 700);
        afterConsent = null;
    }

    /** Hides the overlay for a moment, so the picture holds only the game. */
    private void scan() {
        picture(this::scan, this::scanned);
    }

    /** Takes one picture of the bare game, or asks for permission and then starts over with retry. */
    private void picture(Runnable retry, Consumer<int[]> then) {
        if (lines == null || scanning || auto != null || teach != null) return;
        stopLive();
        if (!canLook()) {
            afterConsent = retry;
            askForScreen();
            return;
        }
        scanning = true;
        items.setVisibility(View.GONE);
        setShown(false);
        main.postDelayed(() -> grab(px -> {
            scanning = false;
            if (lines != null) then.accept(px);
        }), 250);
    }

    private void grab(Consumer<int[]> then) {
        fitScreen();
        int gw = w, gh = h;
        if (GestureService.canLook()) {
            GestureService.instance.look((px, pw, ph) -> {
                if (lines == null) return;
                fitScreen();
                // Some phones picture the screen finer or coarser than apps see it.
                if (px != null && (pw != w || ph != h) && Math.abs((double) pw / ph * h / w - 1) < 0.02) {
                    px = scaled(px, pw, ph, w, h);
                    pw = w;
                    ph = h;
                }
                if (px == null || pw != w || ph != h || blank(px)) px = null;
                else {
                    lastPicture = px;
                    lastW = pw;
                    lastH = ph;
                }
                if (px == null && screen != null) grabShared(w, h, then);
                else then.accept(px);
            });
            return;
        }
        grabShared(gw, gh, then);
    }

    private static int[] scaled(int[] px, int pw, int ph, int w, int h) {
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) out[y * w + x] = px[y * ph / h * pw + x * pw / w];
        return out;
    }

    /** Some games forbid pictures; they come out all black. */
    private static boolean blank(int[] px) {
        for (int i = 0; i < px.length; i += 997) if ((px[i] & 0xFFFFFF) != 0) return false;
        return true;
    }

    private boolean canLook() {
        return GestureService.canLook() || screen != null;
    }

    /** Through screen sharing, for phones where the accessibility service cannot take pictures. */
    private void grabShared(int gw, int gh, Consumer<int[]> then) {
        if (screen == null) {
            then.accept(null);
            return;
        }
        screen.grab(gw, gh, px -> {
            // Turned meanwhile: a picture of the wrong shape is no use.
            if (px != null && (gw != w || gh != h)) px = null;
            if (px != null) {
                lastPicture = px;
                lastW = gw;
                lastH = gh;
            }
            then.accept(px);
        });
    }

    private void stopLive() {
        if (live && model.power != restPower) model.power = restPower;
        live = false;
        reader = null;
        main.removeCallbacks(liveTick);
        if (lines == null) return;
        lines.mark(null, 0);
        lines.setFaded(false);
    }

    /** Draws the lines for whatever happens on the table, as it happens. */
    private void startLive() {
        if (live) {
            stopLive();
            return;
        }
        picture(() -> {
            if (!live) startLive();
        }, px -> {
            live = px != null;
            refresh();
            if (!live) {
                message(getString(R.string.auto_no_picture));
                return;
            }
            restPower = model.power;
            int gw = w, gh = h;
            worker.execute(() -> {
                java.util.List<double[][]> bars = model.prepare(px, gw, gh);
                main.post(() -> {
                    if (!live || lines == null) return;
                    placeHandles();
                    reader = new LiveReader(model, bars);
                    follow(px, false);
                });
            });
        });
    }

    /** Smoothest with the screen shared, which shows every change at once; asks for that once. */
    private void liveByHand() {
        if (!live && screen == null && !askedToShare && !scanning && auto == null && teach == null) {
            askedToShare = true;
            afterConsent = this::startLive;
            askForScreen();
            return;
        }
        startLive();
    }

    /** As if sharing the screen had been declined; for tests, where nobody can answer. */
    void startLiveAsShared() {
        afterConsent = null;
        startLive();
    }

    private final Runnable liveTick = this::lookAgain;

    private void lookAgain() {
        if (!live || lines == null || reader == null) return;
        if (screen != null && !screen.fresh()) {
            // Nothing on the screen has changed.
            main.postDelayed(liveTick, 16);
            return;
        }
        Consumer<int[]> then = px -> {
            if (!live || lines == null) return;
            if (px == null) main.postDelayed(liveTick, 600);
            else follow(px, true);
        };
        if (screen == null) grab(then);
        else grabShared(w, h, px -> {
            if (px == null && live) grab(then);
            else then.accept(px);
        });
    }

    private void follow(int[] px, boolean drawnOver) {
        int gw = w, gh = h;
        LinesView over = lines;
        LiveReader by = reader;
        int[][] windows = {place(pad), place(menu)};
        worker.execute(() -> {
            LiveReader.Reading r = null;
            try {
                boolean[] covered = drawnOver ? over.covered(gw, gh) : null;
                if (covered != null) for (int[] p : windows) cover(covered, p, gw, gh);
                r = by.read(px, gw, gh, covered, LinesView.MASK_SCALE);
            } catch (RuntimeException e) {
                // One odd picture must not end everything; the next may go well.
                android.util.Log.e("AimLine", "live", e);
            }
            LiveReader.Reading seen = r;
            main.post(() -> {
                if (!live || lines == null || by != reader) return;
                if (seen != null) showLive(seen, gw, gh);
                main.postDelayed(liveTick, screen != null ? 4 : 30);
            });
        });
    }

    /** Where one of our windows is on the screen, or null while it is not shown. */
    private static int[] place(View v) {
        if (v == null || v.getVisibility() != View.VISIBLE) return null;
        WindowManager.LayoutParams p = (WindowManager.LayoutParams) v.getLayoutParams();
        return new int[] {p.x, p.y, p.x + v.getWidth(), p.y + v.getHeight()};
    }

    private static void cover(boolean[] covered, int[] p, int w, int h) {
        if (p == null) return;
        int k = LinesView.MASK_SCALE, cw = (w + k - 1) / k;
        for (int y = Math.max(0, p[1] / k); y <= Math.min(h - 1, p[3]) / k; y++) {
            for (int x = Math.max(0, p[0] / k); x <= Math.min(w - 1, p[2]) / k; x++) covered[y * cw + x] = true;
        }
    }

    private void showLive(LiveReader.Reading r, int gw, int gh) {
        Detector d = r.seen;
        // Without a cue in sight a line would point anywhere.
        if (d == null || r.moving || !d.cueFound || d.aim == null) {
            lines.setFaded(true);
            return;
        }
        model.apply(d, gw, gh);
        float power = r.power > 0.02 ? (float) r.power : restPower;
        if (Math.abs(power - model.power) > 0.004f || r.spin != null) {
            model.power = power;
            if (r.spin != null) model.spin((float) r.spin[0], (float) r.spin[1]);
            pad.invalidate();
        }
        double[][] marks = new double[d.balls.size()][];
        for (int i = 0; i < marks.length; i++) {
            marks[i] = new double[] {d.balls.get(i).x, d.balls.get(i).y, i < r.kinds.length ? r.kinds[i] : LinesView.BALL};
        }
        lines.mark(marks, d.radius);
        lines.setFaded(false);
        lines.changed();
    }

    private void askForScreen() {
        startActivity(new Intent(this, ScanActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void startAuto() {
        if (lines == null || scanning || auto != null || teach != null) return;
        if (GestureService.instance == null) {
            Toast.makeText(this, R.string.need_gestures, Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        // Find the table first, so nothing needs placing by hand.
        picture(this::startAuto, this::beginAuto);
    }

    private void startTeaching() {
        picture(this::startTeaching, px -> {
            if (px == null) {
                if (GestureService.canLook() && screen == null) {
                    GestureService.cannotLook();
                    startTeaching();
                    return;
                }
                refresh();
                message(getString(R.string.auto_no_picture));
                return;
            }
            if (!model.taught) model.suggestCloth(Layout.find(px, w, h), w, h);
            teach = new TeachView(this, model, px, w, h, new TeachView.Listener() {
                @Override
                public void openSpin() {
                    teach.setVisibility(View.GONE);
                    banner = item(getString(R.string.teach_open_spin), v -> {
                        hideBanner();
                        teach.setVisibility(View.VISIBLE);
                    });
                    WindowManager.LayoutParams p = params(WindowManager.LayoutParams.WRAP_CONTENT,
                            WindowManager.LayoutParams.WRAP_CONTENT, 0);
                    p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                    wm.addView(banner, p);
                }

                @Override
                public void done(boolean finished) {
                    stopTeaching();
                    if (finished) {
                        model.save(prefs);
                        Taught looks = model.looks;
                        File file = looksFile();
                        worker.execute(() -> {
                            try {
                                looks.save(file);
                            } catch (IOException e) {
                                main.post(() -> message(getString(R.string.teach_unsaved)));
                            }
                        });
                    } else {
                        model.load(prefs);
                    }
                    placeHandles();
                    refresh();
                    if (!finished) return;
                    Toast.makeText(OverlayService.this, R.string.teach_done, Toast.LENGTH_LONG).show();
                    // At once, so that it can be seen whether it was understood.
                    startLive();
                }
            });
            wm.addView(teach, params(w, h, 0));
        });
    }

    private void hideBanner() {
        if (banner != null) wm.removeView(banner);
        banner = null;
    }

    private void stopTeaching() {
        hideBanner();
        if (teach != null) wm.removeView(teach);
        teach = null;
    }

    /** Shows a message that stays in the menu, as a toast is easily missed during a game. */
    private void message(String text) {
        lastMessage = text;
        messageItem.setText(text);
        messageItem.setVisibility(View.VISIBLE);
        items.setVisibility(View.VISIBLE);
    }

    private void saveReport() {
        if (lastPicture == null || Build.VERSION.SDK_INT < 29) {
            message(getString(R.string.report_none));
            return;
        }
        boolean saved = Report.save(this, Report.draw(lastPicture, lastW, lastH, model, lastMessage));
        message(getString(saved ? R.string.report_saved : R.string.report_none));
    }

    private void beginAuto(int[] px) {
        if (GestureService.instance == null) {
            refresh();
            message(getString(R.string.need_gestures));
            return;
        }
        if (px == null && GestureService.canLook() && screen == null) {
            // Try the other way of looking, which asks first.
            GestureService.cannotLook();
            startAuto();
            return;
        }
        java.util.List<double[][]> power = px == null ? new java.util.ArrayList<>() : model.prepare(px, w, h);
        if (power.isEmpty()) {
            // An unknown game: playing with guessed places would only tap at random.
            refresh();
            message(getString(px == null ? R.string.auto_no_picture : R.string.teach_first));
            return;
        }
        placeHandles();
        model.marks = false;
        menuButton.setText("■");
        // The button stays visible as the way to stop, so keep it clear of the cloth being scanned.
        placeMenu(0, 0);
        AutoPlayer.Controls controls = controls();
        // The player thinks of every table as lying flat.
        boolean upright = model.upright(w, h);
        if (upright) {
            for (double[][] p : power) {
                if (p == Model.PULL) continue;
                p[0] = Model.flip(p[0]);
                p[1] = Model.flip(p[1]);
            }
            controls.spinMode = AutoPlayer.SPIN_OFF;
        }
        controls.zero = power.get(0)[0];
        controls.full = power.get(0)[1];
        controls.others.addAll(power.subList(1, power.size()));
        auto = new AutoPlayer(new GamePort(upright), model.level, model.speed,
                controls, model.neverBlack, Math.max(0.3, model.spinScale), new Random());
        model.forgetKinds();
        showForAuto(false);
        auto.start();
    }

    private AutoPlayer.Controls controls() {
        AutoPlayer.Controls c = new AutoPlayer.Controls();
        c.zero = at(Model.POWER_ZERO);
        c.full = at(Model.POWER_FULL);
        c.spinMode = model.spinMode;
        c.mine = model.mine;
        c.game = model.game();
        c.breaks = model.breaks;
        c.sure = (model.taught || model.proven) && !model.pull;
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
        private final String[] steps = getResources().getStringArray(R.array.steps);
        private final boolean upright;
        /** For telling what worked: balls last seen, whether the cue has turned, and how touches went. */
        private int balls, shots, touches, cut;
        private boolean cueBall, turned;
        private double[] lastAim;

        GamePort(boolean upright) {
            this.upright = upright;
        }

        private double[] real(double[] p) {
            return upright ? Model.flip(p) : p;
        }

        private void note(Planner.Scene s) {
            if (s == null) return;
            balls = s.balls.size();
            cueBall = s.cue != null;
            if (s.aim == null) return;
            if (lastAim != null && touches > 0 && s.aim[0] * lastAim[0] + s.aim[1] * lastAim[1] < 0.9998) turned = true;
            lastAim = s.aim;
        }

        private String told() {
            return getString(R.string.auto_seen, balls, cueBall ? "✓" : "✗", touches, cut, turned ? "✓" : "✗", shots);
        }

        @Override
        public void doing(AutoPlayer.Step step) {
            if (step == AutoPlayer.Step.SHOOTING) shots++;
            menuButton.setText(steps[step.ordinal()] + (balls > 0 ? " " + balls : ""));
        }

        @Override
        public void powerWorks(double[] zero, double[] full) {
            model.pull = zero == null;
            if (model.pull) return;
            double[] from = real(zero), to = real(full);
            model.move(Model.POWER_ZERO, (float) from[0] / w, (float) from[1] / h);
            model.move(Model.POWER_FULL, (float) to[0] / w, (float) to[1] / h);
            model.proven = true;
        }

        @Override
        public void look(Consumer<Planner.Scene> then) {
            hideLines();
            // Only what was still on the screen a moment ago needs time to disappear.
            long wait = Math.max(0, hidden + 130 - SystemClock.uptimeMillis());
            main.postDelayed(() -> {
                grab(px -> {
                    int gw = w, gh = h;
                    if (px == null || worker.isShutdown()) {
                        then.accept(null);
                        return;
                    }
                    worker.execute(() -> {
                        Planner.Scene scene = null;
                        try {
                            scene = model.see(px, gw, gh);
                        } catch (RuntimeException e) {
                            // One odd picture must not end everything; the next look may go well.
                            android.util.Log.e("AimLine", "look", e);
                        }
                        Planner.Scene s = scene;
                        main.post(() -> {
                            note(s);
                            then.accept(s);
                        });
                    });
                });
            }, wait);
        }

        private long hidden;

        private void hideLines() {
            if (lines.getVisibility() == View.VISIBLE) hidden = SystemClock.uptimeMillis();
            showForAuto(false);
        }

        @Override
        public void drag(double[][] points, int ms, Consumer<Boolean> then) {
            if (GestureService.instance == null) {
                then.accept(false);
                return;
            }
            // Some phones drop touches that pass through another app's window; stay out of the way
            // until the cue is known to follow.
            // When playing fast they go at once, so that the next look need not wait for it.
            if (!turned || model.speed == 2) hideLines();
            double[][] at = new double[points.length][];
            for (int i = 0; i < at.length; i++) at[i] = real(points[i]);
            main.postDelayed(() -> {
                if (GestureService.instance == null) {
                    then.accept(false);
                    return;
                }
                GestureService.instance.drag(at, ms, ok -> {
                    touches++;
                    if (!ok) cut++;
                    then.accept(ok);
                });
            }, turned ? 0 : 60);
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
            double[] cue = real(s.cue), ahead = real(new double[] {
                    s.cue[0] + 5 * s.r * Math.cos(shot.angle), s.cue[1] + 5 * s.r * Math.sin(shot.angle)});
            model.move(Model.CUE, (float) cue[0] / w, (float) cue[1] / h);
            model.move(Model.AIM, (float) ahead[0] / w, (float) ahead[1] / h);
            model.balls = Math.min(Model.MAX_BALLS, s.balls.size());
            double[][] marks = new double[s.balls.size() + 1][];
            marks[0] = new double[] {cue[0], cue[1], LinesView.WHITE};
            for (int i = 0; i < s.balls.size(); i++) {
                double[] b = real(s.balls.get(i));
                marks[i + 1] = new double[] {b[0], b[1], i == s.black ? LinesView.BLACK
                        : s.stripe != null && s.stripe[i] ? LinesView.STRIPE : LinesView.BALL};
                if (i < model.balls) model.move(Model.FIRST_BALL + i, (float) b[0] / w, (float) b[1] / h);
            }
            lines.mark(marks, s.r);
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
        public void learned(Planner.Scene game) {
            model.learn(game);
        }

        @Override
        public void broke(String record) {
            model.breaks = record;
        }

        @Override
        public void ended(AutoPlayer.End why) {
            auto = null;
            if (lines == null) return;
            lines.mark(null, 0);
            seen = told();
            model.save(prefs);
            menuButton.setText("🎱");
            placeHandles();
            pad.invalidate();
            refresh();
            int[] text = {R.string.auto_stopped, R.string.auto_cleared, R.string.auto_no_picture,
                    R.string.auto_no_cue, R.string.auto_not_shooting, R.string.auto_cannot_aim, R.string.auto_touched,
                    R.string.auto_black_left, R.string.auto_no_black,
                    R.string.auto_no_turn};
            message(getString(text[why.ordinal()]) + "\n" + seen);
        }
    }

    private void scanned(int[] px) {
        setShown(true);
        int found = 0;
        if (px != null) {
            model.fit(Layout.find(px, w, h), w, h);
            Detector d = model.detect(px, w, h, model.players(px, w, h).turn != Layout.UNKNOWN);
            found = d.balls.size();
            model.apply(d, w, h);
            model.save(prefs);
            placeHandles();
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
            handles[i].setVisibility(shown && !live && model.handleVisible(i) ? View.VISIBLE : View.GONE);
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
        messageItem = item("", v -> messageItem.setVisibility(View.GONE));
        messageItem.setMaxWidth(Math.round(300 * dp));
        messageItem.setTextColor(0xFFFFE04A);
        messageItem.setVisibility(View.GONE);
        items.addView(messageItem);
        addPair(R.string.teach, v -> startTeaching(), R.string.auto, v -> startAuto());
        TextView[] row = addPair(R.string.level, v -> model.level = (model.level + 1) % 3,
                R.string.speed, v -> model.speed = (model.speed + 1) % 3);
        levelItem = row[0];
        speedItem = row[1];
        mineItem = add(v -> model.mine = (model.mine + 1) % 4);
        liveItem = addPair(R.string.live, v -> liveByHand(), R.string.report, v -> saveReport())[0];
        row = addPair(R.string.marks, v -> {
            model.marks = !model.marks || model.locked;
            model.locked = false;
        }, R.string.lock, v -> model.locked = !model.locked);
        marksItem = row[0];
        lockItem = row[1];
        add(v -> scan()).setText(R.string.scan);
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
            if (!scanning && auto == null && teach == null) refresh();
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
        liveItem.setText(live ? R.string.live_off : R.string.live);
        lockItem.setText(model.locked ? R.string.unlock : R.string.lock);
        tableItem.setAlpha(model.table ? 1f : 0.6f);
        padItem.setAlpha(model.pad ? 1f : 0.6f);
        marksItem.setAlpha(model.marks ? 1f : 0.6f);
        spinItem.setText(new int[] {R.string.spin_off, R.string.spin_direct, R.string.spin_popup}[model.spinMode]);
        blackItem.setText(model.neverBlack ? R.string.black_never : R.string.black_last);
        levelItem.setText(new int[] {R.string.level_natural, R.string.level_pro, R.string.level_perfect}[model.level]);
        mineItem.setText(getResources().getStringArray(R.array.mine)[model.mine]);
        speedItem.setText(new int[] {R.string.speed_slow, R.string.speed_normal, R.string.speed_fast}[model.speed]);
        setShown(true);
        lines.changed();
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        fitScreen();
    }

    /** Follows the screen when it turns. */
    private void fitScreen() {
        if (lines == null) return;
        int oldW = w, oldH = h;
        measureScreen();
        if (w == oldW && h == oldH) return;
        if (auto != null) auto.stop();
        lines.mark(null, 0);
        if (teach != null) {
            stopTeaching();
            model.load(prefs);
            refresh();
        }
        WindowManager.LayoutParams p = (WindowManager.LayoutParams) lines.getLayoutParams();
        p.width = w;
        p.height = h;
        wm.updateViewLayout(lines, p);
        placeHandles();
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
            getSystemService(DisplayManager.class).unregisterDisplayListener(rotation);
            stopTeaching();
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
