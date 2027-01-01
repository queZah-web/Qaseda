package com.qaseda.aimline;

import static org.junit.Assert.*;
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

    @Test public void overlayLifecycle() {
        ServiceController<OverlayService> c =
                Robolectric.buildService(OverlayService.class).create().startCommand(0, 1);
        OverlayService s = c.get();
        List<View> views = windows(s);
        assertEquals(Model.COUNT + 2, views.size());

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
        saved.load(context.getSharedPreferences("aim", Context.MODE_PRIVATE));
        assertEquals(s.model.x[Model.CUE], saved.x[Model.CUE], 0);

        ViewGroup menu = (ViewGroup) views.get(Model.COUNT + 1);
        ViewGroup items = (ViewGroup) menu.getChildAt(1);
        touch(menu.getChildAt(0), MotionEvent.ACTION_DOWN, 5, 5);
        touch(menu.getChildAt(0), MotionEvent.ACTION_UP, 5, 5);
        assertEquals(View.VISIBLE, items.getVisibility());
        items.getChildAt(0).performClick();
        for (int i = 0; i < Model.COUNT; i++) assertEquals(View.GONE, views.get(1 + i).getVisibility());
        items.getChildAt(1).performClick();
        assertEquals(View.VISIBLE, views.get(1 + Model.TOP_LEFT).getVisibility());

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

    /** Draws the overlay to build/preview.png, over the image in AIM_BACKGROUND if that is set. */
    @Test public void rendersLines() throws Exception {
        String bg = System.getenv("AIM_BACKGROUND");
        Bitmap out = bg == null ? Bitmap.createBitmap(1672, 941, Bitmap.Config.ARGB_8888)
                : BitmapFactory.decodeFile(bg).copy(Bitmap.Config.ARGB_8888, true);
        Model m = new Model();
        m.target = true;
        m.move(Model.CUE, 917f / 1672, 481f / 941);
        m.move(Model.AIM, 1003f / 1672, 385f / 941);
        m.move(Model.TARGET, 1023f / 1672, 372f / 941);
        LinesView v = new LinesView(context, m);
        v.layout(0, 0, out.getWidth(), out.getHeight());
        Canvas canvas = new Canvas(out);
        v.draw(canvas);
        int size = 80;
        for (int i = 0; i < Model.COUNT; i++) {
            HandleView handle = new HandleView(context, i, null);
            handle.layout(0, 0, size, size);
            canvas.save();
            canvas.translate(m.x[i] * out.getWidth() - size / 2f, m.y[i] * out.getHeight() - size / 2f);
            handle.draw(canvas);
            canvas.restore();
        }
        assertNotNull(m.shot(out.getWidth(), out.getHeight()).ghost);
        new File("build").mkdirs();
        try (FileOutputStream f = new FileOutputStream("build/preview.png")) {
            out.compress(Bitmap.CompressFormat.PNG, 100, f);
        }
    }
}
