package com.qaseda.aimline;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Owns the overlay windows: the lines, one small window per handle, and the floating menu. */
public class OverlayService extends Service {
    static final String STOP = "com.qaseda.aimline.STOP";
    private static final String CHANNEL = "overlay";
    /**
     * Android 12+ discards touches that pass through another app's overlay when it is more than
     * 80% opaque, which would leave the game underneath unresponsive.
     */
    private static final float PASS_THROUGH_ALPHA = 0.78f;

    final Model model = new Model();
    private final HandleView[] handles = new HandleView[Model.COUNT];
    private WindowManager wm;
    private SharedPreferences prefs;
    private LinesView lines;
    private LinearLayout menu;
    private LinearLayout items;
    private WindowManager.LayoutParams menuParams;
    private TextView lockItem, tableItem, targetItem, bounceItem;
    private int w, h;
    private float dp;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startInForeground();
        if ((intent != null && STOP.equals(intent.getAction())) || !Settings.canDrawOverlays(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (lines == null) showOverlay();
        return START_STICKY;
    }

    private void startInForeground() {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, OverlayService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_app)
                .setContentTitle(getString(R.string.running))
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, getString(R.string.stop), stop).build())
                .build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(1, n);
    }

    private void showOverlay() {
        wm = getSystemService(WindowManager.class);
        prefs = getSharedPreferences("aim", Context.MODE_PRIVATE);
        model.load(prefs);
        dp = getResources().getDisplayMetrics().density;
        measureScreen();

        lines = new LinesView(this, model);
        WindowManager.LayoutParams p = params(w, h, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        p.alpha = PASS_THROUGH_ALPHA;
        wm.addView(lines, p);

        for (int i = 0; i < Model.COUNT; i++) {
            final int kind = i;
            handles[i] = new HandleView(this, i, new HandleView.OnDrag() {
                @Override
                public void drag(float dx, float dy) {
                    model.move(kind, model.x[kind] + dx / w, model.y[kind] + dy / h);
                    wm.updateViewLayout(handles[kind], handleParams(kind));
                    lines.invalidate();
                }

                @Override
                public void done() {
                    model.save(prefs);
                }
            });
            wm.addView(handles[i], handleParams(i));
        }
        buildMenu();
        refresh();
    }

    @SuppressWarnings("deprecation")
    private void measureScreen() {
        if (Build.VERSION.SDK_INT >= 30) {
            w = wm.getMaximumWindowMetrics().getBounds().width();
            h = wm.getMaximumWindowMetrics().getBounds().height();
        } else {
            Point size = new Point();
            wm.getDefaultDisplay().getRealSize(size);
            w = size.x;
            h = size.y;
        }
    }

    /** All windows share the same origin: the physical top-left corner, ignoring bars and cutouts. */
    private WindowManager.LayoutParams params(int width, int height, int extraFlags) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | extraFlags,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= 30) {
            p.setFitInsetsTypes(0);
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        } else if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return p;
    }

    private WindowManager.LayoutParams handleParams(int i) {
        int size = Math.round(40 * dp);
        WindowManager.LayoutParams p = params(size, size, 0);
        p.x = Math.round(model.x[i] * w - size / 2f);
        p.y = Math.round(model.y[i] * h - size / 2f);
        return p;
    }

    private void buildMenu() {
        menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        TextView button = item("🎱", null);
        button.setTextSize(20);
        menu.addView(button);

        items = new LinearLayout(this);
        items.setOrientation(LinearLayout.VERTICAL);
        items.setVisibility(View.GONE);
        menu.addView(items);
        lockItem = add(v -> model.locked = !model.locked);
        tableItem = add(v -> {
            model.table = !model.table || model.locked;
            model.locked = false;
        });
        targetItem = add(v -> model.target = !model.target);
        bounceItem = add(v -> model.bounces = (model.bounces + 1) % (Model.MAX_BOUNCES + 1));
        add(v -> model.ball = Math.min(0.04f, model.ball + 0.001f)).setText(R.string.size_up);
        add(v -> model.ball = Math.max(0.006f, model.ball - 0.001f)).setText(R.string.size_down);
        add(v -> stopSelf()).setText(R.string.close);

        menuParams = params(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, 0);
        menuParams.x = Math.round(8 * dp);
        menuParams.y = Math.round(8 * dp);
        makeDraggable(button);
        wm.addView(menu, menuParams);
    }

    private TextView add(View.OnClickListener action) {
        TextView t = item("", v -> {
            action.onClick(v);
            refresh();
            model.save(prefs);
        });
        items.addView(t);
        return t;
    }

    private TextView item(String text, View.OnClickListener click) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(13);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(Math.round(44 * dp));
        t.setMinHeight(Math.round(36 * dp));
        t.setPadding(Math.round(10 * dp), 0, Math.round(10 * dp), 0);
        t.setOnClickListener(click);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE6101A40);
        bg.setStroke(Math.round(dp), 0xFF3D63D8);
        bg.setCornerRadius(8 * dp);
        t.setBackground(bg);
        return t;
    }

    /** Tap opens or closes the menu; drag moves it. */
    @SuppressLint("ClickableViewAccessibility")
    private void makeDraggable(View button) {
        int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        button.setOnClickListener(v ->
                items.setVisibility(items.getVisibility() == View.GONE ? View.VISIBLE : View.GONE));
        button.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startX, startY;
            private boolean dragging;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = menuParams.x;
                        startY = menuParams.y;
                        dragging = false;
                        break;
                    case MotionEvent.ACTION_MOVE:
                        dragging |= Math.hypot(dx, dy) > slop;
                        if (dragging) placeMenu(startX + Math.round(dx), startY + Math.round(dy));
                        break;
                    case MotionEvent.ACTION_UP:
                        if (!dragging) v.performClick();
                        break;
                    default:
                }
                return true;
            }
        });
    }

    /** Keeps the button itself on screen, so the menu can always be reached. */
    private void placeMenu(int x, int y) {
        int size = Math.round(44 * dp);
        menuParams.x = Math.max(0, Math.min(w - size, x));
        menuParams.y = Math.max(0, Math.min(h - size, y));
        wm.updateViewLayout(menu, menuParams);
    }

    private void refresh() {
        lockItem.setText(model.locked ? R.string.unlock : R.string.lock);
        tableItem.setText(R.string.table);
        tableItem.setAlpha(model.table ? 1f : 0.6f);
        targetItem.setText(R.string.target);
        targetItem.setAlpha(model.target ? 1f : 0.6f);
        bounceItem.setText(getString(R.string.bounces, model.bounces));
        for (int i = 0; i < Model.COUNT; i++) {
            handles[i].setVisibility(model.handleVisible(i) ? View.VISIBLE : View.GONE);
        }
        lines.invalidate();
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (lines == null) return;
        measureScreen();
        WindowManager.LayoutParams p = (WindowManager.LayoutParams) lines.getLayoutParams();
        p.width = w;
        p.height = h;
        wm.updateViewLayout(lines, p);
        for (int i = 0; i < Model.COUNT; i++) wm.updateViewLayout(handles[i], handleParams(i));
        placeMenu(menuParams.x, menuParams.y);
    }

    @Override
    public void onDestroy() {
        if (lines != null) {
            wm.removeView(lines);
            for (HandleView v : handles) wm.removeView(v);
            wm.removeView(menu);
            lines = null;
        }
        super.onDestroy();
    }
}
