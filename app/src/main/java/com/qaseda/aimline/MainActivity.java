package com.qaseda.aimline;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Chooses a game, checks what Android still has to allow, and opens the game with the tools over it. */
public class MainActivity extends Activity {
    static final String PREFS = "app", GAME = "game";

    private static final class App {
        String name, id;
        boolean game;
        ResolveInfo info;
    }

    private SharedPreferences prefs;
    private TextView overlay, gestures, choose, open, keep;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        Ui ui = new Ui(this);
        LinearLayout box = ui.column();
        box.setPadding(ui.px(20), ui.px(36), ui.px(20), ui.px(28));
        Ui.add(box, ui.text("🎱  " + getString(R.string.app_name), 28, Ui.TEXT, true), 0);

        LinearLayout card = card(ui, box, R.string.step_allow);
        overlay = button(ui, card, v -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, self())));
        gestures = button(ui, card, v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        TextView locked = button(ui, card, v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, self())));
        locked.setText(R.string.restricted);
        locked.setTextSize(12);
        locked.setTextColor(Ui.FAINT);

        card = card(ui, box, R.string.step_game);
        choose = button(ui, card, v -> chooseGame());
        open = ui.button(getString(R.string.open_game), Ui.GREEN, Ui.GREEN_2, v -> openGame());
        open.setTextSize(17);
        open.setMinHeight(ui.px(52));
        Ui.add(card, open, ui.px(8));
        Ui.add(card, ui.row(ui.button(getString(R.string.start), Ui.FIELD, Ui.FIELD, v -> startOverlay()),
                ui.button(getString(R.string.stop), Ui.FIELD, Ui.FIELD, v -> stopService(new Intent(this, OverlayService.class)))), ui.px(8));

        keep = button(ui, card, v -> keepGame());
        keep.setText(R.string.keep_game);
        keep.setVisibility(Build.VERSION.SDK_INT >= 29 ? View.VISIBLE : View.GONE);

        card = card(ui, box, R.string.step_help);
        TextView help = ui.text(getString(R.string.help), 15, Ui.TEXT, false);
        help.setLineSpacing(0, 1.15f);
        Ui.add(card, help, ui.px(4));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF080C17);
        scroll.addView(box);
        setContentView(scroll);
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    private Uri self() {
        return Uri.parse("package:" + getPackageName());
    }

    private static LinearLayout card(Ui ui, LinearLayout box, int title) {
        LinearLayout card = ui.column();
        card.setPadding(ui.px(16), ui.px(12), ui.px(16), ui.px(16));
        card.setBackground(ui.box(0xFF0F1628, 0xFF141D33, 18, Ui.LINE));
        card.addView(ui.text(ui.context.getString(title), 16, Ui.TEXT, true));
        Ui.add(box, card, ui.px(16));
        return card;
    }

    private static TextView button(Ui ui, LinearLayout box, View.OnClickListener action) {
        TextView b = ui.button("", Ui.FIELD, Ui.FIELD, action);
        Ui.add(box, b, ui.px(8));
        return b;
    }

    @Override
    protected void onResume() {
        super.onResume();
        overlay.setText((Settings.canDrawOverlays(this) ? "✅ " : "❌ ") + getString(R.string.allow_overlay));
        gestures.setText((GestureService.instance != null ? "✅ " : "❌ ") + getString(R.string.allow_gestures));
        String name = nameOf(prefs.getString(GAME, null));
        choose.setText(name == null ? getString(R.string.choose_game) : getString(R.string.chosen_game, name));
        open.setEnabled(name != null);
        open.setAlpha(name != null ? 1 : 0.45f);
        keep.setAlpha(name != null ? 1 : 0.45f);
    }

    private String nameOf(String id) {
        if (id == null) return null;
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(id, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return null; // Uninstalled since it was chosen.
        }
    }

    /** Everything with an icon in the launcher, games first. */
    private List<App> apps() {
        PackageManager pm = getPackageManager();
        List<App> out = new ArrayList<>();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo r : pm.queryIntentActivities(launcher, 0)) {
            if (r.activityInfo.packageName.equals(getPackageName())) continue;
            App a = new App();
            a.info = r;
            a.id = r.activityInfo.packageName;
            a.name = r.loadLabel(pm).toString();
            a.game = r.activityInfo.applicationInfo.category == ApplicationInfo.CATEGORY_GAME;
            out.add(a);
        }
        out.sort((a, b) -> a.game != b.game ? a.game ? -1 : 1 : a.name.compareToIgnoreCase(b.name));
        return out;
    }

    private void chooseGame() {
        List<App> apps = apps();
        int size = Math.round(36 * getResources().getDisplayMetrics().density);
        ArrayAdapter<App> adapter = new ArrayAdapter<App>(this, android.R.layout.select_dialog_item, apps) {
            @Override
            public View getView(int i, View old, ViewGroup parent) {
                TextView t = (TextView) super.getView(i, old, parent);
                t.setText(apps.get(i).name);
                Drawable icon = apps.get(i).info.loadIcon(getPackageManager());
                icon.setBounds(0, 0, size, size);
                t.setCompoundDrawablesRelative(icon, null, null, null);
                t.setCompoundDrawablePadding(size / 3);
                return t;
            }
        };
        new AlertDialog.Builder(this).setTitle(R.string.choose_game).setAdapter(adapter, (d, i) -> {
            prefs.edit().putString(GAME, apps.get(i).id).apply();
            onResume();
        }).show();
    }

    /** Saves the chosen game as a file, so that lines can be built into the game itself. */
    private void keepGame() {
        String id = prefs.getString(GAME, null);
        if (nameOf(id) == null || !keep.isEnabled()) return;
        keep.setEnabled(false);
        keep.setText(R.string.keeping_game);
        new Thread(() -> {
            String said;
            try {
                List<File> parts = GameFile.parts(getPackageManager().getApplicationInfo(id, 0));
                long size = 0;
                for (File f : parts) size += f.length();
                GameFile.save(this, parts);
                said = getString(R.string.kept_game, GameFile.NAME, GameFile.madeWith(parts), Math.max(1, size >> 20));
            } catch (PackageManager.NameNotFoundException | IOException | RuntimeException e) {
                said = getString(R.string.not_kept, String.valueOf(e.getMessage()));
            }
            String text = said;
            runOnUiThread(() -> {
                keep.setEnabled(true);
                keep.setText(R.string.keep_game);
                if (!isFinishing()) new AlertDialog.Builder(this).setMessage(text).setPositiveButton(android.R.string.ok, null).show();
            });
        }).start();
    }

    private boolean startOverlay() {
        if (Settings.canDrawOverlays(this)) {
            startForegroundService(new Intent(this, OverlayService.class));
            return true;
        }
        Toast.makeText(this, R.string.need_permission, Toast.LENGTH_LONG).show();
        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, self()));
        return false;
    }

    /** Opens the chosen game, or null if there is none any more. */
    static Intent game(Context c) {
        String id = c.getSharedPreferences(PREFS, MODE_PRIVATE).getString(GAME, null);
        if (id == null) return null;
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo r : c.getPackageManager().queryIntentActivities(launcher, 0)) {
            if (!r.activityInfo.packageName.equals(id)) continue;
            return launcher.setComponent(new ComponentName(id, r.activityInfo.name))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        }
        return null;
    }

    /** The game with its lines: Android's question comes first, so that nothing interrupts the game. */
    private void openGame() {
        Intent game = game(this);
        if (game == null || !startOverlay()) return;
        if (!OverlayService.sharing) {
            startActivity(new Intent(this, ScanActivity.class).putExtra(ScanActivity.GAME, true));
            return;
        }
        startForegroundService(new Intent(this, OverlayService.class).putExtra(OverlayService.LINES, true));
        startActivity(game);
    }
}
