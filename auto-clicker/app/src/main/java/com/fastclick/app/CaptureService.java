package com.fastclick.app;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.view.Display;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

/** Keeps the newest screen frame available while image recognition is in use. */
public class CaptureService extends Service {
    private static volatile CaptureService instance;
    /** Runs once, on the main thread, after the user grants screen capture. */
    static Runnable whenReady;

    private final Object lock = new Object();
    private HandlerThread thread;
    private Handler frames;
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private Image newest;

    static boolean active() {
        return instance != null;
    }

    /** The newest frame, or null when the screen has not changed since the previous call. */
    static Bitmap takeFrame() {
        CaptureService s = instance;
        if (s == null) return null;
        synchronized (s.lock) {
            if (s.newest == null) return null;
            Image.Plane plane = s.newest.getPlanes()[0];
            int w = s.newest.getWidth(), h = s.newest.getHeight();
            int stride = plane.getRowStride() / plane.getPixelStride();
            Bitmap b = Bitmap.createBitmap(stride, h, Bitmap.Config.ARGB_8888);
            b.copyPixelsFromBuffer(plane.getBuffer());
            s.newest.close();
            s.newest = null;
            return stride == w ? b : Bitmap.createBitmap(b, 0, 0, w, h);
        }
    }

    /**
     * Waits up to timeout ms for the screen to change, then copies it into reuse (or a new picture
     * when the size differs). Returns null when nothing changed. Pixels are in ABGR order.
     */
    static ImageMatcher.Picture awaitFrame(ImageMatcher.Picture reuse, long timeout) {
        CaptureService s = instance;
        if (s == null) return null;
        synchronized (s.lock) {
            if (s.newest == null && timeout > 0) {
                try {
                    s.lock.wait(timeout);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            if (s.newest == null) return null;
            Image.Plane plane = s.newest.getPlanes()[0];
            int w = s.newest.getWidth(), h = s.newest.getHeight();
            int stride = plane.getRowStride() / plane.getPixelStride();
            ImageMatcher.Picture p = reuse != null && reuse.w == w && reuse.h == h
                    ? reuse : new ImageMatcher.Picture(new int[w * h], w, h);
            IntBuffer px = plane.getBuffer().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
            if (stride == w) {
                px.get(p.argb, 0, w * h);
            } else {
                for (int y = 0; y < h; y++) {
                    px.position(y * stride);
                    px.get(p.argb, y * w, w);
                }
            }
            p.changed();
            s.newest.close();
            s.newest = null;
            return p;
        }
    }

    static Point screenSize(Context c) {
        Point p = new Point();
        c.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(p);
        return p;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("capture", "التعرف على الصور", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "capture")
                .setSmallIcon(R.drawable.ic_image)
                .setContentTitle("التعرف على الصور يعمل")
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(1, n);
        }
        Intent data = intent == null ? null : intent.getParcelableExtra("data");
        if (data == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (projection != null) return START_NOT_STICKY;

        Handler main = new Handler(Looper.getMainLooper());
        projection = getSystemService(MediaProjectionManager.class).getMediaProjection(Activity.RESULT_OK, data);
        projection.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() {
                stopSelf();
            }
        }, main);
        thread = new HandlerThread("frames");
        thread.start();
        frames = new Handler(thread.getLooper());
        Point size = screenSize(this);
        reader = newReader(size);
        display = projection.createVirtualDisplay("screen", size.x, size.y,
                getResources().getConfiguration().densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, main);
        instance = this;
        Runnable next = whenReady;
        whenReady = null;
        if (next != null) main.postDelayed(next, 700); // let the permission dialog disappear first
        return START_NOT_STICKY;
    }

    private ImageReader newReader(Point size) {
        ImageReader r = ImageReader.newInstance(size.x, size.y, PixelFormat.RGBA_8888, 3);
        r.setOnImageAvailableListener(source -> {
            synchronized (lock) {
                if (source != reader) return;
                Image i = source.acquireLatestImage();
                if (i == null) return;
                if (newest != null) newest.close();
                newest = i;
                lock.notifyAll();
            }
        }, frames);
        return r;
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        Point size = screenSize(this);
        if (display == null || (reader.getWidth() == size.x && reader.getHeight() == size.y)) return;
        synchronized (lock) {
            ImageReader old = reader;
            reader = newReader(size);
            display.setSurface(null);
            display.resize(size.x, size.y, c.densityDpi);
            display.setSurface(reader.getSurface());
            if (newest != null) newest.close();
            newest = null;
            old.close();
        }
    }

    @Override
    public void onDestroy() {
        instance = null;
        if (display != null) display.release();
        synchronized (lock) {
            if (newest != null) newest.close();
            newest = null;
            if (reader != null) reader.close();
        }
        if (thread != null) thread.quitSafely();
        if (projection != null) projection.stop();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }
}
