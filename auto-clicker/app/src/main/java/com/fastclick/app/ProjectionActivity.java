package com.fastclick.app;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

/** Invisible activity that shows Android's screen capture permission dialog. */
public class ProjectionActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // The panel must not cover the dialog's buttons.
        if (ClickService.instance != null) ClickService.instance.covered(true);
        if (state != null) return;
        MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
        // Matching needs the entire screen, so don't offer sharing a single app.
        Intent ask = Build.VERSION.SDK_INT >= 34
                ? m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                : m.createScreenCaptureIntent();
        startActivityForResult(ask, 1);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result == RESULT_OK && data != null) {
            startForegroundService(new Intent(this, CaptureService.class).putExtra("data", data));
        } else {
            CaptureService.whenReady = null;
            Toast.makeText(this, "بدون إذن عرض الشاشة لا يمكن التعرف على الصور", Toast.LENGTH_LONG).show();
        }
        finish();
    }

    @Override
    protected void onDestroy() {
        if (ClickService.instance != null) ClickService.instance.covered(false);
        super.onDestroy();
    }
}
