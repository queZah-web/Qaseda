package com.qaseda.aimline;

import com.qaseda.engine.Learner;
import com.qaseda.engine.Planner;
import com.qaseda.engine.Sim;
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
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Owns the overlay windows: the lines, one small window per handle, the power/spin pad and the menu. */
public class OverlayService extends Service {
    static final String STOP = "com.qaseda.aimline.STOP";
    /** With an intent: show the lines by themselves as soon as a table comes up. */
    static final String LINES = "lines";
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
    private View items;
    private Ui.Shade shade;
    /** Where the button was before the card pushed it aside. */
    private Point buttonAt;
    private WindowManager.LayoutParams menuParams;
    private Ui.Toggle lockItem, tableItem, padItem, marksItem, blackItem;
    private Ui.Choice linesItem, sizesItem, levelItem, speedItem, mineItem, spinItem;
    private TextView touchItem;
    private double touch;
    private Ui.Stepper thickStep, speedStep, sizeStep, countStep;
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
    /** Opened together with a game: lines come on by themselves whenever its table is in sight. */
    private boolean always;
    /** What the last look for a table found, {balls, cue ball x, y}; twice the same is a table at rest. */
    private double[] sighted;
    /** Whether the screen is being shared with us now. */
    static volatile boolean sharing;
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
        if (intent != null && intent.getBooleanExtra(LINES, false)) {
            always = true;
            sighted = null;
            afterConsent = null;
            model.pad = false;
            model.locked = true;
            refresh();
            main.removeCallbacks(seekTick);
            main.postDelayed(seekTick, 1000);
            if (declined && !canLook()) Toast.makeText(this, R.string.need_screen, Toast.LENGTH_LONG).show();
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
        screen = new Screen(this, consent.getIntExtra("code", 0), data, w, h, this::unshared);
        sharing = true;
        if (always && afterConsent == null) return;
        // Give the consent dialog time to leave the screen.
        main.postDelayed(afterConsent == null ? this::scan : afterConsent, 700);
        afterConsent = null;
    }

    /** Android or the user ended the sharing, as happens when the phone is locked. */
    private void unshared() {
        screen = null;
        sharing = false;
        if (!live || lines == null) return;
        if (canLook()) {
            main.post(liveTick);
            return;
        }
        stopLive();
        refresh();
        Toast.makeText(this, R.string.need_screen, Toast.LENGTH_LONG).show();
    }

    private final Runnable seekTick = this::seek;

    /** Looks out for the table while the game is still in its menus, and then starts the lines. */
    private void seek() {
        main.removeCallbacks(seekTick);
        if (!always || lines == null) return;
        boolean busy = live || scanning || auto != null || teach != null || items.getVisibility() == View.VISIBLE;
        if (busy || !canLook()) {
            sighted = null;
            main.postDelayed(seekTick, 1000);
            return;
        }
        grab(px -> {
            if (lines == null || !always) return;
            int gw = w, gh = h;
            if (px == null) {
                main.postDelayed(seekTick, 1000);
                return;
            }
            Model m = new Model();
            m.copy(model);
            m.looks = model.looks;
            worker.execute(() -> {
                double[] found = null;
                try {
                    found = table(m, px, gw, gh);
                } catch (RuntimeException e) {
                    android.util.Log.e("AimLine", "seek", e);
                }
                double[] now = found;
                main.post(() -> {
                    boolean sure = now != null && sighted != null && now[0] == sighted[0]
                            && Math.hypot(now[1] - sighted[1], now[2] - sighted[2]) < 3;
                    sighted = now;
                    boolean free = always && lines != null && !live && !scanning && auto == null && teach == null
                            && items.getVisibility() != View.VISIBLE;
                    if (sure && free && gw == w && gh == h) {
                        sighted = null;
                        live = true;
                        refresh();
                        begin(px);
                    }
                    main.postDelayed(seekTick, now == null ? 600 : 250);
                });
            });
        });
    }

    /** {balls, cue ball x, y} if a table with balls and a cue is to be seen, else null. */
    private static double[] table(Model m, int[] px, int w, int h) {
        if (!m.known(w, h) && Layout.find(px, w, h) == null) return null;
        m.prepare(px, w, h);
        Detector d = m.detect(px, w, h, false);
        if (!d.cueFound || d.aim == null || d.balls.size() < 2) return null;
        return new double[] {d.balls.size(), d.balls.get(0).x, d.balls.get(0).y};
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
        openMenu(false);
        setShown(false);
        main.postDelayed(() -> grab(px -> {
            scanning = false;
            if (lines != null) then.accept(px);
        }), 250);
    }

    private void grab(Consumer<int[]> then) {
        grab(false, then);
    }

    /** Quickly means by the shared screen if there is one, as Android allows only few pictures a second otherwise. */
    private void grab(boolean quickly, Consumer<int[]> then) {
        fitScreen();
        int gw = w, gh = h;
        if (quickly && screen != null && GestureService.canLook()) {
            // What is on the screen just now reaches the shared picture a moment later.
            main.postDelayed(() -> grabShared(w, h, px -> {
                if (px == null) grab(false, then);
                else then.accept(px);
            }), 60);
            return;
        }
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
        glide = null;
        delay = 0;
        if (screen != null) screen.follow(w, h, null);
        main.removeCallbacks(liveTick);
        if (lines == null) return;
        lines.setLive(false);
        lines.mark(null, 0);
        lines.setFaded(false);
        lines.changed();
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
            begin(px);
        });
    }

    /** Sets out from a picture of the table. */
    private void begin(int[] px) {
        restPower = model.power;
        int gw = w, gh = h;
        worker.execute(() -> {
            java.util.List<double[][]> bars = model.prepare(px, gw, gh);
            main.post(() -> {
                if (!live || lines == null) return;
                placeHandles();
                LiveReader by = new LiveReader(model, bars);
                reader = by;
                lead = new Lead();
                delay = 0;
                ringsUntil = SystemClock.uptimeMillis() + 2500;
                // Until the first picture is read, nothing old is to be seen.
                lines.setFaded(true);
                lines.setLive(true);
                setShown(true);
                lines.setAlpha(0);
                if (screen == null) Toast.makeText(OverlayService.this, R.string.live_slow, Toast.LENGTH_LONG).show();
                spots = new int[][] {place(pad), place(menu)};
                worker.execute(() -> {
                    look(by, px, gw, gh, false, SystemClock.uptimeMillis());
                    main.post(() -> watch(by, gw, gh));
                });
            });
        });
    }

    /** Smoothest with the screen shared, which shows every change at once; asks for that once. */
    private void liveByHand() {
        if (always) {
            // Off, whether already drawing or still waiting for a table.
            always = false;
            if (live) stopLive();
            return;
        }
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
    private final Learner learner = new Learner();
    private Lead lead = new Lead();
    /** From the screen showing something to our lines being drawn for it, in milliseconds, smoothed. */
    private double delay;
    /** Rings around all balls show at first that they were found, and then only get in the way. */
    long ringsUntil;
    /** Where our other windows lie. */
    private volatile int[][] spots = new int[2][];
    private boolean drawnGuide, drawnAll, drawnGiven;
    private float drawnThick;

    /** With the screen shared every picture comes by itself; otherwise they are asked for one by one. */
    private void watch(LiveReader by, int gw, int gh) {
        if (!live || lines == null || by != reader) return;
        if (screen == null) {
            main.postDelayed(liveTick, 30);
            return;
        }
        screen.follow(gw, gh, new Screen.Eye() {
            @Override
            public int[] buffer(int size) {
                synchronized (by) {
                    return by.buffer(size);
                }
            }

            @Override
            public void see(int[] px, long at) {
                if (px.length == gw * gh) look(by, px, gw, gh, true, at);
            }
        });
    }

    private void lookAgain() {
        if (!live || lines == null || reader == null) return;
        LiveReader by = reader;
        if (screen != null) {
            watch(by, w, h);
            return;
        }
        grab(px -> {
            if (!live || lines == null || by != reader) return;
            if (px == null) {
                main.postDelayed(liveTick, 600);
                return;
            }
            int gw = w, gh = h;
            long at = SystemClock.uptimeMillis();
            worker.execute(() -> {
                look(by, px, gw, gh, true, at);
                main.postDelayed(liveTick, 30);
            });
        });
    }

    /** Reads a picture and works out the lines for it; on any thread but the main one. */
    private void look(LiveReader by, int[] px, int gw, int gh, boolean drawnOver, long at) {
        LinesView over = lines;
        if (over == null || by != reader) return;
        LiveReader.Reading r;
        Model m = new Model();
        List<Sim.Track> way = null;
        boolean led = false;
        try {
            synchronized (by) {
                boolean[] covered = drawnOver ? over.covered(gw, gh, at) : null;
                if (covered != null) for (int[] p : spots) cover(covered, p, gw, gh);
                r = by.read(px, gw, gh, covered, LinesView.MASK_SCALE, at);
            }
            Detector d = r.seen;
            // Without a cue in sight a line would point anywhere.
            if (d != null && !r.moving && d.cueFound && d.aim != null) {
                m.copy(model);
                m.apply(d, gw, gh);
                m.power = r.veiled ? model.power : r.power > 0.02 ? (float) r.power : restPower;
                if (r.spin != null) m.spin((float) r.spin[0], (float) r.spin[1]);
                double read = Math.atan2(d.aim[1], d.aim[0]);
                led = (screen != null || fed) && !r.veiled;
                double a = led ? lead.next(read, at, SystemClock.uptimeMillis() + SHOWN_IN) : read;
                if (a != read) m.aim(a, gw, gh);
                way = ways(m, r, gw, gh);
            }
        } catch (RuntimeException e) {
            // One odd picture must not end everything; the next may go well.
            android.util.Log.e("AimLine", "live", e);
            return;
        }
        List<Sim.Track> tracks = way;
        Glide next = led && lead.turning() ? new Glide(by, r, m, gw, gh, at) : null;
        main.post(() -> {
            if (!live || lines == null || by != reader) return;
            lastPicture = px;
            lastW = gw;
            lastH = gh;
            spots = new int[][] {place(pad), place(menu)};
            showLive(r, tracks == null ? null : m, tracks);
            boolean idle = glide == null;
            glide = next;
            if (idle && next != null) android.view.Choreographer.getInstance().postFrameCallback(glideTick);
            delay = delay == 0 ? SystemClock.uptimeMillis() - at : 0.9 * delay + 0.1 * (SystemClock.uptimeMillis() - at);
            if (r.played != null && screen != null) worker.execute(() -> learnFrom(r));
        });
    }

    /** The lines worth showing for what was read, with the cue as it is in the model. */
    private List<Sim.Track> ways(Model m, LiveReader.Reading r, int gw, int gh) {
        double radius = m.touch(gw, gh);
        boolean pulled = r.power > 0.02;
        float power = m.power;
        // At rest the lines show the direction, and so as far as the hardest shot would go.
        if (!pulled && !m.everyBall) m.power = 1;
        List<Sim.Track> way = m.shot(gw, gh).get();
        ThreeLines.join(way, radius);
        if (!m.everyBall) way = ThreeLines.of(way, m.left() * gw, m.top() * gh, m.right() * gw, m.bottom() * gh, radius, pulled);
        m.power = power;
        return way;
    }

    /** For tests, where no screen can be shared: pictures as they would come from it. */
    private boolean fed;

    void feed(int[] px, long at) {
        fed = true;
        LiveReader by = reader;
        int gw = w, gh = h;
        new Thread(() -> look(by, px, gw, gh, true, at)).start();
    }

    /** About how long lines worked out now take to be on the screen, in milliseconds. */
    private static final int SHOWN_IN = 20;

    /** What the last picture showed while the cue was turning. */
    private static final class Glide {
        final LiveReader by;
        final LiveReader.Reading r;
        final Model m;
        final int w, h;
        final long at;

        Glide(LiveReader by, LiveReader.Reading r, Model m, int w, int h, long at) {
            this.by = by;
            this.r = r;
            this.m = m;
            this.w = w;
            this.h = h;
            this.at = at;
        }
    }

    /** On the main thread only. */
    private Glide glide;
    private boolean gliding;
    private final android.view.Choreographer.FrameCallback glideTick = t -> glideOn();

    /** With every frame of the screen the lines turn on with the cue, and do not wait for the next picture. */
    private void glideOn() {
        Glide g = glide;
        if (g == null || !live || lines == null || g.by != reader) {
            glide = null;
            return;
        }
        android.view.Choreographer.getInstance().postFrameCallback(glideTick);
        if (gliding) return;
        long now = SystemClock.uptimeMillis();
        boolean late = now - g.at > Lead.MOST_MS + 30;
        double a = late ? lead.stop() : lead.at(now + SHOWN_IN);
        gliding = true;
        worker.execute(() -> {
            Model m = new Model();
            m.copy(g.m);
            m.aim(a, g.w, g.h);
            List<Sim.Track> way = ways(m, g.r, g.w, g.h);
            main.post(() -> {
                gliding = false;
                // A newer picture knows better.
                if (glide != g || !live || lines == null || g.by != reader) return;
                showLive(g.r, m, way);
                if (late) glide = null;
            });
        });
    }

    /** Every shot played by hand shows how this game's balls run, and how its spin works. */
    private void learnFrom(LiveReader.Reading r) {
        learner.add(r.before, r.played[0], r.played[1], r.played[2], r.played[3], r.after);
        com.qaseda.engine.Planner.Scene game = model.game();
        learner.fit(game, 250);
        main.post(() -> {
            if (!live || lines == null) return;
            model.learn(game);
            model.spinScale = (float) game.spin;
            model.save(prefs);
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

    private void showLive(LiveReader.Reading r, Model m, List<Sim.Track> way) {
        if (m == null) {
            lines.setFaded(true);
            return;
        }
        boolean other = m.power != model.power || m.spinX != model.spinX || m.spinY != model.spinY;
        // Drawing the same again would only be seen as a change in the next picture.
        boolean same = !other && !lines.faded() && m.looksLike(model) && r.guide == drawnGuide && m.everyBall == drawnAll && m.given == drawnGiven && m.thick == drawnThick;
        drawnGiven = m.given;
        drawnThick = m.thick;
        drawnGuide = r.guide;
        drawnAll = m.everyBall;
        model.follow(m);
        if (other) pad.invalidate();
        lines.keepOff(r.over);
        if (r.touch > 0) touch = r.touch;
        Detector d = r.seen;
        boolean rings = SystemClock.uptimeMillis() < ringsUntil;
        if (same && lines.marked() == rings) return;
        double[][] marks = new double[rings ? d.balls.size() : 0][];
        for (int i = 0; i < marks.length; i++) {
            marks[i] = new double[] {d.balls.get(i).x, d.balls.get(i).y, i < r.kinds.length ? r.kinds[i] : LinesView.BALL};
        }
        lines.mark(marks, d.radius);
        lines.present(m, way, r.guide);
        lines.setFaded(false);
    }

    /** What is measured on the screen, to hold against the measures used. */
    private void showSizes() {
        double wide = Math.max((model.right() - model.left()) * w, (model.bottom() - model.top()) * h);
        double high = Math.min((model.right() - model.left()) * w, (model.bottom() - model.top()) * h);
        String text = getString(R.string.sizes_now, wide / Math.max(1, high), 254 * model.ball);
        if (touch > 0) text += getString(R.string.sizes_touch, 254 * touch);
        // Lines go clearly wrong where balls really touch at another distance than the measures used say.
        boolean wrong = model.given && touch > 0 && Math.abs(touch / Sim.BALL - 1) > 0.08;
        if (wrong) text += getString(R.string.sizes_wrong);
        touchItem.setTextColor(wrong ? 0xFFFFC94D : Ui.FAINT);
        touchItem.setText(text);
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

    /** Either the whole game, or only where the players' own balls are shown. */
    private void startTeaching(boolean rows) {
        startTeaching(rows, false);
    }

    private void startTeaching(boolean rows, boolean fix) {
        picture(() -> startTeaching(rows, fix), px -> {
            if (px == null) {
                if (GestureService.canLook() && screen == null) {
                    GestureService.cannotLook();
                    startTeaching(rows, fix);
                    return;
                }
                refresh();
                message(getString(R.string.auto_no_picture));
                return;
            }
            if (!model.taught && !rows) model.suggestCloth(Layout.find(px, w, h), w, h);
            teach = new TeachView(this, model, px, w, h, rows, new TeachView.Listener() {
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
                    if (finished) model.save(prefs);
                    if (finished && !rows) {
                        Taught looks = model.looks;
                        File file = looksFile();
                        worker.execute(() -> {
                            try {
                                looks.save(file);
                            } catch (IOException e) {
                                main.post(() -> message(getString(R.string.teach_unsaved)));
                            }
                        });
                    } else if (!finished) {
                        model.load(prefs);
                    }
                    placeHandles();
                    refresh();
                    if (!finished) return;
                    Toast.makeText(OverlayService.this, rows ? R.string.teach_rows_done : R.string.teach_done, Toast.LENGTH_LONG).show();
                    // At once, so that it can be seen whether it was understood.
                    startLive();
                }
            });
            if (fix && model.known(w, h)) {
                Detector seen = model.detect(px, w, h, true);
                // Without the cue ball there is nothing to go by, so all is asked.
                if (seen.cueFound) teach.correct(seen);
            }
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
        openMenu(true);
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
        c.steering = model.steering;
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
        private boolean cueBall, turned, shooting, aiming;
        private final LiveReader eyes = new LiveReader(model, new java.util.ArrayList<>());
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
            aiming = step == AutoPlayer.Step.AIMING;
            if (step == AutoPlayer.Step.SHOOTING) {
                shots++;
                shooting = true;
            }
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
            // Our lines may stay where they are, as they can be painted out of the picture.
            boolean over = turned && lines.getVisibility() == View.VISIBLE;
            if (over) {
                look(then, true);
                return;
            }
            hideLines();
            look(then, false);
        }

        private void look(Consumer<Planner.Scene> then, boolean over) {
            // Only what was still on the screen a moment ago needs time to disappear.
            long wait = over ? 0 : Math.max(0, hidden + 130 - SystemClock.uptimeMillis());
            main.postDelayed(() -> {
                grab(aiming, px -> {
                    int gw = w, gh = h;
                    if (px == null || worker.isShutdown()) {
                        then.accept(null);
                        return;
                    }
                    LinesView drawn = lines;
                    worker.execute(() -> {
                        Planner.Scene scene = null;
                        try {
                            scene = eyes.scene(px, gw, gh, over ? drawn.covered(gw, gh) : null, LinesView.MASK_SCALE);
                        } catch (RuntimeException e) {
                            // One odd picture must not end everything; the next look may go well.
                            android.util.Log.e("AimLine", "look", e);
                        }
                        Planner.Scene s = scene;
                        main.post(() -> {
                            if (lines != null && over && (s == null || s.cue == null || s.aim == null)) {
                                // Perhaps just what our lines lay over: once more without them.
                                hideLines();
                                look(then, false);
                                return;
                            }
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
            if (!turned) hideLines();
            else if (shooting) lines.setFaded(true);
            shooting = false;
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
        public void steered(String how) {
            model.steering = how;
            model.save(prefs);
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
        lines.setVisibility(always && reader == null && auto == null ? View.GONE : v);
        lines.animate().cancel();
        lines.setAlpha(1);
        menu.setVisibility(v);
        pad.setVisibility(shown && model.pad ? View.VISIBLE : View.GONE);
        for (int i = 0; i < Model.COUNT; i++) {
            handles[i].setVisibility(shown && !live && model.handleVisible(i) ? View.VISIBLE : View.GONE);
        }
    }

    private void buildMenu() {
        Ui ui = new Ui(this);
        menu = new LinearLayout(this);
        menu.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        menuButton = ui.text("🎱", 20, Color.WHITE, true);
        menuButton.setGravity(Gravity.CENTER);
        menuButton.setMinWidth(ui.px(BUTTON));
        menuButton.setMinHeight(ui.px(BUTTON));
        menuButton.setPadding(ui.px(8), 0, ui.px(8), 0);
        menuButton.setBackground(ui.pressable(0xF22A3A66, 0xF2131B33, BUTTON / 2f, 0x66FFFFFF));
        menu.addView(menuButton, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        shade = new Ui.Shade(this);
        items = shade;
        items.setVisibility(View.GONE);
        shade.setBackground(ui.box(Ui.CARD, 0xF5141D33, 20, 0x33FFFFFF));
        shade.setClipToOutline(true);
        LinearLayout.LayoutParams beside = new LinearLayout.LayoutParams(ui.px(CARD_WIDTH), LinearLayout.LayoutParams.WRAP_CONTENT);
        beside.leftMargin = ui.px(8);
        menu.addView(shade, beside);
        LinearLayout card = ui.column();
        card.setPadding(ui.px(14), ui.px(10), ui.px(14), ui.px(14));
        shade.addView(card);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(ui.text(getString(R.string.app_name), 18, Ui.TEXT, true), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView fold = ui.button(getString(R.string.fold), Ui.FIELD, Ui.FIELD, v -> openMenu(false));
        fold.setMinHeight(ui.px(34));
        head.addView(fold);
        Ui.add(card, head, 0);
        messageItem = ui.text("", 13, Ui.YELLOW, false);
        messageItem.setPadding(ui.px(10), ui.px(8), ui.px(10), ui.px(8));
        messageItem.setBackground(ui.box(0xFF2B2714, 0xFF2B2714, 10, 0x55FFD86B));
        messageItem.setVisibility(View.GONE);
        messageItem.setOnClickListener(v -> messageItem.setVisibility(View.GONE));
        Ui.add(card, messageItem, ui.px(8));

        TextView play = ui.button(getString(R.string.auto), Ui.GREEN, Ui.GREEN_2, act(this::startAuto));
        play.setTextSize(17);
        play.setMinHeight(ui.px(52));
        Ui.add(card, play, ui.px(10));
        liveItem = ui.button(getString(R.string.live), Ui.FIELD, Ui.FIELD, act(this::liveByHand));
        Ui.add(card, liveItem, ui.px(8));
        linesItem = ui.new Choice(getString(R.string.lines), new String[] {getString(R.string.lines_three), getString(R.string.lines_all)},
                i -> act(() -> model.everyBall = i == 1).onClick(null));
        Ui.add(card, linesItem, ui.px(8));
        sizesItem = ui.new Choice(getString(R.string.sizes), new String[] {getString(R.string.sizes_given), getString(R.string.sizes_seen)},
                i -> act(() -> model.given = i == 0).onClick(null));
        Ui.add(card, sizesItem, ui.px(8));
        touchItem = ui.text("", 12, Ui.FAINT, false);
        Ui.add(card, touchItem, ui.px(4));
        thickStep = ui.new Stepper(getString(R.string.thick), "−", "+",
                i -> act(() -> model.thick = Math.max(0.5f, Math.min(2.5f, model.thick + 0.25f * i))).onClick(null));
        Ui.add(card, thickStep, ui.px(8));

        String[] levels = {getString(R.string.level_natural), getString(R.string.level_pro), getString(R.string.level_perfect)};
        levelItem = ui.new Choice(getString(R.string.level), levels, i -> act(() -> model.level = i).onClick(null));
        Ui.add(card, levelItem, ui.px(12));
        String[] speeds = {getString(R.string.speed_slow), getString(R.string.speed_normal), getString(R.string.speed_fast)};
        speedItem = ui.new Choice(getString(R.string.speed), speeds, i -> act(() -> model.speed = i).onClick(null));
        Ui.add(card, speedItem, ui.px(10));
        mineItem = ui.new Choice(getString(R.string.mine), getResources().getStringArray(R.array.mine), i -> act(() -> model.mine = i).onClick(null));
        Ui.add(card, mineItem, ui.px(10));

        Ui.add(card, ui.text(getString(R.string.teaching), 12, Ui.FAINT, false), ui.px(12));
        Ui.add(card, ui.row(ui.button(getString(R.string.teach), Ui.FIELD, Ui.FIELD, act(() -> startTeaching(false))),
                ui.button(getString(R.string.teach_rows), Ui.FIELD, Ui.FIELD, act(() -> startTeaching(true)))), ui.px(4));
        Ui.add(card, ui.button(getString(R.string.teach_fix), Ui.FIELD, Ui.FIELD, act(() -> startTeaching(false, true))), ui.px(8));
        Ui.add(card, ui.button(getString(R.string.report), Ui.FIELD, Ui.FIELD, act(this::saveReport)), ui.px(8));

        LinearLayout more = ui.column();
        more.setVisibility(View.GONE);
        TextView unfold = ui.button(getString(R.string.more), 0, 0, null);
        unfold.setTextColor(Ui.FAINT);
        unfold.setOnClickListener(v -> {
            boolean open = more.getVisibility() == View.GONE;
            more.setVisibility(open ? View.VISIBLE : View.GONE);
            unfold.setText(open ? R.string.less : R.string.more);
            if (open) shade.post(() -> shade.smoothScrollTo(0, unfold.getTop()));
        });
        Ui.add(card, unfold, ui.px(6));
        Ui.add(card, more, 0);
        padItem = ui.new Toggle(getString(R.string.pad), () -> act(() -> model.pad = !model.pad).onClick(null));
        Ui.add(more, padItem, 0);
        tableItem = ui.new Toggle(getString(R.string.table), () -> act(() -> {
            model.table = !model.table || model.locked;
            model.locked = false;
        }).onClick(null));
        Ui.add(more, tableItem, 0);
        marksItem = ui.new Toggle(getString(R.string.marks), () -> act(() -> {
            model.marks = !model.marks || model.locked;
            model.locked = false;
        }).onClick(null));
        Ui.add(more, marksItem, 0);
        lockItem = ui.new Toggle(getString(R.string.lock), () -> act(() -> model.locked = !model.locked).onClick(null));
        Ui.add(more, lockItem, 0);
        blackItem = ui.new Toggle(getString(R.string.black_last), () -> act(() -> model.neverBlack = !model.neverBlack).onClick(null));
        Ui.add(more, blackItem, 0);
        String[] spins = {getString(R.string.spin_off), getString(R.string.spin_direct), getString(R.string.spin_popup)};
        spinItem = ui.new Choice(getString(R.string.spin), spins, i -> act(() -> {
            model.spinMode = i;
            model.marks = i != AutoPlayer.SPIN_OFF;
            model.locked = false;
        }).onClick(null));
        Ui.add(more, spinItem, ui.px(8));
        speedStep = ui.new Stepper(getString(R.string.ball_speed), getString(R.string.speed_down), getString(R.string.speed_up),
                i -> act(() -> model.maxSpeed = Math.max(0.6f, Math.min(8f, model.maxSpeed * (i > 0 ? 1.06f : 1 / 1.06f)))).onClick(null));
        Ui.add(more, speedStep, ui.px(10));
        sizeStep = ui.new Stepper(getString(R.string.ball_size), getString(R.string.size_down), getString(R.string.size_up),
                i -> act(() -> model.ball = Math.max(0.006f, Math.min(0.04f, model.ball + 0.001f * i))).onClick(null));
        Ui.add(more, sizeStep, ui.px(6));
        countStep = ui.new Stepper(getString(R.string.ball_count), getString(R.string.ball_remove), getString(R.string.ball_add),
                i -> act(() -> model.balls = Math.max(0, Math.min(Model.MAX_BALLS, model.balls + i))).onClick(null));
        Ui.add(more, countStep, ui.px(6));
        Ui.add(more, ui.button(getString(R.string.scan), Ui.FIELD, Ui.FIELD, act(this::scan)), ui.px(8));
        TextView close = ui.button(getString(R.string.close), 0, 0, act(this::stopSelf));
        close.setTextColor(Ui.RED);
        Ui.add(card, close, 0);

        menuParams = params(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, 0);
        menuParams.x = Math.round(8 * dp);
        menuParams.y = Math.round(8 * dp);
        makeDraggable(menuButton);
        wm.addView(menu, menuParams);
    }

    private static final int BUTTON = 48, CARD_WIDTH = 300;

    /** Opens the card beside the button, moving both as far as needed for all of it to fit. */
    private void openMenu(boolean open) {
        if (open == (items.getVisibility() == View.VISIBLE)) return;
        if (!open) {
            items.setVisibility(View.GONE);
            if (buttonAt != null) placeMenu(buttonAt.x, buttonAt.y);
            buttonAt = null;
            return;
        }
        if (live && delay > 0) liveItem.setText(getString(R.string.live_off) + " · " + Math.round(delay) + " ms");
        showSizes();
        buttonAt = new Point(menuParams.x, menuParams.y);
        shade.tallest = h - Math.round(16 * dp);
        items.setVisibility(View.VISIBLE);
        menu.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int edge = Math.round(8 * dp);
        placeMenu(Math.max(0, Math.min(menuParams.x, w - menu.getMeasuredWidth() - edge)),
                Math.max(edge, Math.min(menuParams.y, h - menu.getMeasuredHeight() - edge)));
        items.setAlpha(0);
        items.setTranslationX(-12 * dp);
        items.animate().alpha(1).translationX(0).setDuration(160).start();
    }

    /** What a press does, then everything shown anew and kept. */
    private View.OnClickListener act(Runnable action) {
        return v -> {
            action.run();
            if (!scanning && auto == null && teach == null) refresh();
            model.save(prefs);
        };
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
            else openMenu(items.getVisibility() == View.GONE);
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
                        if (dragging) openMenu(false);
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
        int size = Math.round(BUTTON * dp);
        menuParams.x = Math.max(0, Math.min(w - size, x));
        menuParams.y = Math.max(0, Math.min(h - size, y));
        wm.updateViewLayout(menu, menuParams);
    }

    private void refresh() {
        Ui ui = new Ui(this);
        liveItem.setText(live ? getString(R.string.live_off) + (delay > 0 ? " · " + Math.round(delay) + " ms" : "") : getString(R.string.live));
        if (always && !live) liveItem.setText(R.string.live_waiting);
        menuButton.setBackground(ui.box(0xFF1B2A55, 0xFF0F1838, BUTTON / 2, live ? Ui.GREEN : always ? Ui.YELLOW : 0x66FFFFFF));
        liveItem.setBackground(live || always ? ui.pressable(Ui.BLUE, Ui.BLUE_2, 12, 0) : ui.pressable(Ui.FIELD, Ui.FIELD, 12, Ui.LINE));
        lockItem.show(model.locked);
        tableItem.show(model.table);
        padItem.show(model.pad);
        marksItem.show(model.marks);
        blackItem.show(!model.neverBlack);
        spinItem.show(model.spinMode);
        linesItem.show(model.everyBall ? 1 : 0);
        sizesItem.show(model.given ? 0 : 1);
        showSizes();
        thickStep.show(String.format(java.util.Locale.US, "%.1f", model.thick));
        levelItem.show(model.level);
        mineItem.show(model.mine);
        speedItem.show(model.speed);
        speedStep.show(String.format(java.util.Locale.US, "%.1f", model.maxSpeed));
        sizeStep.show(String.format(java.util.Locale.US, "%.1f", 1000 * model.ball));
        countStep.show(String.valueOf(model.balls));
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
        if (live) {
            // Everything known belongs to the old shape: wait for the table anew.
            stopLive();
            always = true;
            sighted = null;
            refresh();
            main.removeCallbacks(seekTick);
            main.postDelayed(seekTick, 500);
        }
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
        sharing = false;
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
