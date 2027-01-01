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

    private static List<View> windows(OverlayService s) {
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
        click(items, R.string.level_pro);
        assertEquals(AutoPlayer.PERFECT, s.model.level);
        click(items, R.string.marks);
        assertEquals(View.VISIBLE, views.get(1 + Model.POWER_FULL).getVisibility());
        assertEquals(View.GONE, views.get(1 + Model.SPIN_CENTER).getVisibility());
        click(items, R.string.spin_off);
        assertEquals(View.VISIBLE, views.get(1 + Model.SPIN_EDGE).getVisibility());
        assertEquals(View.GONE, views.get(1 + Model.SPIN_OPEN).getVisibility());
        assertTrue(s.model.neverBlack);

        s.onConfigurationChanged(context.getResources().getConfiguration());
        c.destroy();
        assertTrue(windows(s).isEmpty());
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

    @Test public void activityOpens() {
        assertNotNull(Robolectric.buildActivity(MainActivity.class).setup().get());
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
