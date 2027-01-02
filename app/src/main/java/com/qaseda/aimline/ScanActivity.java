package com.qaseda.aimline;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;

/** Invisible; only shows Android's own screen-capture consent and passes the answer on. */
public class ScanActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) return;
        MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
        startActivityForResult(Build.VERSION.SDK_INT >= 34
                ? m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                : m.createScreenCaptureIntent(), 1);
    }

    /** Set to open the chosen game once Android has its answer, with lines over it. */
    static final String GAME = "game";

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        Intent game = getIntent().getBooleanExtra(GAME, false) ? MainActivity.game(this) : null;
        boolean lines = game != null;
        if (result == RESULT_OK && data != null) {
            startForegroundService(new Intent(this, OverlayService.class).setAction(OverlayService.CONSENT)
                    .putExtra("code", result).putExtra("data", data).putExtra(OverlayService.LINES, lines));
        } else {
            startForegroundService(new Intent(this, OverlayService.class).setAction(OverlayService.DECLINED)
                    .putExtra(OverlayService.LINES, lines));
        }
        if (game != null) startActivity(game);
        finish();
    }
}
