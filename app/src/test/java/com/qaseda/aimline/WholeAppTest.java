package com.qaseda.aimline;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.PathMeasure;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.qaseda.billiards.RealGame;
import com.qaseda.engine.Sim;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowSettings;

import java.time.Duration;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** From a tap on the floating menu to balls dropping in a real game, through the app's own service. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w1000dp-h450dp-land-xhdpi")
public class WholeAppTest {
    private static final int W = 2000, H = 900;
    private RealGame game;
    private ServiceController<OverlayService> controller;
    private OverlayService service;
    private int looks, touches, pulls;
    private long lastLook;
    private boolean drawnOver, inMenus, feeding;

    /** Stands where Android would: pictures of the game go in, touches on it come out. */
    private final class Hands extends GestureService {
        private final Handler main = new Handler(Looper.getMainLooper());

        @Override void look(Picture then) {
            if (feeding) return;
            looks++;
            // As on a phone: a few pictures a second at most, each taking a moment to arrive.
            long now = SystemClock.uptimeMillis(), start = Math.max(now, lastLook + 340);
            lastLook = start;
            main.postDelayed(() -> then.taken(pixels(), W, H), start - now + 90);
        }

        @Override void drag(double[][] pts, int ms, Consumer<Boolean> done) {
            touches++;
            if (pts[0][0] < 250) pulls++;
            PathMeasure m = new PathMeasure(path(pts, ms), false);
            touch(m, 0, MotionEvent.ACTION_DOWN);
            int all = ms + 120;
            for (int t = 16; t <= all; t += 16) {
                float k = (float) t / all;
                main.postDelayed(() -> touch(m, k, MotionEvent.ACTION_MOVE), t);
            }
            main.postDelayed(() -> {
                touch(m, 1, MotionEvent.ACTION_UP);
                done.accept(true);
            }, all + 16);
        }

        private void touch(PathMeasure m, float k, int action) {
            float[] at = new float[2];
            m.getPosTan(m.getLength() * k, at, null);
            MotionEvent e = MotionEvent.obtain(0, SystemClock.uptimeMillis(), action, at[0], at[1], 0);
            game.view().onTouchEvent(e);
            e.recycle();
        }
    }

    private int[] pixels() {
        if (inMenus) {
            // A game's start page: a banner, buttons and round pictures.
            Bitmap page = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(page);
            android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            c.drawColor(0xFF143A6B);
            p.setColor(0xFF1E8A3C);
            c.drawRoundRect(500, 300, 1500, 480, 30, 30, p);
            p.setColor(0xFFFFFFFF);
            for (int i = 0; i < 5; i++) c.drawCircle(600 + 200 * i, 650, 24, p);
            int[] px = new int[W * H];
            page.getPixels(px, 0, W, 0, 0, W, H);
            return px;
        }
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        game.view().draw(new Canvas(b));
        if (drawnOver) {
            // As Android lays our window over the game's.
            LinesView v = lines();
            if (v.getVisibility() == View.VISIBLE && v.getWidth() > 0) {
                Bitmap ours = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
                v.draw(new Canvas(ours));
                android.graphics.Paint p = new android.graphics.Paint();
                p.setAlpha(Math.round(255 * 0.78f * v.getAlpha()));
                new Canvas(b).drawBitmap(ours, 0, 0, p);
            }
        }
        int[] px = new int[W * H];
        b.getPixels(px, 0, W, 0, 0, W, H);
        return px;
    }

    @Before public void open() {
        ShadowSettings.setCanDrawOverlays(true);
        game = new RealGame(RuntimeEnvironment.getApplication());
        Robolectric.buildActivity(android.app.Activity.class).setup().get().setContentView(game.view());
        shadowOf(Looper.getMainLooper()).idle();
        game.view().layout(0, 0, W, H);
        game.start(true, 1);
        for (int i = 0; i < 200; i++) game.tick();
        GestureService.instance = new Hands();
        controller = Robolectric.buildService(OverlayService.class).create().startCommand(0, 1);
        service = controller.get();
        service.model.level = AutoPlayer.PERFECT;
        service.model.speed = 2;
    }

    @After public void close() {
        drawnOver = false;
        controller.destroy();
        GestureService.instance = null;
    }

    private void waitFor(BooleanSupplier done, int seconds) throws Exception {
        long end = SystemClock.uptimeMillis() + seconds * 1000L;
        // On a busy computer the game's clock runs ahead of them, so they get some real time as well.
        long real = System.nanoTime() + Math.min(seconds, 10) * 1000000000L;
        while (!done.getAsBoolean() && (SystemClock.uptimeMillis() < end || System.nanoTime() < real)) {
            game.tick();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
            // The app's own threads work in real time.
            Thread.sleep(1);
        }
    }

    private static TextView find(View v, int text) {
        if (v instanceof TextView && v.getResources().getString(text).contentEquals(((TextView) v).getText())) return (TextView) v;
        if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
                TextView t = find(((ViewGroup) v).getChildAt(i), text);
                if (t != null) return t;
            }
        }
        return null;
    }

    private void press(int text) {
        for (View v : OverlayTest.windows(service)) {
            TextView t = find(v, text);
            if (t == null) continue;
            t.performClick();
            return;
        }
        fail("no such button");
    }

    @Test public void playsWithItsLinesOverTheGame() throws Exception {
        drawnOver = true;
        lines().layout(0, 0, W, H);
        onePressPlaysTheGame();
        shot("auto-over");
    }

    @Test public void onePressPlaysTheGame() throws Exception {
        service.model.mine = AutoPlayer.MINE_ALL;
        press(R.string.auto);
        long began = SystemClock.uptimeMillis();
        waitFor(() -> game.match().potted.size() >= 6, 300);
        System.out.printf("took %.1f s%n", (SystemClock.uptimeMillis() - began) / 1000.0);
        System.out.printf("whole app: %d looks, %d touches, %d potted%n", looks, touches, game.match().potted.size());
        System.out.printf("whole app, %s lines: %d shots%n", drawnOver ? "with" : "without", pulls);
        assertTrue("potted " + game.match().potted.size(), game.match().potted.size() >= 6);
        assertNull("asked for something", shadowOf(RuntimeEnvironment.getApplication()).getNextStartedActivity());
    }

    private TeachView teaching() {
        for (View v : OverlayTest.windows(service)) if (v instanceof TeachView) return (TeachView) v;
        return null;
    }

    private static void tap(View v, double x, double y) {
        drag(v, x, y, x, y);
    }

    private static void drag(View v, double x, double y, double tx, double ty) {
        v.onTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, (float) x, (float) y, 0));
        v.onTouchEvent(MotionEvent.obtain(0, 9, MotionEvent.ACTION_MOVE, (float) tx, (float) ty, 0));
        v.onTouchEvent(MotionEvent.obtain(0, 9, MotionEvent.ACTION_UP, (float) tx, (float) ty, 0));
        v.draw(new Canvas(Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)));
    }

    /** Everything a user does by hand, once; then the app on its own. */
    @Test public void playsOnceTaught() throws Exception {
        press(R.string.teach);
        waitFor(() -> teaching() != null, 10);
        TeachView t = teaching();
        t.layout(0, 0, W, H);
        t.draw(new Canvas(Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)));
        android.graphics.RectF next = t.nextArea(), skip = t.skipArea();
        double k = Math.min(W / 1870.0, H / 841.0), ox = (W - 1870 * k) / 2, oy = (H - 841 * k) / 2;
        double cueX = ox + k * (360 + 1.153 * game.match().pos[0][0]), cueY = oy + k * (203 + 1.153 * game.match().pos[0][1]);
        tap(t, ox + k * 360, oy + k * 203);
        tap(t, next.centerX(), next.centerY());
        tap(t, ox + k * 1513, oy + k * 779.5);
        tap(t, next.centerX(), next.centerY());
        tap(t, cueX + 8, cueY + 6);
        tap(t, next.centerX(), next.centerY());
        int proposed = t.balls();
        assertTrue("balls proposed " + proposed, proposed >= 12);
        for (int b = 1; b < 16; b++) {
            double x = ox + k * (360 + 1.153 * game.match().pos[b][0]), y = oy + k * (203 + 1.153 * game.match().pos[b][1]);
            int had = t.balls();
            tap(t, x + 2, y - 2);
            // That one was marked already: put it back.
            if (t.balls() < had) tap(t, x + 2, y - 2);
        }
        System.out.printf("teaching: %d proposed, %d marked%n", proposed, t.balls());
        assertEquals(16, t.balls());
        tap(t, next.centerX(), next.centerY());
        tap(t, ox + k * (360 + 1.153 * game.match().pos[8][0]), oy + k * (203 + 1.153 * game.match().pos[8][1]));
        tap(t, next.centerX(), next.centerY());
        double a = game.angle() + Math.PI;
        tap(t, cueX + 300 * Math.cos(a), cueY + 300 * Math.sin(a) + 4);
        tap(t, next.centerX(), next.centerY());
        drag(t, 157, 262, 157, 750);
        tap(t, next.centerX(), next.centerY());
        tap(t, skip.centerX(), skip.centerY());
        assertNull(teaching());
        // The marks come by themselves, to show that it was understood.
        int before = looks;
        waitFor(() -> looks > before + 1 && service.model.balls == 15, 20);
        assertEquals(15, service.model.balls);
        service.model.mine = AutoPlayer.MINE_ALL;
        press(R.string.auto);
        waitFor(() -> game.match().potted.size() >= 6, 300);
        assertTrue("potted " + game.match().potted.size(), game.match().potted.size() >= 6);

        // Still known the next time the app is opened.
        controller.destroy();
        controller = Robolectric.buildService(OverlayService.class).create().startCommand(0, 1);
        service = controller.get();
        waitFor(() -> service.model.looks != null, 10);
        assertTrue(service.model.known(W, H));
    }

    private LinesView lines() {
        for (View v : OverlayTest.windows(service)) if (v instanceof LinesView) return (LinesView) v;
        throw new AssertionError("no lines");
    }

    private void touchGame(int action, double x, double y) {
        game.view().onTouchEvent(MotionEvent.obtain(0, SystemClock.uptimeMillis(), action, (float) x, (float) y, 0));
    }

    private double drawnAngle() {
        LinesView v = lines();
        double[] a = v.cueTrack().points.get(0), b = v.cueTrack().points.get(1);
        return Math.atan2(b[1] - a[1], b[0] - a[0]);
    }

    /** Our lines lie over the game in every picture, and still follow each move of the cue, the power and the spin. */
    /** As with the screen shared: lines turn along with a swinging cue, also between pictures, and then rest with it. */
    @Test public void linesTurnWithTheCue() throws Exception {
        press(R.string.live);
        service.startLiveAsShared();
        lines().layout(0, 0, W, H);
        waitFor(() -> service.model.balls == 15 && looks > 3 && !lines().faded(), 60);
        feeding = true;
        waitFor(() -> false, 1);
        double k = Math.min(W / 1870.0, H / 841.0), ox = (W - 1870 * k) / 2, oy = (H - 841 * k) / 2;
        java.util.ArrayDeque<Object[]> way = new java.util.ArrayDeque<>();
        // {time, where the cue really was, what was drawn}
        List<double[]> log = new java.util.ArrayList<>();
        double off = 0, behind = 0, before = drawnAngle();
        int n = 0, moved = 0, pictures = 0;
        touchGame(MotionEvent.ACTION_DOWN, ox + k * 1100, oy + k * 200);
        // Otherwise every frame asked for moves the clock.
        org.robolectric.shadows.ShadowChoreographer.setPaused(true);
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(8));
        long start = SystemClock.uptimeMillis(), next = start, now;
        while ((now = SystemClock.uptimeMillis()) < start + 1700) {
            touchGame(MotionEvent.ACTION_MOVE, ox + k * 1100, oy + k * (200 + 0.25 * Math.min(1300, now - start)));
            game.tick();
            // A picture every 33 ms, arriving 30 later.
            if (now >= next) {
                way.add(new Object[] {now + 30, pixels(), now});
                next = now + 33;
            }
            if (!way.isEmpty() && (long) way.peek()[0] <= now) {
                Object[] p = way.remove();
                service.feed((int[]) p[1], (long) p[2]);
                pictures++;
                Thread.sleep(100);
            }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(8));
            Thread.sleep(8);
            now = SystemClock.uptimeMillis();
            touchGame(MotionEvent.ACTION_MOVE, ox + k * 1100, oy + k * (200 + 0.25 * Math.min(1300, now - start)));
            game.tick();
            double drawn = drawnAngle(), real = game.angle();
            log.add(new double[] {now, real, drawn});
            if (now > start + 250 && now < start + 1250) {
                if (drawn != before) moved++;
                n++;
            }
            before = drawn;
        }
        // What is worked out at one moment is on the screen some 20 ms later, and is to fit the cue as it is then.
        double[] at = new double[5];
        for (double[] d : log) {
            if (d[0] <= start + 250 || d[0] >= start + 1250) continue;
            for (int q = 0; q < at.length; q++) at[q] += Math.toDegrees(Math.abs(d[2] - angleAt(log, d[0] + 8 * q)));
            behind += Math.toDegrees(Math.abs(angleAt(log, d[0] - 45) - d[1]));
        }
        off = Math.min(at[2], at[3]);
        System.out.printf("live glide: shown after 0, 8, 16, 24, 32 ms off by %.2f %.2f %.2f %.2f %.2f%n", at[0] / n, at[1] / n, at[2] / n, at[3] / n, at[4] / n);
        System.out.printf("live glide: off by %.2f degrees while turning, %.2f if always 45 ms behind; moved in %d of %d frames, %d pictures; %.3f at rest%n",
                off / n, behind / n, moved, n, pictures, Math.toDegrees(Math.abs(drawnAngle() - game.angle())));
        assertTrue("moves between pictures: " + moved, moved > 1.5 * 1000 / 33);
        assertTrue(off < 0.5 * behind);
        assertEquals(0, Math.toDegrees(drawnAngle() - game.angle()), 0.15);
    }

    private static double angleAt(List<double[]> log, double t) {
        for (double[] d : log) if (d[0] >= t) return d[1];
        return log.get(log.size() - 1)[1];
    }

    /** Opened with a game, nothing is to be pressed: lines wait out the menus, and come back after them. */
    @Test public void linesComeOnByThemselves() throws Exception {
        drawnOver = true;
        inMenus = true;
        service.onStartCommand(new android.content.Intent().putExtra(OverlayService.LINES, true), 0, 2);
        lines().layout(0, 0, W, H);
        waitFor(() -> looks > 6, 90);
        assertTrue("looks out for the table", looks > 6);
        assertNotEquals("nothing drawn over menus", View.VISIBLE, lines().getVisibility());
        inMenus = false;
        long shown = SystemClock.uptimeMillis();
        waitFor(() -> lines().getVisibility() == View.VISIBLE && !lines().faded() && !lines().tracks().isEmpty(), 90);
        System.out.printf("auto lines: after %d ms%n", SystemClock.uptimeMillis() - shown);
        assertEquals(View.VISIBLE, lines().getVisibility());
        assertEquals(15, service.model.balls);
        waitFor(() -> false, 2);
        assertEquals(0, Math.sin(drawnAngle() - game.angle()), 0.01);
        shot("auto-lines");
        // Turned upright and back, as when leaving the game for a moment.
        RuntimeEnvironment.setQualifiers("w450dp-h1000dp-port-xhdpi");
        service.onConfigurationChanged(service.getResources().getConfiguration());
        assertNotEquals(View.VISIBLE, lines().getVisibility());
        RuntimeEnvironment.setQualifiers("w1000dp-h450dp-land-xhdpi");
        service.onConfigurationChanged(service.getResources().getConfiguration());
        lines().layout(0, 0, W, H);
        waitFor(() -> lines().getVisibility() == View.VISIBLE && !lines().faded(), 90);
        assertEquals("back after turning", View.VISIBLE, lines().getVisibility());
        press(R.string.live_off);
        int after = looks;
        waitFor(() -> false, 4);
        assertTrue("stays off", looks <= after + 1);
    }

    @Test public void linesFollowTheGameWhileLyingOverIt() throws Exception {
        drawnOver = true;
        press(R.string.live);
        service.startLiveAsShared();
        lines().layout(0, 0, W, H);
        waitFor(() -> service.model.balls == 15 && looks > 3, 20);
        double k = Math.min(W / 1870.0, H / 841.0), ox = (W - 1870 * k) / 2, oy = (H - 841 * k) / 2, worst = 0, sum = 0;
        int n = 0;
        java.util.Random r = new java.util.Random(5);
        // A finger that wanders over the table, resting now and then.
        double x = ox + k * 1100, y = oy + k * 400;
        for (int i = 0; i < 14; i++) {
            touchGame(MotionEvent.ACTION_DOWN, x, y);
            double tx = ox + k * (600 + 700 * r.nextDouble()), ty = oy + k * (260 + 400 * r.nextDouble());
            for (int s = 1; s <= 20; s++) {
                touchGame(MotionEvent.ACTION_MOVE, x + (tx - x) * s / 20, y + (ty - y) * s / 20);
                waitFor(() -> false, 0);
                game.tick();
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
            }
            touchGame(MotionEvent.ACTION_UP, tx, ty);
            x = tx;
            y = ty;
            waitFor(() -> false, 2);
            double off = Math.toDegrees(Math.abs(Math.atan2(Math.sin(drawnAngle() - game.angle()), Math.cos(drawnAngle() - game.angle()))));
            System.out.printf("live: cue %.2f, line off by %.3f, alpha %.1f%n", Math.toDegrees(game.angle()), off, lines().getAlpha());
            worst = Math.max(worst, off);
            sum += off;
            n++;
        }
        System.out.printf("live: off by %.3f degrees on average, %.3f at worst, %d looks%n", sum / n, worst, looks);
        shot("live-over");
        // Half pulled.
        float idle = service.model.power;
        touchGame(MotionEvent.ACTION_DOWN, ox + k * 147, oy + k * 270);
        for (int s = 1; s <= 10; s++) touchGame(MotionEvent.ACTION_MOVE, ox + k * 147, oy + k * (270 + 30 * s));
        waitFor(() -> false, 2);
        assertTrue("only what matters for aiming", lines().tracks().size() <= 2);
        System.out.printf("live: power read as %.2f, really %.2f%n", service.model.power, game.power());
        assertEquals(game.power(), service.model.power, 0.05);
        shot("live-power");
        for (int s = 9; s >= -3; s--) touchGame(MotionEvent.ACTION_MOVE, ox + k * 147, oy + k * (270 + 30 * s));
        touchGame(MotionEvent.ACTION_UP, ox + k * 147, oy + k * 180);
        waitFor(() -> false, 2);
        assertEquals(idle, service.model.power, 0.001);
        game.spin(0.5, -0.6);
        waitFor(() -> false, 2);
        System.out.printf("live: spin read as %.2f %.2f%n", service.model.spinX, service.model.spinY);
        assertEquals(0.5, service.model.spinX, 0.08);
        assertEquals(-0.6, service.model.spinY, 0.08);
        assertTrue("worst " + worst, worst < 0.6);
        assertTrue("average " + sum / n, sum / n < 0.2);
        assertEquals(15, service.model.balls);
    }

    /** Where the cue ball's drawn path bends and ends. */
    private double[] drawnEnd() {
        List<Sim.Track> t = lines().tracks();
        return t.isEmpty() || t.get(0).ball != 0 ? null : t.get(0).end();
    }

    /** With spin set and nothing touched, the lines must not stir, neither beside nor within the spin popup. */
    @Test public void linesRestWhileTheGameRests() throws Exception {
        drawnOver = true;
        press(R.string.live);
        service.startLiveAsShared();
        lines().layout(0, 0, W, H);
        waitFor(() -> service.model.balls == 15 && looks > 3, 20);
        double k = Math.min(W / 1870.0, H / 841.0), ox = (W - 1870 * k) / 2, oy = (H - 841 * k) / 2;
        java.util.Random r = new java.util.Random(3);
        double worst = 0;
        int hidden = 0, all = 0;
        for (int round = 0; round < 6; round++) {
            boolean popup = round % 2 == 1;
            touchGame(MotionEvent.ACTION_DOWN, ox + k * 1100, oy + k * 400);
            touchGame(MotionEvent.ACTION_MOVE, ox + k * (600 + 600 * r.nextDouble()), oy + k * (300 + 300 * r.nextDouble()));
            touchGame(MotionEvent.ACTION_UP, ox + k * 900, oy + k * 400);
            double sx = 1.2 * r.nextDouble() - 0.6, sy = 1.2 * r.nextDouble() - 0.6;
            waitFor(() -> false, 2);
            if (popup) {
                touchGame(MotionEvent.ACTION_DOWN, ox + k * 1783, oy + k * 84);
                touchGame(MotionEvent.ACTION_UP, ox + k * 1783, oy + k * 84);
                touchGame(MotionEvent.ACTION_DOWN, ox + k * (936 + 150 * sx), oy + k * (440 - 150 * sy));
                touchGame(MotionEvent.ACTION_UP, ox + k * (936 + 150 * sx), oy + k * (440 - 150 * sy));
            } else {
                game.spin(sx, sy);
            }
            waitFor(() -> false, 2);
            double[] first = null;
            double stir = 0;
            for (int i = 0; i < 60; i++) {
                game.tick();
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32));
                Thread.sleep(2);
                double[] e = drawnEnd();
                all++;
                if (e == null || lines().getAlpha() < 0.5) {
                    hidden++;
                    continue;
                }
                if (first == null) first = e;
                stir = Math.max(stir, Math.hypot(e[0] - first[0], e[1] - first[1]));
            }
            System.out.printf("rest: popup %s, spin %.2f %.2f read %.2f %.2f, off %.3f, stirs %.1f px%n", popup, sx, sy,
                    service.model.spinX, service.model.spinY, Math.toDegrees(Math.sin(drawnAngle() - game.angle())), stir);
            if (popup) {
                shot("live-popup");
                touchGame(MotionEvent.ACTION_DOWN, ox + k * 500, oy + k * 700);
                touchGame(MotionEvent.ACTION_UP, ox + k * 500, oy + k * 700);
            }
            worst = Math.max(worst, stir);
            // The first popup's size is only learned once it closes.
            assertEquals(sx, service.model.spinX, round == 1 ? 0.15 : 0.06);
            assertEquals(sy, service.model.spinY, round == 1 ? 0.15 : 0.06);
        }
        System.out.printf("rest: worst %.1f px, hidden %d/%d%n", worst, hidden, all);
        assertTrue("stirs " + worst, worst < 0.5);
        assertTrue("hidden " + hidden, hidden < 0.05 * all);
    }

    private void shot(String name) throws Exception {
        Bitmap b = Bitmap.createBitmap(pixels(), W, H, Bitmap.Config.ARGB_8888);
        try (java.io.FileOutputStream out = new java.io.FileOutputStream("build/preview-" + name + ".png")) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    @Test public void marksEveryBallByItself() throws Exception {
        press(R.string.live);
        service.startLiveAsShared();
        waitFor(() -> service.model.balls == 15 && looks > 3, 20);
        assertEquals(15, service.model.balls);
        service.ringsUntil = Long.MAX_VALUE;
        int before = looks;
        waitFor(() -> looks > before + 3, 20);
        assertTrue("keeps looking", looks > before + 3);
        Bitmap b = Bitmap.createBitmap(pixels(), W, H, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true);
        View lines = null;
        for (View v : OverlayTest.windows(service)) if (v instanceof LinesView) lines = v;
        lines.layout(0, 0, W, H);
        waitFor(() -> false, 1);
        int[] bare = pixels();
        lines.draw(new Canvas(b));
        // A ring beside the white ball, where the bare game shows none.
        float x = service.model.x[Model.CUE] * W, y = service.model.y[Model.CUE] * H;
        int ring = 0;
        for (int i = 0; i < 60; i++) {
            for (float r = 20; r < 32; r++) {
                int px = (int) (x + r * Math.cos(i / 9.55)), py = (int) (y + r * Math.sin(i / 9.55));
                if (android.graphics.Color.red(b.getPixel(px, py)) > android.graphics.Color.red(bare[py * W + px]) + 40) ring++;
            }
        }
        assertTrue("no ring: " + ring, ring > 60);
        try (java.io.FileOutputStream out = new java.io.FileOutputStream("build/preview-live.png")) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        press(R.string.live_off);
        int after = looks;
        waitFor(() -> false, 3);
        assertTrue("stops looking", looks <= after + 1);
        assertEquals(0, touches);
    }
}
