package com.qaseda.scheduler;

import android.content.Context;
import android.webkit.WebView;

/** WebView لا يبطّئ مؤقتات الصفحة عندما ينتقل التطبيق إلى الخلفية أثناء الجدولة. */
final class BackgroundWebView extends WebView {
    static volatile boolean keepRunning;

    BackgroundWebView(Context context) {
        super(context);
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(keepRunning ? VISIBLE : visibility);
    }
}
