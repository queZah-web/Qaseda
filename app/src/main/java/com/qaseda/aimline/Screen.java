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
import android.os.Looper;

import java.nio.ByteBuffer;
import java.util.function.Consumer;

/** Gives screenshots on request. They stay in memory, and capturing stops soon after the last request. */
final class Screen {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final int dpi;
    private final Runnable onEnded;
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private Image latest;
    private Consumer<int[]> waiting;
    private final Runnable timeout = this::timedOut, rest = this::shut;

    Screen(Context c, int resultCode, Intent consent, int w, int h, Runnable onEnded) {
        dpi = c.getResources().getDisplayMetrics().densityDpi;
        this.onEnded = onEnded;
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
        if (display == null || waiting != null) {
            then.accept(null);
            return;
        }
        main.removeCallbacks(rest);
        if (reader == null || reader.getWidth() != w || reader.getHeight() != h) open(w, h);
        if (latest != null) {
            deliver(then);
            return;
        }
        waiting = then;
        main.postDelayed(timeout, 2500);
    }

    /**
     * The newest frame is kept at hand: a still screen sends no new ones, and some phones send a black
     * one first whenever capturing starts.
     */
    private void open(int w, int h) {
        shut();
        ImageReader r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3);
        reader = r;
        r.setOnImageAvailableListener(source -> {
            if (source != reader) return;
            Image image = source.acquireLatestImage();
            if (image == null) return;
            if (latest != null) latest.close();
            latest = image;
            if (waiting == null || blank(image)) return;
            Consumer<int[]> then = waiting;
            waiting = null;
            main.removeCallbacks(timeout);
            deliver(then);
        }, main);
        display.resize(w, h, dpi);
        display.setSurface(r.getSurface());
    }

    private void deliver(Consumer<int[]> then) {
        int[] px = pixels(latest, reader.getWidth(), reader.getHeight());
        // Stop capturing once nothing has asked for a while.
        main.postDelayed(rest, 15000);
        then.accept(px);
    }

    private void timedOut() {
        Consumer<int[]> then = waiting;
        waiting = null;
        shut();
        if (then != null) then.accept(null);
    }

    private void shut() {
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

    private static int[] pixels(Image image, int w, int h) {
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer buf = plane.getBuffer();
        int[] out = new int[w * h];
        byte[] row = new byte[w * 4];
        for (int y = 0; y < h; y++) {
            buf.position(y * plane.getRowStride());
            buf.get(row);
            for (int x = 0; x < w; x++) {
                out[y * w + x] = 0xFF000000 | (row[4 * x] & 255) << 16
                        | (row[4 * x + 1] & 255) << 8 | (row[4 * x + 2] & 255);
            }
        }
        return out;
    }

    private void release() {
        main.removeCallbacks(timeout);
        timedOut();
        if (display != null) display.release();
        display = null;
        projection = null;
    }

    void close() {
        MediaProjection p = projection;
        release();
        if (p != null) p.stop();
    }
}
