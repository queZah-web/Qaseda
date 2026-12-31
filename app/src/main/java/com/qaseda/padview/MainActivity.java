package com.qaseda.padview;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    private static final String SHIZUKU = "moe.shizuku.privileged.api";

    private record App(String label, String pkg, boolean game) {}

    private TextView status;
    private Button setup;
    private Button restore;
    private ListView list;
    private IScreen screen;
    private boolean binding;

    private final Shizuku.OnBinderReceivedListener onAlive = () -> runOnUiThread(this::refresh);
    private final Shizuku.OnBinderDeadListener onDead = () -> runOnUiThread(() -> {
        screen = null;
        binding = false;
        refresh();
    });
    private final Shizuku.OnRequestPermissionResultListener onPermission =
            (code, result) -> runOnUiThread(this::refresh);

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            screen = IScreen.Stub.asInterface(binder);
            binding = false;
            refresh();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            screen = null;
            binding = false;
            refresh();
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(pad, pad + insets.getSystemWindowInsetTop(), pad,
                    insets.getSystemWindowInsetBottom());
            return insets;
        });

        status = new TextView(this);
        status.setTextSize(18);
        setup = new Button(this);
        restore = new Button(this);
        restore.setText("رجّع الشاشة طبيعية");
        restore.setOnClickListener(v -> call(() -> screen.restore(), () -> status.setText("رجعت الشاشة طبيعية ✅")));

        List<App> apps = apps();
        list = new ListView(this);
        list.setAdapter(new ArrayAdapter<App>(this, android.R.layout.simple_list_item_1, apps) {
            @Override
            public View getView(int i, View old, ViewGroup parent) {
                TextView row = (TextView) super.getView(i, old, parent);
                row.setText((getItem(i).game() ? "🎮  " : "") + getItem(i).label());
                return row;
            }
        });
        list.setOnItemClickListener((parent, v, i, id) -> play(apps.get(i).pkg()));

        root.addView(status);
        root.addView(setup);
        root.addView(restore);
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);

        Shizuku.addBinderReceivedListenerSticky(onAlive);
        Shizuku.addBinderDeadListener(onDead);
        Shizuku.addRequestPermissionResultListener(onPermission);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(onAlive);
        Shizuku.removeBinderDeadListener(onDead);
        Shizuku.removeRequestPermissionResultListener(onPermission);
        super.onDestroy();
    }

    /** Shows either the one next setup step, or the list of games. */
    private void refresh() {
        Intent shizuku = getPackageManager().getLaunchIntentForPackage(SHIZUKU);
        if (!Shizuku.pingBinder()) {
            if (shizuku == null) {
                step("أول شي نزّل Shizuku", "تنزيل Shizuku", () -> open(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://play.google.com/store/apps/details?id=" + SHIZUKU))));
            } else {
                step("شغّل Shizuku وارجع هنا", "فتح Shizuku", () -> open(shizuku));
            }
        } else if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            step("بقت خطوة وحدة: انطي السماح", "سماح", () -> {
                if (Shizuku.shouldShowRequestPermissionRationale() && shizuku != null) open(shizuku);
                else Shizuku.requestPermission(1);
            });
        } else if (screen == null) {
            step("لحظة...", null, null);
            if (!binding) {
                binding = true;
                Shizuku.bindUserService(new Shizuku.UserServiceArgs(
                        new ComponentName(this, ScreenService.class))
                        .daemon(true).processNameSuffix("screen").version(1), connection);
            }
        } else {
            status.setText("اضغط على اللعبة، ومن تطلع منها ترجع الشاشة وحدها");
            setup.setVisibility(View.GONE);
            restore.setVisibility(View.VISIBLE);
            list.setVisibility(View.VISIBLE);
        }
    }

    private void step(String text, String button, Runnable action) {
        status.setText(text);
        setup.setVisibility(button == null ? View.GONE : View.VISIBLE);
        setup.setText(button);
        setup.setOnClickListener(v -> action.run());
        restore.setVisibility(View.GONE);
        list.setVisibility(View.GONE);
    }

    private void play(String pkg) {
        call(() -> screen.start(pkg), () -> open(getPackageManager().getLaunchIntentForPackage(pkg)));
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (RuntimeException e) {
            status.setText("ما انفتح: " + e.getMessage());
        }
    }

    private interface Call {
        String run() throws Exception;
    }

    private void call(Call call, Runnable onSuccess) {
        new Thread(() -> {
            String error;
            try {
                error = call.run();
            } catch (Exception e) {
                error = e.toString();
            }
            String result = error;
            runOnUiThread(() -> {
                if (result == null) onSuccess.run();
                else if (result.contains("SecurityException")) {
                    status.setText("الهاتف منع التغيير. من خيارات المطور فعّل:\n"
                            + "USB debugging (Security settings)\nوبعدها أعد تشغيل Shizuku");
                } else status.setText("صار خطأ: " + result);
            });
        }).start();
    }

    private List<App> apps() {
        PackageManager pm = getPackageManager();
        List<App> apps = new ArrayList<>();
        for (ResolveInfo r : pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            ApplicationInfo a = r.activityInfo.applicationInfo;
            if (a.packageName.equals(getPackageName())) continue;
            boolean game = a.category == ApplicationInfo.CATEGORY_GAME
                    || (a.flags & ApplicationInfo.FLAG_IS_GAME) != 0;
            if (!game && (a.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
            apps.add(new App(r.loadLabel(pm).toString(), a.packageName, game));
        }
        apps.sort(Comparator.comparing((App a) -> !a.game()).thenComparing(App::label));
        return apps;
    }
}
