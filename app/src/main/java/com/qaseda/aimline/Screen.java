package com.qaseda.aimline;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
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
    /** The one handed over last. */
    private Image given;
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
        given = latest;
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
        buf.rewind();
        int wide = plane.getRowStride() / 4;
        Bitmap b = Bitmap.createBitmap(wide, h, Bitmap.Config.ARGB_8888);
        // The last row may come without its padding, which the copy would insist on.
        if (buf.remaining() < wide * h * 4) {
            ByteBuffer whole = ByteBuffer.allocateDirect(wide * h * 4);
            whole.put(buf);
            whole.rewind();
            buf = whole;
        }
        b.copyPixelsFromBuffer(buf);
        int[] out = new int[w * h];
        b.getPixels(out, 0, w, 0, 0, w, h);
        b.recycle();
        for (int i = 0; i < out.length; i++) out[i] |= 0xFF000000;
        return out;
    }

    /** Whether the screen has changed since the last picture handed over. */
    boolean fresh() {
        return latest == null || latest != given;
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
