package com.qaseda.testgame;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebView;

public class GameActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        WebView w = new WebView(this); w.getSettings().setJavaScriptEnabled(true);
        w.setWebChromeClient(new WebChromeClient() { @Override public boolean onConsoleMessage(ConsoleMessage m) { Log.i("TestGame", m.message()); return true; } });
        setContentView(w); w.loadUrl("file:///android_asset/game.html");
    }
}
