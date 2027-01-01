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

/** Takes single screenshots on request. Nothing is captured in between, stored or sent anywhere. */
final class Screen {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final int dpi;
    private final Runnable onEnded;
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;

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

    /** Hands over the pixels, or null if no picture arrived in time. */
    void grab(int w, int h, Consumer<int[]> then) {
        if (display == null || reader != null) {
            then.accept(null);
            return;
        }
        ImageReader r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
        reader = r;
        Runnable timeout = () -> finish(r, null, then);
        r.setOnImageAvailableListener(source -> {
            int[] px = null;
            try (Image image = source.acquireLatestImage()) {
                if (image == null) return;
                px = pixels(image, w, h);
            }
            main.removeCallbacks(timeout);
            finish(r, px, then);
        }, main);
        main.postDelayed(timeout, 2000);
        display.resize(w, h, dpi);
        display.setSurface(r.getSurface());
    }

    private void finish(ImageReader r, int[] px, Consumer<int[]> then) {
        if (reader != r) return;
        reader = null;
        if (display != null) display.setSurface(null);
        r.close();
        then.accept(px);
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
