package com.qaseda.scheduler;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/** يبقي التطبيق شغالاً والشاشة مقفولة، ما دام هناك جدول لم يكتمل. */
public class BackgroundService extends Service {
    static final String EXTRA_TEXT = "text";
    private static final String CHANNEL = "job";
    private static final int ID = 1;
    private static final long TICK_MS = 120_000;
    private static final long LOCK_MS = 5 * TICK_MS; // يتجدد مع كل نبضة

    /** ينبّه الواجهة حتى تضيف رسائل جديدة. */
    static volatile Runnable onTick;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock lock;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            Runnable r = onTick;
            if (r == null) {
                stopSelf(); // الواجهة انغلقت
                return;
            }
            lock.acquire(LOCK_MS);
            r.run();
            handler.postDelayed(this, TICK_MS);
        }
    };

    @Override
    public void onCreate() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL, getString(R.string.job_channel), NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        lock = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "qaseda:job");
        lock.setReferenceCounted(false);
        lock.acquire(LOCK_MS);
        handler.postDelayed(tick, TICK_MS);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String text = intent == null ? null : intent.getStringExtra(EXTRA_TEXT);
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.icon_fg)
                .setContentTitle(getString(R.string.job_title))
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(ID, n);
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(tick);
        if (lock.isHeld()) lock.release();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
