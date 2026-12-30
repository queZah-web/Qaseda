package com.qaseda.bot;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import org.json.JSONObject;

/** Keeps the phone awake and the bot alive while the app is in the background. */
public final class BotService extends Service {
    private static final String CHANNEL = "bot";
    private static final int NOTIFICATION = 1;
    private static final String ACTION_STOP = "stop";

    private Engine engine;
    private Settings settings;
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;
    private ConnectivityManager connectivity;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ConnectivityManager.NetworkCallback onNetwork = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network network) { main.post(() -> engine.retryNow()); }
    };

    static void start(Context context) {
        new Settings(context).setShouldRun(true);
        Intent intent = new Intent(context, BotService.class);
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
        else context.startService(intent);
    }

    static void stop(Context context) {
        new Settings(context).setShouldRun(false);
        context.startService(new Intent(context, BotService.class).setAction(ACTION_STOP));
    }

    @Override public void onCreate() {
        super.onCreate();
        engine = Engine.get(this);
        settings = new Settings(this);
        engine.setService(this::onEvent);

        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL, getString(R.string.channel), NotificationManager.IMPORTANCE_LOW);
            channel.setShowBadge(false);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
        wakeLock = ((PowerManager) getSystemService(POWER_SERVICE))
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "qaseda:bot");
        wakeLock.acquire();
        wifiLock = ((WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE))
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "qaseda:bot");
        wifiLock.acquire();
        connectivity = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        connectivity.registerDefaultNetworkCallback(onNetwork);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        // Always required first after startForegroundService().
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION, notification());
        }
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            settings.setShouldRun(false);
            if (engine.status().equals("stopped")) finish();
            else engine.stopBot();
            return START_NOT_STICKY;
        }
        // A null intent means Android restarted us after ending the process.
        if (!settings.shouldRun()) {
            finish();
            return START_NOT_STICKY;
        }
        engine.startBot(settings.engine());
        return START_STICKY;
    }

    private void onEvent(JSONObject event) {
        if (engine.status().equals("stopped")) {
            settings.setShouldRun(false);
            finish();
        } else {
            getSystemService(NotificationManager.class).notify(NOTIFICATION, notification());
        }
    }

    private void finish() {
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private Notification notification() {
        int text;
        switch (engine.status()) {
            case "online": text = R.string.status_online; break;
            case "waiting": text = R.string.status_waiting; break;
            case "signin": text = R.string.status_signin; break;
            default: text = R.string.status_connecting;
        }
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, BotService.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return builder.setSmallIcon(R.drawable.ic_notification)
                .setColor(getColor(R.color.gold))
                .setContentTitle(getString(text))
                .setContentText(settings.engine().optString("host"))
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(null, getString(R.string.stop), stop).build())
                .build();
    }

    @Override public void onDestroy() {
        engine.setService(null);
        connectivity.unregisterNetworkCallback(onNetwork);
        wifiLock.release();
        wakeLock.release();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
