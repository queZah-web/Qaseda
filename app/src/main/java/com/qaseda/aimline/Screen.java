package com.qaseda.aimline;

import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.function.Consumer;

/** Gives screenshots on request. They stay in memory, and capturing stops soon after the last request. */
final class Screen {
    /** Looks at every picture as it comes, on a thread of its own. */
    interface Eye {
        /** Where to put the next picture of this many pixels. */
        int[] buffer(int size);

        /** The picture, and when the screen showed it, in uptime milliseconds. */
        void see(int[] px, long at);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("screen", Process.THREAD_PRIORITY_DISPLAY);
    private final Handler back;
    private final int dpi;
    private final Runnable onEnded;
    // All below is guarded by this.
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private Image latest;
    private Consumer<int[]> waiting;
    private Eye eye;
    private final Runnable timeout = this::timedOut, rest = this::shut;

    Screen(Context c, int resultCode, Intent consent, int w, int h, Runnable onEnded) {
        dpi = c.getResources().getDisplayMetrics().densityDpi;
        this.onEnded = onEnded;
        thread.start();
        back = new Handler(thread.getLooper());
        projection = c.getSystemService(MediaProjectionManager.class).getMediaProjection(resultCode, consent);
        projection.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() {
                release();
                onEnded.run();
            }
        }, main);
        display = projection.createVirtualDisplay("aim", w, h, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, null, null, main);
    }

    /** Hands over what is on screen now, or null if no picture arrives in time. */
    void grab(int w, int h, Consumer<int[]> then) {
        synchronized (this) {
            if (display != null && waiting == null) {
                waiting = then;
                open(w, h);
                main.removeCallbacks(timeout);
                main.postDelayed(timeout, 2500);
                if (latest != null) back.post(this::deliver);
                return;
            }
        }
        then.accept(null);
    }

    /** From now on shows every picture to this eye; null for no longer. */
    synchronized void follow(int w, int h, Eye next) {
        eye = next;
        if (next == null) {
            main.postDelayed(rest, 15000);
            return;
        }
        if (display == null) return;
        open(w, h);
        if (latest != null) back.post(this::look);
    }

    /**
     * The newest frame is kept at hand: a still screen sends no new ones, and some phones send a black
     * one first whenever capturing starts.
     */
    private void open(int w, int h) {
        main.removeCallbacks(rest);
        if (reader != null && reader.getWidth() == w && reader.getHeight() == h) return;
        shut();
        ImageReader r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3);
        reader = r;
        r.setOnImageAvailableListener(source -> {
            synchronized (this) {
                if (source != reader) return;
                Image image = source.acquireLatestImage();
                if (image == null) return;
                if (latest != null) latest.close();
                latest = image;
            }
            deliver();
            look();
        }, back);
        display.resize(w, h, dpi);
        display.setSurface(r.getSurface());
    }

    /** Reads the newest picture. Any that come meanwhile are skipped but for the last, so none pile up. */
    private void look() {
        Eye by;
        int[] px;
        long at;
        synchronized (this) {
            by = eye;
            if (by == null || latest == null) return;
            px = by.buffer(reader.getWidth() * reader.getHeight());
            pixels(latest, reader.getWidth(), reader.getHeight(), px);
            long now = SystemClock.uptimeMillis(), age = (System.nanoTime() - latest.getTimestamp()) / 1000000;
            // Some phones stamp pictures by another clock.
            at = now - (age >= 0 && age < 300 ? age : 16);
        }
        by.see(px, at);
    }

    private void deliver() {
        Consumer<int[]> then;
        int[] px;
        synchronized (this) {
            if (waiting == null || latest == null || blank(latest)) return;
            then = waiting;
            waiting = null;
            main.removeCallbacks(timeout);
            px = new int[reader.getWidth() * reader.getHeight()];
            pixels(latest, reader.getWidth(), reader.getHeight(), px);
            // Stop capturing once nothing has asked for a while.
            if (eye == null) main.postDelayed(rest, 15000);
        }
        main.post(() -> then.accept(px));
    }

    private void timedOut() {
        Consumer<int[]> then;
        synchronized (this) {
            then = waiting;
            waiting = null;
            if (eye == null) shut();
        }
        if (then != null) then.accept(null);
    }

    private synchronized void shut() {
        main.removeCallbacks(rest);
        if (display != null && reader != null) display.setSurface(null);
        if (latest != null) latest.close();
        latest = null;
        if (reader != null) reader.close();
        reader = null;
    }

    private static boolean blank(Image image) {
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer buf = plane.getBuffer();
        for (int i = 1; i < 40; i++) {
            int y = image.getHeight() * i / 40;
            for (int j = 1; j < 40; j++) {
                int at = y * plane.getRowStride() + image.getWidth() * j / 40 * 4;
                if ((buf.get(at) | buf.get(at + 1) | buf.get(at + 2)) != 0) return false;
            }
        }
        return true;
    }

    /** Copies a picture out as opaque colours. */
    private static void pixels(Image image, int w, int h, int[] out) {
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer buf = plane.getBuffer();
        buf.rewind();
        IntBuffer all = buf.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        int wide = plane.getRowStride() / 4;
        for (int y = 0; y < h; y++) {
            all.position(y * wide);
            all.get(out, y * w, w);
        }
        // Red comes first in memory, blue in a colour.
        for (int i = 0, n = w * h; i < n; i++) {
            int c = out[i];
            out[i] = 0xFF000000 | (c & 0xFF) << 16 | c & 0xFF00 | c >> 16 & 0xFF;
        }
    }

    private void release() {
        main.removeCallbacks(timeout);
        synchronized (this) {
            eye = null;
        }
        timedOut();
        synchronized (this) {
            if (display != null) display.release();
            display = null;
            projection = null;
        }
        thread.quitSafely();
    }

    void close() {
        MediaProjection p = projection;
        release();
        if (p != null) p.stop();
    }
}
