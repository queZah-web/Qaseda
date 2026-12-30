package com.qaseda.scheduler;

import android.content.Context;
import android.webkit.WebView;

/** WebView لا يبطّئ مؤقتات الصفحة عندما ينتقل التطبيق إلى الخلفية أثناء الجدولة. */
final class BackgroundWebView extends WebView {
    static volatile boolean keepRunning;

    /** أندرويد أنهى محرك الصفحات لتوفير الذاكرة. بدون معالجة ينغلق التطبيق كله. */
    static boolean onGone(WebView view) {
        if (view.getContext() instanceof MainActivity) ((MainActivity) view.getContext()).restart();
        return true;
    }

    BackgroundWebView(Context context) {
        super(context);
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(keepRunning ? VISIBLE : visibility);
    }
}
