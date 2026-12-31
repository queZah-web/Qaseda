package com.fastclick.app;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.util.List;

/** The app's own screens: speed, click files, images and a short guide. */
public class MainActivity extends Activity {
    private static final int[] ICONS =
            {R.drawable.ic_dial, R.drawable.ic_files, R.drawable.ic_image, R.drawable.ic_guide};
    private static final String[] NAMES = {"الرئيسية", "الخطة", "التعرّف", "الدليل"};

    private Ui ui;
    private Prefs prefs;
    private FrameLayout root;
    private LinearLayout dock;
    private final ScrollView[] screens = new ScrollView[4];
    private int tab;

    private TextView state, detail, enable, locked, start, hide;
    private DialView dial;
    private PlansView plans;
    private PlanHead head;
    private PlanView plan;
    private LinearLayout images, numbers;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ui = new Ui(this);
        prefs = new Prefs(this);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        if (Build.VERSION.SDK_INT >= 29) getWindow().setNavigationBarContrastEnforced(false);
        root = new FrameLayout(this);
        root.setBackground(new Surface(Ui.OBSIDIAN, 0, 1, 0, 0));
        home();
        clicks();
        pictures();
        guide();
        buildDock();
        root.setOnApplyWindowInsetsListener((v, i) -> {
            int bottom = i.getSystemWindowInsetBottom();
            boolean typing = bottom > ui.dp(160);
            for (ScrollView s : screens) {
                s.setPadding(i.getSystemWindowInsetLeft(), i.getSystemWindowInsetTop(), i.getSystemWindowInsetRight(),
                        bottom + (typing ? 0 : ui.dp(96)));
            }
            FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) dock.getLayoutParams();
            p.bottomMargin = bottom + ui.dp(16);
            dock.setLayoutParams(p);
            dock.setVisibility(typing ? View.GONE : View.VISIBLE);
            return i;
        });
        setContentView(root);
        select(saved == null ? 0 : saved.getInt("tab"), false);
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putInt("tab", tab);
    }

    // ---- Screens ----

    private LinearLayout screen(int i, String title) {
        LinearLayout page = ui.column();
        page.setPadding(ui.dp(24), ui.dp(32), ui.dp(24), ui.dp(24));
        page.setFocusableInTouchMode(true);
        TextView t = ui.text(title, 40, Ui.LIGHT, Ui.ALABASTER);
        t.setIncludeFontPadding(false);
        page.addView(ui.label("كليك سريع"));
        page.addView(t, Ui.wide(ui.dp(4)));
        ScrollView s = new ScrollView(this);
        s.setVerticalScrollBarEnabled(false);
        s.setClipToPadding(false);
        s.setOverScrollMode(View.OVER_SCROLL_NEVER);
        // A readable measure on tablets and in landscape.
        int width = Math.min(getResources().getDisplayMetrics().widthPixels, ui.dp(560));
        s.addView(page, new FrameLayout.LayoutParams(width, -2, Gravity.CENTER_HORIZONTAL));
        root.addView(s);
        screens[i] = s;
        if (i == 0) state = t;
        return page;
    }

    private void home() {
        LinearLayout p = screen(0, "");
        detail = ui.text("", 15, Ui.REGULAR, Ui.PEWTER);
        p.addView(detail, Ui.wide(ui.dp(8)));
        dial = new DialView(ui, prefs.interval(), prefs::interval);
        LinearLayout.LayoutParams d = new LinearLayout.LayoutParams(-1, -2);
        d.gravity = Gravity.CENTER_HORIZONTAL;
        d.topMargin = ui.dp(32);
        d.bottomMargin = ui.dp(24);
        p.addView(dial, d);
        enable = ui.primary("تفعيل الخدمة", v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        p.addView(enable, Ui.wide(ui.dp(8)));
        locked = ui.quiet("الخيار مقفل؟ افتح معلومات التطبيق", v -> startActivity(new Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));
        p.addView(locked, Ui.wide(ui.dp(4)));
        start = ui.primary("ابدأ", v -> {
            if (ClickService.instance != null) ClickService.instance.showPanel(true);
            moveTaskToBack(true); // back to the user's app, where the panel is waiting
        });
        p.addView(start, Ui.wide(ui.dp(8)));
        hide = ui.quiet("إخفاء اللوحة العائمة", v -> {
            if (ClickService.instance != null) ClickService.instance.showPanel(false);
            refresh();
        });
        p.addView(ui.quiet("إعدادات اللوحة العائمة", v -> startActivity(new Intent(this, PanelActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))), Ui.wide(ui.dp(4)));
        p.addView(hide, Ui.wide(0));
    }

    private void clicks() {
        LinearLayout p = screen(1, NAMES[1]);
        head = new PlanHead(this);
        p.addView(head, Ui.wide(ui.dp(24)));
        plan = new PlanView(this);
        p.addView(plan, Ui.wide(ui.dp(8)));
        p.addView(ui.label("خططي"), Ui.wide(ui.dp(32)));
        plans = new PlansView(this, () -> {
            showPlan();
            screens[1].smoothScrollTo(0, 0);
        }, () -> {
            moveTaskToBack(true);
            if (ClickService.instance != null) ClickService.instance.startSoon();
        });
        p.addView(plans, Ui.wide(ui.dp(4)));
    }

    private void showPlan() {
        plans.refresh();
        head.refresh();
        plan.refresh();
        refresh();
    }

    private void pictures() {
        LinearLayout p = screen(2, NAMES[2]);
        p.addView(ui.label("الأرقام"), Ui.wide(ui.dp(32)));
        TextView which = ui.secondary(prefs.anyNumber() ? "أي رقم" : "كل الأرقام", null);
        which.setOnClickListener(v -> {
            prefs.anyNumber(!prefs.anyNumber());
            which.setText(prefs.anyNumber() ? "أي رقم" : "كل الأرقام");
        });
        ui.row(p, "متى يبدأ العمل", "عندما يصل للحد الأدنى", which, ui.dp(128));
        p.addView(ui.divider());
        ui.number(p, "مهلة القراءة", "مللي ثانية قبل اعتبار الأرقام غير موجودة", "" + prefs.readTime(),
                v -> prefs.readTime(Math.min(v, Step.MAX_INTERVAL)));
        numbers = ui.column();
        p.addView(numbers, Ui.wide(ui.dp(12)));
        p.addView(ui.label("الصور"), Ui.wide(ui.dp(32)));
        ui.slider(p, "دقة التطابق", "الأعلى أدق، والأقل يتسامح مع الاختلاف", 38, prefs.similarity() - 60,
                v -> prefs.similarity(v + 60), v -> (v + 60) + "%");
        ui.slider(p, "الوقت المثالي", "لطريقة «أي صورة»: يضغط بعد أن تكتمل الصورة وتثبت", 20, Math.min(20, prefs.steady() / 50),
                v -> prefs.steady(v * 50), v -> v == 0 ? "متوقف" : v * 50 + " مللي ثانية");
        ui.slider(p, "إعادة الضغط", "الانتظار قبل الضغط على نفس المكان", 99, prefs.imageWait() / 50 - 1,
                v -> prefs.imageWait((v + 1) * 50), v -> (v + 1) * 50 + " مللي ثانية");
        p.addView(ui.label("صور طريقة «أي صورة»"), Ui.wide(ui.dp(32)));
        images = ui.column();
        p.addView(images, Ui.wide(ui.dp(12)));
    }

    private void guide() {
        LinearLayout p = screen(3, NAMES[3]);
        String[][] parts = {
                {"أضف خطوات", "اضغط «إضافة» في اللوحة العائمة واختر: زر، أو صورة، أو رقم، أو Loading. تعمل الخطوات بالترتيب الذي أضفتها به."},
                {"زر", "المس كل مكان تريد ضغطه، ثم «تم». اسحب الدائرة لنقلها، واضغط عليها لتغيير سرعتها وعدد ضغطاتها والانتظار بعدها."},
                {"صورة", "ارسم مربعاً حول الصورة. عندما يصل إليها الدور ينتظر حتى تظهر وتكتمل وتثبت، ثم يضغط عليها. اضغط على الخطوة لتغيير «الوقت المثالي»."},
                {"شاشة Loading", "اختر «شاشة Loading»، وعندما تظهر اضغط «التقط»، وارسم مربعاً حول جزء ثابت فيها. كلما ظهرت يتوقف الضغط، وعندما تنتهي يكمل من مكانه."},
                {"رقم", "ارسم مربعاً حول الرقم واكتب الحد الأدنى، ثم أضف «زر بحث» وضعه على زر التالي. يبحث حتى تكفي الأرقام، ثم ينتقل للخطوة التالية."},
                {"جيش", "افتح أرض المعركة، واختر «جيش»، وارسم مربعاً حول سطر الجيوش كله، ثم مربعاً حول الأرض. يجرب الأماكن حتى ينقص العدد، ثم ينزل الجيش هناك حتى ينتهي وينتقل للجيش التالي."},
                {"ترتيب وحفظ", "من «الخطة» اسحب الخطوة من الخطوط الثلاثة لتغيير ترتيبها، وتحدد عدد الدورات. كل تغيير يُحفظ وحده."},
                {"خططي", "اضغط «خططي» في اللوحة: زر التشغيل يبدأ أي خطة فوراً، والضغط على اسمها يفتحها، و«خطة جديدة» تبدأ من الصفر."},
                {"ترتيب اللوحة", "اسحبها للأعلى أو الأسفل فتصير أفقية، وإلى اليمين أو اليسار فتصير عمودية. من «إعدادات» تغيّر شفافيتها وحجمها وشكلها."},
                {"إيقاف فوري", "زر «إيقاف» في اللوحة، أو زر خفض الصوت."}};
        for (int i = 0; i < parts.length; i++) {
            LinearLayout r = new LinearLayout(this);
            r.addView(ui.text(String.valueOf(i + 1), 28, Ui.LIGHT, 0xFF55575C),
                    new LinearLayout.LayoutParams(ui.dp(48), -2));
            LinearLayout words = ui.column();
            words.addView(ui.text(parts[i][0], 16, Ui.MEDIUM, Ui.ALABASTER));
            TextView body = ui.text(parts[i][1], 14, Ui.REGULAR, Ui.PEWTER);
            body.setLineSpacing(ui.dp(3), 1);
            words.addView(body, Ui.wide(ui.dp(4)));
            r.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            p.addView(r, Ui.wide(ui.dp(i == 0 ? 32 : 24)));
        }
    }

    // ---- Navigation ----

    private void buildDock() {
        // Content dissolves into the canvas before it reaches the dock.
        View fade = new View(this);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[] {Ui.OBSIDIAN, 0xD907080A, 0x0007080A}));
        root.addView(fade, new FrameLayout.LayoutParams(-1, ui.dp(140), Gravity.BOTTOM));
        dock = new LinearLayout(this);
        dock.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        dock.setBackground(ui.surface(Ui.GLASS, 32));
        dock.setPadding(ui.dp(8), 0, ui.dp(8), 0);
        for (int i = 0; i < ICONS.length; i++) {
            int n = i;
            FrameLayout cell = new FrameLayout(this);
            ImageView icon = new ImageView(this);
            icon.setImageResource(ICONS[i]);
            cell.addView(icon, new FrameLayout.LayoutParams(ui.dp(24), ui.dp(24), Gravity.CENTER));
            View dot = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(Ui.CHAMPAGNE);
            dot.setBackground(g);
            FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(ui.dp(4), ui.dp(4),
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            p.bottomMargin = ui.dp(9);
            cell.addView(dot, p);
            cell.setContentDescription(NAMES[i]);
            cell.setOnClickListener(v -> {
                if (tab == n) return;
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                select(n, true);
            });
            Ui.detent(cell);
            dock.addView(cell, new LinearLayout.LayoutParams(ui.dp(64), ui.dp(60)));
        }
        root.addView(dock, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
    }

    private void select(int n, boolean animate) {
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(root.getWindowToken(), 0);
        tab = n;
        for (int i = 0; i < screens.length; i++) {
            screens[i].setVisibility(i == n ? View.VISIBLE : View.GONE);
            FrameLayout cell = (FrameLayout) dock.getChildAt(i);
            cell.setSelected(i == n);
            ((ImageView) cell.getChildAt(0)).setColorFilter(i == n ? Ui.ALABASTER : 0xFF6E7075);
            cell.getChildAt(1).animate().alpha(i == n ? 1 : 0).setDuration(animate ? 260 : 0);
        }
        if (animate) reveal(screens[n]);
    }

    /** Comes into focus like a lens. */
    private void reveal(View v) {
        ValueAnimator a = ValueAnimator.ofFloat(0, 1);
        a.setDuration(320);
        a.setInterpolator(Ui.SETTLE);
        a.addUpdateListener(x -> {
            float t = (float) x.getAnimatedValue();
            v.setAlpha(t);
            if (Build.VERSION.SDK_INT >= 31) {
                float blur = (1 - t) * ui.dp(10);
                v.setRenderEffect(blur < 0.5f ? null
                        : RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP));
            }
        });
        a.start();
    }

    // ---- State ----

    @Override
    protected void onResume() {
        super.onResume();
        ClickService.onConnected = this::uncover;
        uncover();
        showPlan();
        if (StepActivity.makeWay) {
            StepActivity.makeWay = false;
            moveTaskToBack(true);
        }
    }

    /** Keeps the floating panel from covering this screen. */
    private void uncover() {
        if (ClickService.instance != null) ClickService.instance.covered(true);
        refresh();
    }

    @Override
    protected void onPause() {
        ClickService.onConnected = null;
        head.store();
        if (ClickService.instance != null) ClickService.instance.covered(false);
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) refresh();
    }

    private void refresh() {
        boolean on = ClickService.instance != null, shown = prefs.panelVisible();
        int steps = prefs.steps().size();
        state.setText(on ? "جاهز" : "غير مفعّل");
        detail.setText(!on ? "فعّل «كليك سريع» من إعدادات إمكانية الوصول ليعمل فوق التطبيقات."
                : steps == 0 ? "اضغط «ابدأ» لتظهر اللوحة العائمة فوق تطبيقاتك."
                : (prefs.profile().isEmpty() ? "" : prefs.profile() + " · ")
                        + PlansView.describe(steps, prefs.rounds()));
        enable.setVisibility(on ? View.GONE : View.VISIBLE);
        locked.setVisibility(on || Build.VERSION.SDK_INT < 33 ? View.GONE : View.VISIBLE);
        start.setVisibility(on ? View.VISIBLE : View.GONE);
        hide.setVisibility(on && shown ? View.VISIBLE : View.GONE);
        dial.interval(prefs.interval());
        showNumbers();
        showImages();
    }

    private void showNumbers() {
        numbers.removeAllViews();
        List<Rule> all = prefs.rules();
        if (all.isEmpty()) {
            numbers.addView(ui.text("لا توجد أرقام بعد. اضغط «إضافة» في اللوحة العائمة ثم «رقم».",
                    14, Ui.REGULAR, Ui.PEWTER));
        }
        for (int i = 0; i < all.size(); i++) {
            int n = i;
            if (i > 0) numbers.addView(ui.divider());
            ui.row(numbers, "الرقم " + (i + 1), Numbers.show(all.get(i).min) + " فأكثر",
                    ui.secondary("تعديل", v -> startActivity(new Intent(this, NumberActivity.class)
                            .putExtra(NumberActivity.INDEX, n))), -2);
        }
    }

    private void showImages() {
        images.removeAllViews();
        List<File> all = Templates.files(this, Templates.IMAGES);
        if (all.isEmpty()) {
            images.addView(ui.text("هذه الصور لطريقة «أي صورة»: تُضغط فور ظهورها بلا ترتيب. اخترها من شاشة الخطة.",
                    14, Ui.REGULAR, Ui.PEWTER));
        }
        for (int i = 0; i < all.size(); i++) {
            File f = all.get(i);
            if (i > 0) images.addView(ui.divider());
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, ui.dp(12), 0, ui.dp(12));
            ImageView v = new ImageView(this);
            v.setImageBitmap(BitmapFactory.decodeFile(f.getPath()));
            v.setScaleType(ImageView.ScaleType.FIT_CENTER);
            v.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8));
            v.setBackground(ui.surface(Ui.WELL, 12));
            v.setContentDescription("صورة " + (i + 1));
            r.addView(v, new LinearLayout.LayoutParams(ui.dp(112), ui.dp(64)));
            TextView t = ui.text("صورة " + (i + 1), 15, Ui.REGULAR, Ui.ALABASTER);
            t.setPadding(ui.dp(16), 0, ui.dp(16), 0);
            r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            TextView delete = ui.quiet("حذف", null);
            delete.setOnClickListener(x -> ui.confirmOnButton(delete, "تأكيد؟", () -> {
                f.delete();
                showImages();
            }));
            r.addView(delete);
            images.addView(r);
        }
    }
}
