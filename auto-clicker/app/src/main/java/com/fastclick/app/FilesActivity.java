package com.fastclick.app;

import android.os.Bundle;

/** Floating window with the saved click files. */
public class FilesActivity extends DialogActivity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        title("الضغطات");
        FilesView files = new FilesView(this, this::finish);
        files.refresh();
        page.addView(files, Ui.wide(ui.dp(12)));
        page.addView(ui.quiet("إغلاق", v -> finish()), Ui.wide(ui.dp(12)));
    }
}
