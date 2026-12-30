package com.fastclick.app;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Small window over the current app. The floating buttons hide while it is open. */
abstract class DialogActivity extends Activity {
    LinearLayout page;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        page.setPadding(dp(20), dp(16), dp(20), dp(12));
        page.setFocusableInTouchMode(true); // keeps the keyboard closed until a field is touched
        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        setContentView(scroll);
        int width = Math.min(getResources().getDisplayMetrics().widthPixels - dp(24), dp(420));
        getWindow().setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ClickService.instance != null) ClickService.instance.coveredByDialog(true);
    }

    @Override
    protected void onPause() {
        if (ClickService.instance != null) ClickService.instance.coveredByDialog(false);
        super.onPause();
    }

    int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    TextView text(LinearLayout parent, String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setPadding(0, dp(4), 0, dp(4));
        parent.addView(t);
        return t;
    }

    LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        page.addView(r, new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    /** A labelled number field; its label sits above it. */
    EditText number(LinearLayout parent, String label, String value) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        text(box, label, 14, MainActivity.MUTED);
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setFilters(new InputFilter[] {new InputFilter.LengthFilter(8)});
        e.setSelectAllOnFocus(true);
        e.setText(value);
        e.setContentDescription(label);
        box.addView(e, new LinearLayout.LayoutParams(-1, -2));
        parent.addView(box, new LinearLayout.LayoutParams(0, -2, 1));
        return e;
    }

    Button button(LinearLayout parent, String label, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setOnClickListener(click);
        parent.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        return b;
    }

    static int value(EditText e, int empty) {
        try {
            return Integer.parseInt(e.getText().toString());
        } catch (NumberFormatException x) {
            return empty;
        }
    }
}
