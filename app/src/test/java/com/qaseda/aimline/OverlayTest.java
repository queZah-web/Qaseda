package com.qaseda.aimline;

import com.qaseda.engine.Planner;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowSettings;
import org.robolectric.shadows.ShadowWindowManagerImpl;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w836dp-h470dp-land-xhdpi")
public class OverlayTest {
    private Context context;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        ShadowSettings.setCanDrawOverlays(true);
    }

    static List<View> windows(OverlayService s) {
        return ((ShadowWindowManagerImpl) Shadow.extract(s.getSystemService(WindowManager.class))).getViews();
    }

    private static void touch(View v, int action, float x, float y) {
        long t = SystemClock.uptimeMillis();
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, action, x, y, 0));
    }

    private void click(ViewGroup items, int text) {
        java.util.ArrayList<View> found = new java.util.ArrayList<>();
        items.findViewsWithText(found, context.getString(text), View.FIND_VIEWS_WITH_TEXT);
        assertEquals(1, found.size());
        found.get(0).performClick();
    }

    @Test public void overlayLifecycle() {
        ServiceController<OverlayService> c =
                Robolectric.buildService(OverlayService.class).create().startCommand(0, 1);
        OverlayService s = c.get();
        List<View> views = windows(s);
        assertEquals(Model.COUNT + 3, views.size());

        WindowManager.LayoutParams p = (WindowManager.LayoutParams) views.get(0).getLayoutParams();
        assertTrue((p.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0);
        assertTrue(p.alpha <= 0.8f);

        float before = s.model.x[Model.CUE];
        View cue = views.get(1 + Model.CUE);
        touch(cue, MotionEvent.ACTION_DOWN, 10, 10);
        touch(cue, MotionEvent.ACTION_MOVE, 60, 10);
        touch(cue, MotionEvent.ACTION_UP, 60, 10);
        assertTrue(s.model.x[Model.CUE] > before);
        Model saved = new Model();
        saved.load(context.getSharedPreferences("aim2", Context.MODE_PRIVATE));
        assertEquals(s.model.x[Model.CUE], saved.x[Model.CUE], 0);

        ViewGroup menu = (ViewGroup) views.get(Model.COUNT + 2);
        ViewGroup items = (ViewGroup) menu.getChildAt(1);
        touch(menu.getChildAt(0), MotionEvent.ACTION_DOWN, 5, 5);
        touch(menu.getChildAt(0), MotionEvent.ACTION_UP, 5, 5);
        assertEquals(View.VISIBLE, items.getVisibility());
        click(items, R.string.more);
        click(items, R.string.lock);
        for (int i = 0; i < Model.COUNT; i++) assertEquals(View.GONE, views.get(1 + i).getVisibility());
        click(items, R.string.table);
        assertEquals(View.VISIBLE, views.get(1 + Model.TOP_LEFT).getVisibility());

        View pad = views.get(Model.COUNT + 1);
        pad.layout(0, 0, 300, 300);
        touch(pad, MotionEvent.ACTION_DOWN, 40, 80);
        touch(pad, MotionEvent.ACTION_UP, 40, 80);
        assertEquals(0.9f, s.model.power, 0.01f);
        touch(pad, MotionEvent.ACTION_DOWN, 190, 236);
        touch(pad, MotionEvent.ACTION_UP, 190, 236);
        assertEquals(-1f, s.model.spinY, 0.01f);
        click(items, R.string.scan);
        assertEquals(ScanActivity.class.getName(), shadowOf(RuntimeEnvironment.getApplication())
                .getNextStartedActivity().getComponent().getClassName());

        click(items, R.string.auto);
        assertEquals(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS,
                shadowOf(RuntimeEnvironment.getApplication()).getNextStartedActivity().getAction());
        // Starts at its best.
        assertEquals(AutoPlayer.PERFECT, s.model.level);
        click(items, R.string.level_natural);
        assertEquals(AutoPlayer.NATURAL, s.model.level);
        click(items, R.string.marks);
        assertEquals(View.VISIBLE, views.get(1 + Model.POWER_FULL).getVisibility());
        assertEquals(View.GONE, views.get(1 + Model.SPIN_CENTER).getVisibility());
        click(items, R.string.spin_direct);
        assertEquals(View.VISIBLE, views.get(1 + Model.SPIN_EDGE).getVisibility());
        assertEquals(View.GONE, views.get(1 + Model.SPIN_OPEN).getVisibility());
        assertTrue(s.model.neverBlack);

        s.onConfigurationChanged(context.getResources().getConfiguration());
        c.destroy();
        assertTrue(windows(s).isEmpty());
    }

    private static void tap(View v, float x, float y) {
        touch(v, MotionEvent.ACTION_DOWN, x, y);
        touch(v, MotionEvent.ACTION_UP, x, y);
    }

    private static void drawTo(View v, String name) throws Exception {
        Bitmap b = Bitmap.createBitmap(1870, 841, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawBitmap(drawMatch(48, true, 1), 0, 0, null);
        v.draw(c);
        new File("build").mkdirs();
        try (FileOutputStream f = new FileOutputStream("build/preview-" + name + ".png")) {
            b.compress(Bitmap.CompressFormat.PNG, 100, f);
        }
    }

    private static void press(View v, android.graphics.RectF r) {
        tap(v, r.centerX(), r.centerY());
    }

    @Test public void learnsWhereTheControlsAre() throws Exception {
        for (boolean popup : new boolean[] {true, false}) {
            Model m = new Model();
            int[] events = new int[3];
            int[] px = new int[1870 * 841];
            drawMatch(48, true, 1).getPixels(px, 0, 1870, 0, 0, 1870, 841);
            TeachView v = new TeachView(context, m, px, 1870, 841, false, new TeachView.Listener() {
                @Override public void openSpin() {
                    events[0]++;
                }

                @Override public void done(boolean finished) {
                    events[finished ? 1 : 2]++;
                }
            });
            v.layout(0, 0, 1870, 841);
            Detector known = Detector.scan(px, 1870, 841, 360, 203, 1513, 739, 20, true);
            Detector.Ball cue = known.balls.get(0), other = known.balls.get(3), black = known.balls.get(0);
            for (Detector.Ball b : known.balls) if (b.black) black = b;
            float[][] at = {{360, 203}, {1513, 739}, {(float) cue.x + 7, (float) cue.y - 6}, null, {(float) black.x, (float) black.y},
                    null, null, {1783, 60}, {935, 470}, {1100, 470}, {300, 800}};
            for (int i = 0; i < at.length; i++) {
                drawTo(v, "teach" + i);
                assertEquals(i, v.step());
                if (i == TeachView.BALLS) {
                    assertEquals(known.balls.size(), v.balls());
                    // A wrong ring goes with a touch and comes back with another.
                    tap(v, (float) other.x + 3, (float) other.y);
                    assertEquals(known.balls.size() - 1, v.balls());
                    tap(v, (float) other.x + 6, (float) other.y - 5);
                    assertEquals(known.balls.size(), v.balls());
                } else if (i == TeachView.STICK) {
                    press(v, v.skipArea());
                    continue;
                } else if (i == TeachView.POWER) {
                    touch(v, MotionEvent.ACTION_DOWN, 147, 270);
                    touch(v, MotionEvent.ACTION_MOVE, 147, 500);
                    touch(v, MotionEvent.ACTION_UP, 147, 685);
                } else {
                    if (i > 1) {
                        // Nothing shown yet, so there is nothing to confirm.
                        press(v, v.nextArea());
                        assertEquals(i, v.step());
                    }
                    if (!popup && i == TeachView.SPIN_CLOSE) {
                        press(v, v.skipArea());
                        break;
                    }
                    tap(v, at[i][0], at[i][1]);
                }
                press(v, v.nextArea());
            }
            assertArrayEquals(new int[] {1, 1, 0}, events);
            assertTrue(m.taught);
            assertEquals(popup ? AutoPlayer.SPIN_POPUP : AutoPlayer.SPIN_DIRECT, m.spinMode);
            assertEquals(360, m.x[Model.TOP_LEFT] * 1870, 0.01);
            assertEquals(270, m.y[Model.POWER_ZERO] * 841, 0.01);
            assertEquals(685, m.y[Model.POWER_FULL] * 841, 0.01);
            assertEquals(1100, m.x[Model.SPIN_EDGE] * 1870, 0.01);

            // The same after being put away and taken out again.
            File file = new File(context.getFilesDir(), "t.looks");
            m.looks.save(file);
            m.looks = Taught.load(file);
            Detector d = m.detect(px, 1870, 841, true);
            assertEquals(known.balls.size(), d.balls.size());
            assertEquals(cue.x, d.balls.get(0).x, 1.5);
            for (Detector.Ball b : d.balls) if (b.black) assertEquals(black.x, b.x, 1.5);
            // What was shown by hand is not moved by a guess.
            m.move(Model.POWER_FULL, 0.2f, 0.9f);
            m.fit(Layout.find(px, 1870, 841), 1870, 841);
            assertEquals(0.9f, m.y[Model.POWER_FULL], 0);
            assertEquals(1, m.prepare(px, 1870, 841).size());
            Bitmap report = Report.draw(px, 1870, 841, m, "test");
            try (FileOutputStream f = new FileOutputStream("build/preview-report.png")) {
                report.compress(Bitmap.CompressFormat.PNG, 100, f);
            }
        }
    }

    @Test public void learnsWhereOurBallsAreShown() throws Exception {
        Model m = new Model();
        int[] px = new int[1870 * 841], done = {0};
        drawMatch(48, true, 1).getPixels(px, 0, 1870, 0, 0, 1870, 841);
        TeachView v = new TeachView(context, m, px, 1870, 841, true, new TeachView.Listener() {
            @Override public void openSpin() {
            }

            @Override public void done(boolean finished) {
                done[0]++;
            }
        });
        v.layout(0, 0, 1870, 841);
        drawTo(v, "rows0");
        assertEquals(TeachView.OURS, v.step());
        touch(v, MotionEvent.ACTION_DOWN, 345, 78);
        touch(v, MotionEvent.ACTION_MOVE, 700, 130);
        touch(v, MotionEvent.ACTION_UP, 715, 131);
        drawTo(v, "rows1");
        press(v, v.nextArea());
        assertEquals(TeachView.THEIRS, v.step());
        drawTo(v, "rows2");
        press(v, v.skipArea());
        assertEquals(1, done[0]);
        assertEquals(3, m.row(px, 1870, 841, Layout.find(px, 1870, 841), true).size());
        assertNull(m.theirs);
        android.content.SharedPreferences p = context.getSharedPreferences("rows", Context.MODE_PRIVATE);
        m.save(p);
        Model again = new Model();
        again.load(p);
        assertArrayEquals(m.ours, again.ours, 0);
    }

    /** Renders the open menu over a game, to look at. */
    @Test public void menuLooksRight() throws Exception {
        ServiceController<OverlayService> c = Robolectric.buildService(OverlayService.class).create().startCommand(0, 1);
        ViewGroup menu = (ViewGroup) windows(c.get()).get(Model.COUNT + 2);
        for (int shot = 0; shot < 2; shot++) {
            if (shot == 0) menu.getChildAt(0).performClick();
            else click((ViewGroup) menu.getChildAt(1), R.string.more);
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600));
            Bitmap b = Bitmap.createBitmap(1672, 940, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(b);
            canvas.drawBitmap(drawMatch(48, true, 0.9f), 0, 0, null);
            WindowManager.LayoutParams p = (WindowManager.LayoutParams) menu.getLayoutParams();
            menu.measure(View.MeasureSpec.makeMeasureSpec(1672, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(940, View.MeasureSpec.AT_MOST));
            menu.layout(0, 0, menu.getMeasuredWidth(), menu.getMeasuredHeight());
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600));
            assertTrue("fits", p.y + menu.getHeight() <= 940 && p.x + menu.getWidth() <= 1672);
            canvas.save();
            canvas.translate(p.x, p.y);
            menu.draw(canvas);
            canvas.restore();
            View pad = windows(c.get()).get(Model.COUNT + 1);
            pad.layout(0, 0, 300, 300);
            canvas.translate(1672 - 310, 940 - 310);
            pad.draw(canvas);
            try (FileOutputStream f = new FileOutputStream("build/preview-menu" + shot + ".png")) {
                b.compress(Bitmap.CompressFormat.PNG, 100, f);
            }
        }
        c.destroy();
    }

    @Test public void opensTheChosenGameAndKeepsItsOwnSettings() {
        android.content.pm.ResolveInfo r = new android.content.pm.ResolveInfo();
        r.activityInfo = new android.content.pm.ActivityInfo();
        r.activityInfo.packageName = "some.pool";
        r.activityInfo.name = "some.pool.Main";
        r.activityInfo.applicationInfo = new android.content.pm.ApplicationInfo();
        r.activityInfo.applicationInfo.packageName = "some.pool";
        r.nonLocalizedLabel = "Pool";
        android.content.pm.PackageInfo info = new android.content.pm.PackageInfo();
        info.packageName = "some.pool";
        info.applicationInfo = r.activityInfo.applicationInfo;
        shadowOf(context.getPackageManager()).installPackage(info);
        shadowOf(context.getPackageManager()).addResolveInfoForIntent(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), r);
        context.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE).edit()
                .putString(MainActivity.GAME, "some.pool").commit();
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        click((ViewGroup) a.findViewById(android.R.id.content), R.string.open_game);
        assertNotNull(shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService());
        // Android asks about the screen first; whatever the answer, the game opens and lines are wanted.
        Intent ask = shadowOf(a).getNextStartedActivity();
        assertEquals(ScanActivity.class.getName(), ask.getComponent().getClassName());
        for (int answer : new int[] {android.app.Activity.RESULT_OK, android.app.Activity.RESULT_CANCELED}) {
            ScanActivity scan = Robolectric.buildActivity(ScanActivity.class, ask).create().get();
            scan.onActivityResult(1, answer, new Intent());
            Intent told = shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService();
            assertEquals(answer == android.app.Activity.RESULT_OK ? OverlayService.CONSENT : OverlayService.DECLINED, told.getAction());
            assertTrue(told.getBooleanExtra(OverlayService.LINES, false));
            Intent opened = shadowOf(scan).getNextStartedActivity();
            assertEquals("some.pool", opened.getComponent().getPackageName());
            assertTrue(scan.isFinishing());
        }

        ServiceController<OverlayService> c = Robolectric.buildService(OverlayService.class).create();
        int others = windows(c.get()).size(); // the activity's own
        c.startCommand(0, 1);
        c.get().model.taught = true;
        c.get().model.save(context.getSharedPreferences("aim2-some.pool", Context.MODE_PRIVATE));
        context.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE).edit()
                .putString(MainActivity.GAME, "other.pool").commit();
        c.startCommand(0, 2);
        assertFalse(c.get().model.taught);
        context.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE).edit()
                .putString(MainActivity.GAME, "some.pool").commit();
        c.startCommand(0, 3);
        assertTrue(c.get().model.taught);
        c.destroy();
        assertEquals(others, windows(c.get()).size());
    }

    @Test public void withoutPermissionItStopsInsteadOfCrashing() {
        ShadowSettings.setCanDrawOverlays(false);
        OverlayService s = Robolectric.buildService(OverlayService.class).create().startCommand(0, 1).get();
        assertTrue(shadowOf(s).isStoppedBySelf());
    }

    @Test public void stopActionStops() {
        OverlayService s = Robolectric.buildService(OverlayService.class,
                new Intent(OverlayService.STOP)).create().startCommand(0, 1).get();
        assertTrue(shadowOf(s).isStoppedBySelf());
    }

    @Test @Config(qualifiers = "w400dp-h850dp-port-xhdpi") public void activityOpens() throws Exception {
        View v = Robolectric.buildActivity(MainActivity.class).setup().get().findViewById(android.R.id.content);
        Bitmap b = Bitmap.createBitmap(800, 1700, Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        try (FileOutputStream f = new FileOutputStream("build/preview-main.png")) {
            b.compress(Bitmap.CompressFormat.PNG, 100, f);
        }
    }

    /** The saved game holds every part of it, byte for byte. */
    @Test public void packsTheGame() throws Exception {
        java.io.File web = java.io.File.createTempFile("base", ".apk"), lib = java.io.File.createTempFile("split", ".apk");
        for (java.io.File f : new java.io.File[] {web, lib}) {
            try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(new FileOutputStream(f))) {
                z.putNextEntry(new java.util.zip.ZipEntry(f == web ? "assets/www/index.html" : "lib/arm64-v8a/libflutter.so"));
                z.write(new byte[100000]);
            }
        }
        assertEquals("HTML", GameFile.madeWith(java.util.Arrays.asList(web)));
        assertEquals("Flutter", GameFile.madeWith(java.util.Arrays.asList(web, lib)));
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        GameFile.pack(java.util.Arrays.asList(web, lib), out);
        java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(out.toByteArray()));
        for (java.io.File f : new java.io.File[] {web, lib}) {
            assertTrue(in.getNextEntry().getName().endsWith(f.getName()));
            org.junit.Assert.assertArrayEquals(java.nio.file.Files.readAllBytes(f.toPath()), in.readAllBytes());
        }
        assertNull(in.getNextEntry());
    }

    @Test public void easingArrives() {
        Model to = new Model(), m = new Model();
        to.move(Model.AIM, 0.9f, 0.9f);
        to.power = 1;
        int frames = 1;
        while (!m.ease(to, 0.35f)) frames++;
        assertTrue("took " + frames, frames < 25);
        assertEquals(0.9f, m.x[Model.AIM], 0);
        assertEquals(1f, m.power, 0);
    }

    @Test(timeout = 8000) public void linesGlideToTheNewAimThenRest() throws Exception {
        Model m = new Model();
        m.balls = 0;
        m.power = 0.1f;
        LinesView v = new LinesView(context, m);
        Robolectric.buildActivity(android.app.Activity.class).setup().get().setContentView(v);
        shadowOf(android.os.Looper.getMainLooper()).idle();
        v.layout(0, 0, 1672, 941);
        v.changed();
        waitIdle(v);
        double before = v.cueTrack().end()[1];
        m.move(Model.AIM, m.x[Model.CUE], 0.9f);
        v.changed();
        m.power = 0.15f; // changes while a frame is in flight must not be lost
        v.changed();
        waitIdle(v);
        double[] end = v.cueTrack().end();
        assertTrue(before < 0.51 * 941 && end[1] > 0.51 * 941);
        LinesView direct = new LinesView(context, m);
        direct.layout(0, 0, 1672, 941);
        direct.settle();
        assertArrayEquals(direct.cueTrack().end(), end, 1e-3);
        v.close();
        direct.close();
    }

    private static void waitIdle(LinesView v) throws Exception {
        do {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20));
            Thread.sleep(2);
        } while (!v.isIdle());
    }

    /** Scans the image in AIM_BACKGROUND and draws the prediction on it, to build/preview-*.png. */
    @Test public void scansAndRenders() throws Exception {
        String bg = System.getenv("AIM_BACKGROUND");
        assumeTrue(bg != null);
        Bitmap game = BitmapFactory.decodeFile(bg);
        int w = game.getWidth(), h = game.getHeight();
        int[] px = new int[w * h];
        game.getPixels(px, 0, w, 0, 0, w, h);
        Model m = new Model();
        long t = System.nanoTime();
        Detector d = Detector.scan(px, w, h, Math.round(m.left() * w), Math.round(m.top() * h),
                Math.round(m.right() * w), Math.round(m.bottom() * h), m.radius(w));
        System.out.println("scan ms " + (System.nanoTime() - t) / 1e6 + " r " + d.radius + " cue " + d.cueFound
                + " aim " + java.util.Arrays.toString(d.aim));
        for (Detector.Ball b : d.balls) {
            System.out.printf("%.0f,%.0f r%.1f w%.2f %08x%n", b.x, b.y, b.r, b.white, b.color);
        }
        assertEquals(16, d.balls.size());
        // Up and to the right, along the thick white stroke, whatever other lines cross the cue ball.
        assertEquals(Math.toRadians(-42.3), Math.atan2(d.aim[1], d.aim[0]), 0.01);
        Planner.Scene scene = m.scene(d, w, h);
        assertEquals(869, scene.balls.get(scene.black)[0], 2);
        t = System.nanoTime();
        scene.neverBlack = true;
        scene.spin = 1;
        Planner.Shot shot = Planner.best(scene, 2);
        System.out.printf("plan ms %.0f angle %.1f power %.2f safety %.2f%n", (System.nanoTime() - t) / 1e6,
                Math.toDegrees(shot.angle), shot.power, shot.safety);
        m.apply(d, w, h);
        render(game, m, "soft", 0.3f, 0, 0);
        render(game, m, "hard", 1f, 0, 0);
        render(game, m, "draw", 0.6f, 0.7f, -0.7f);
        m.move(Model.AIM, m.x[Model.CUE] + (float) (0.1 * h * Math.cos(shot.angle)) / w,
                m.y[Model.CUE] + (float) (0.1 * Math.sin(shot.angle)));
        render(game, m, "auto", (float) shot.power, (float) shot.spinX, (float) shot.spinY);
        for (int i = 0; i < 200; i++) m.shot(w, h).get();
        t = System.nanoTime();
        for (int i = 0; i < 100; i++) m.shot(w, h).get();
        System.out.println("sim ms " + (System.nanoTime() - t) / 1e8);
    }

    /** A drawn two-player game: table, players, balls and a cue pointing at this angle. */
    private static Bitmap drawMatch(double degrees, boolean mine, float k) {
        Bitmap out = Bitmap.createBitmap(Math.round(1870 * k), Math.round(841 * k), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.scale(k, k);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        c.drawColor(0xFF161C30);
        p.setColor(0xFF6A2A20);
        c.drawRect(293, 138, 1580, 803, p);
        p.setColor(0xFF2699DA);
        c.drawRect(345, 188, 1528, 754, p);
        p.setShader(new android.graphics.RadialGradient(936, 470, 700, 0xFF269CD9, 0xFF0D78BE, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(360, 203, 1513, 739, p);
        p.setShader(null);
        for (int i = 0; i < 2; i++) {
            p.setColor((i == 0) == mine ? 0xFF45C83C : 0xFFB92F38);
            c.drawRect(746 + 274 * i, 17, 852 + 274 * i, 123, p);
            p.setColor(0xFF7A35C9);
            c.drawRect(752 + 274 * i, 23, 846 + 274 * i, 117, p);
        }
        int[] colors = {0xFFF8BB06, 0xFF0560E8, 0xFFEC1C26, 0xFF6126BC, 0xFFF97707, 0xFF12B138, 0xFF733219};
        for (int b = 0; b < 16; b++) {
            float x = b == 0 ? 800 : 440 + 70 * b, y = b == 0 ? 450 : 260 + 190 * (b % 3);
            p.setColor(b == 0 ? 0xFFFFFFFF : b == 8 ? 0xFF080808 : colors[(b - 1) % 8 % 7]);
            c.drawCircle(x, y, 20, p);
            p.setColor(0xFFFFFFFF);
            if (b > 8) c.drawCircle(x + 4, y + 6, 11, p);
        }
        // Our balls, solids, in the first three places.
        for (int i = 0; i < 3; i++) {
            p.setColor(colors[i]);
            c.drawCircle(375 + 64.6f * i, 105, 18, p);
        }
        c.translate(800, 450);
        c.rotate((float) degrees);
        p.setColor(0xFFFFFFFF);
        c.drawRect(22, -2.5f, 160, 2.5f, p);
        p.setColor(0xFFEAA560);
        c.drawRect(-700, -6, -50, 6, p);
        return out;
    }

    @Test public void readsTheTwoPlayerGame() {
        for (float k : new float[] {1, 1.28f}) {
            for (double angle : new double[] {3, 48, 131.3, 222, 307.7}) {
                Bitmap b = drawMatch(angle, true, k);
                int w = b.getWidth(), h = b.getHeight();
                int[] px = new int[w * h];
                b.getPixels(px, 0, w, 0, 0, w, h);
                Model m = new Model();
                m.fit(Layout.find(px, w, h), w, h);
                assertTrue(m.fitted);
                assertEquals(360 * k, m.left() * w, 2.5);
                assertEquals(739 * k, m.bottom() * h, 2.5);
                assertEquals(147 * k, m.x[Model.POWER_ZERO] * w, 3);
                Layout l = m.players(px, w, h);
                Planner.Scene s = m.scene(m.detect(px, w, h, true), l, px, w, h);
                assertTrue(s.match && s.myTurn);
                assertEquals(1, s.group);
                assertEquals(Math.toRadians(angle), Math.atan2(s.aim[1], s.aim[0]) + (angle > 180 ? 2 * Math.PI : 0), 0.0035);
                int stripes = 0;
                for (boolean x : s.stripe) if (x) stripes++;
                assertEquals(1000 * k, s.balls.get(s.black)[0], 2);
                assertEquals(7, stripes);
            }
        }
        Bitmap b = drawMatch(48, false, 1);
        int[] px = new int[1870 * 841];
        b.getPixels(px, 0, 1870, 0, 0, 1870, 841);
        assertEquals(Layout.OTHER, Layout.find(px, 1870, 841).turn);
    }

    /** As below, on the two-player game in MATCH_BACKGROUND. */
    @Test public void playsOnTheRealMatchPicture() throws Exception {
        String bg = System.getenv("MATCH_BACKGROUND");
        assumeTrue(bg != null);
        Bitmap game = BitmapFactory.decodeFile(bg);
        int w = game.getWidth(), h = game.getHeight();
        int[] px = new int[w * h];
        game.getPixels(px, 0, w, 0, 0, w, h);
        Model m = new Model();
        m.fit(Layout.find(px, w, h), w, h);
        Detector d = m.detect(px, w, h, true);
        Planner.Scene s = m.scene(d, m.players(px, w, h), px, w, h);
        assertTrue(s.match && s.myTurn);
        assertEquals(12, s.balls.size());
        assertEquals(1333, s.balls.get(s.black)[0], 2);
        for (int i = 0; i < s.stripe.length; i++) System.out.printf("%.0f,%.0f stripe %b%n", s.balls.get(i)[0], s.balls.get(i)[1], s.stripe[i]);
        s.target = new boolean[12];
        for (int i = 0; i < 12; i++) s.target[i] = i != s.black;
        Planner.Shot shot = Planner.best(s, 2);
        System.out.printf("match plan angle %.1f power %.2f safety %.2f%n", Math.toDegrees(shot.angle), shot.power, shot.safety);
        m.apply(d, w, h);
        m.move(Model.AIM, m.x[Model.CUE] + (float) (0.1 * h * Math.cos(shot.angle)) / w,
                m.y[Model.CUE] + (float) (0.1 * Math.sin(shot.angle)));
        render(game, m, "match", (float) shot.power, 0, 0);
    }

    private void render(Bitmap game, Model m, String name, float power, float sx, float sy) throws Exception {
        Bitmap out = game.copy(Bitmap.Config.ARGB_8888, true);
        Canvas canvas = new Canvas(out);
        canvas.drawColor(0x77000000);
        m.power = power;
        m.spin(sx, sy);
        LinesView v = new LinesView(context, m);
        v.layout(0, 0, out.getWidth(), out.getHeight());
        v.settle();
        v.draw(canvas);
        PadView pad = new PadView(context, m, null);
        pad.layout(0, 0, 300, 300);
        canvas.translate(out.getWidth() - 300, out.getHeight() - 300);
        pad.draw(canvas);
        new File("build").mkdirs();
        try (FileOutputStream f = new FileOutputStream("build/preview-" + name + ".png")) {
            out.compress(Bitmap.CompressFormat.PNG, 100, f);
        }
    }
}
