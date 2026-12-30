package com.qaseda.scheduler;

import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** يعرض موقعاً رسمياً للتليجرام داخل التطبيق، مع شريط إرشاد وشاشة واضحة إذا ما انفتح. */
class SiteView extends LinearLayout {
    private static final long OPEN_TIMEOUT_MS = 25_000;

    final WebView site;
    final TextView hint;
    private final String start;
    private final String host;
    private final int openHint;
    private final LinearLayout offline;
    private final Runnable timeout = this::showOffline;
    private boolean opened;
    private boolean failed;
    boolean closed;

    SiteView(MainActivity activity, String start, int openHint, int offlineText, Runnable onCancel) {
        super(activity);
        this.start = start;
        this.openHint = openHint;
        host = Uri.parse(start).getHost();
        setOrientation(VERTICAL);
        setLayoutDirection(LAYOUT_DIRECTION_RTL);
        setClickable(true);
        setBackgroundColor(activity.getColor(R.color.black));

        int pad = Math.round(12 * getResources().getDisplayMetrics().density);
        LinearLayout bar = new LinearLayout(activity);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(pad, pad / 2, pad, pad / 2);
        hint = new TextView(activity);
        hint.setTextColor(0xFFFFFFFF);
        hint.setTextSize(15);
        bar.addView(hint, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        Button cancel = new Button(activity, null, android.R.attr.borderlessButtonStyle);
        cancel.setText(R.string.cancel);
        cancel.setTextColor(activity.getColor(R.color.gold));
        cancel.setOnClickListener(v -> onCancel.run());
        bar.addView(cancel, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        addView(bar);

        site = new BackgroundWebView(activity);
        site.getSettings().setJavaScriptEnabled(true);
        site.getSettings().setDomStorageEnabled(true);
        site.getSettings().setAllowFileAccess(false);
        site.setWebChromeClient(new WebChromeClient());
        site.setWebViewClient(new WebViewClient() {
            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                return BackgroundWebView.onGone(view);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !isOfficial(request.getUrl()); // لا نغادر الموقع الرسمي
            }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                if (failed) return; // صفحة خطأ المتصفح
                opened = true;
                removeCallbacks(timeout);
                hint.setText(SiteView.this.openHint);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request.isForMainFrame()) showOffline();
            }
        });
        addView(site, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));

        offline = new LinearLayout(activity);
        offline.setOrientation(VERTICAL);
        offline.setGravity(Gravity.CENTER);
        offline.setPadding(pad * 2, pad * 2, pad * 2, pad * 2);
        TextView message = new TextView(activity);
        message.setText(offlineText);
        message.setTextColor(0xFFFFFFFF);
        message.setTextSize(17);
        message.setGravity(Gravity.CENTER);
        offline.addView(message);
        Button retry = new Button(activity);
        retry.setText(R.string.retry);
        retry.setOnClickListener(v -> open());
        offline.addView(retry, style(retry, false));
        Button vpn = new Button(activity);
        vpn.setText(R.string.vpn_settings);
        vpn.setOnClickListener(v -> activity.openVpnSettings());
        offline.addView(vpn, style(vpn, true));
        addView(offline, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        open();
    }

    /** زر ذهبي عريض، أو زر نصي إذا كان ثانوياً. */
    private LayoutParams style(Button button, boolean secondary) {
        float density = getResources().getDisplayMetrics().density;
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(16 * density);
        shape.setColor(secondary ? 0 : getContext().getColor(R.color.gold));
        button.setBackground(shape);
        button.setStateListAnimator(null);
        button.setAllCaps(false);
        button.setTextSize(17);
        button.setTextColor(getContext().getColor(secondary ? R.color.gold : R.color.black));
        LayoutParams params = new LayoutParams(LayoutParams.MATCH_PARENT, Math.round(54 * density));
        params.topMargin = Math.round(8 * density);
        return params;
    }

    private boolean isOfficial(Uri url) {
        return "https".equals(url.getScheme()) && host.equals(url.getHost());
    }

    /** الصفحة الحالية انفتحت فعلاً وهي من الموقع الرسمي. */
    final boolean ready() {
        String url = site.getUrl();
        return !closed && opened && !failed && url != null && isOfficial(Uri.parse(url));
    }

    final boolean failed() {
        return failed;
    }

    final void open() {
        failed = false;
        opened = false;
        hint.setText(R.string.site_opening);
        offline.setVisibility(GONE);
        site.setVisibility(VISIBLE);
        site.loadUrl(start);
        removeCallbacks(timeout);
        postDelayed(timeout, OPEN_TIMEOUT_MS);
    }

    private void showOffline() {
        if (closed || failed) return;
        failed = true;
        removeCallbacks(timeout);
        site.stopLoading();
        site.setVisibility(GONE);
        offline.setVisibility(VISIBLE);
        hint.setText("");
    }

    void close() {
        closed = true;
        removeCallbacks(timeout);
        site.destroy();
    }
}
