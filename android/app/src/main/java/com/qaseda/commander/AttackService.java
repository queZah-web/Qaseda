package com.qaseda.commander;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/** الخدمة التي ترى الشاشة وتضغط. لا تعمل إلا داخل اللعبة المختارة وبعد أن يضغط المستخدم «هاجم». */
public class AttackService extends AccessibilityService {
    private static final String TAG = "Qaseda";
    private static final float CARD = .68f, BUILDING = .66f;
    /** بُعد الإنزال عن القاعدة: المحسوب أولاً، ثم أقرب، ثم أبعد. */
    private static final float[] REACH = {1, .93f, 1.07f, .87f, 1.14f, .8f};
    private static final float[] SCALES = {1, .85f, .72f, .6f, 1.2f};
    private static final class Stop extends Exception { Stop(String m) { super(m); } }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Store store; private WindowManager wm; private Planner planner; private Ocr ocr;
    private LinearLayout panel, menu; private TextView status; private Button main; private TeachView teach;
    private WindowManager.LayoutParams place; private volatile boolean running; private volatile Rect panelRect = new Rect(); private volatile String lastPkg = "";

    @Override protected void onServiceConnected() { store = new Store(this); wm = getSystemService(WindowManager.class); planner = new Planner(this); ocr = new Ocr(); buildPanel(); refresh(); }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        CharSequence p = e.getPackageName();
        if (p != null && !p.toString().equals(getPackageName())) lastPkg = p.toString();
        ui.removeCallbacks(refresh); ui.postDelayed(refresh, 250);
    }
    @Override public void onInterrupt() { running = false; }
    @Override public void onDestroy() {
        running = false; ui.removeCallbacks(refresh); closeTeach();
        if (panel != null) wm.removeView(panel);
        if (planner != null) planner.close();
        if (ocr != null) ocr.close();
        super.onDestroy();
    }

    /* ---- اللوحة العائمة ---- */
    private final Runnable refresh = this::refresh;
    private void refresh() {
        if (panel == null) return;
        ui.removeCallbacks(refresh); ui.postDelayed(refresh, 1500); // قد يفوتنا حدث النظام، كنافذة تُغلق فوق اللعبة
        boolean in = inGame();
        if (!in) { running = false; if (teach != null) { closeTeach(); return; } }
        panel.setVisibility(in && teach == null ? View.VISIBLE : View.GONE);
    }
    private boolean inGame() {
        String g = store.game(); if (g.isEmpty()) return false;
        for (AccessibilityWindowInfo w : getWindows()) if (w.getType() == AccessibilityWindowInfo.TYPE_APPLICATION && w.isActive()) {
            AccessibilityNodeInfo r = w.getRoot();
            if (r != null && r.getPackageName() != null) return g.contentEquals(r.getPackageName());
        }
        return g.equals(lastPkg);
    }
    private static WindowManager.LayoutParams window(int w, int h, int flags) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | flags, PixelFormat.TRANSLUCENT);
        p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS; p.setFitInsetsTypes(0); p.gravity = Gravity.TOP | Gravity.LEFT;
        return p;
    }
    @SuppressLint("ClickableViewAccessibility")
    private void buildPanel() {
        panel = new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL); panel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        panel.setBackground(Ui.round(this, 0xE615301B, 14)); int d = Ui.dp(this, 5); panel.setPadding(d, d, d, d);
        LinearLayout head = new LinearLayout(this);
        main = Ui.button(this, "هاجم", 0xFFD92D1C); main.setOnClickListener(v -> { if (running) running = false; else attack(); }); head.addView(main);
        Button more = Ui.button(this, "☰", 0xFF4C7A28); more.setContentDescription("التعليم واسحب للتحريك"); head.addView(more);
        panel.addView(head);
        status = Ui.text(this, "", 14, Color.WHITE); status.setMaxWidth(Ui.dp(this, 200)); status.setPadding(d, 0, d, d); status.setVisibility(View.GONE); panel.addView(status);
        menu = new LinearLayout(this); menu.setOrientation(LinearLayout.VERTICAL); menu.setVisibility(View.GONE);
        String[] n = {"تعرّف على الجيش", "علّم مبنى"};
        for (int i = 0; i < n.length; i++) { TeachView.Mode m = TeachView.Mode.values()[i]; Button b = Ui.button(this, n[i], 0xFF4C7A28); b.setOnClickListener(v -> teach(m)); menu.addView(b); }
        panel.addView(menu);
        place = window(-2, -2, 0); place.x = Ui.dp(this, 8); place.y = Ui.dp(this, 90);
        float[] s = new float[4];
        more.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { s[0] = e.getRawX(); s[1] = e.getRawY(); s[2] = place.x; s[3] = place.y; }
            float dx = e.getRawX() - s[0], dy = e.getRawY() - s[1]; boolean moved = Math.hypot(dx, dy) > Ui.dp(this, 10);
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE && moved) { place.x = Math.max(0, (int) (s[2] + dx)); place.y = Math.max(0, (int) (s[3] + dy)); wm.updateViewLayout(panel, place); }
            if (e.getActionMasked() == MotionEvent.ACTION_UP && !moved && !running) menu.setVisibility(menu.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            return true;
        });
        panel.addOnLayoutChangeListener((v, a, b, c, e, f, g, h, i) -> track());
        panel.setVisibility(View.GONE); wm.addView(panel, place);
    }
    private void track() { int[] a = new int[2]; panel.getLocationOnScreen(a); panelRect = new Rect(a[0], a[1], a[0] + panel.getWidth(), a[1] + panel.getHeight()); }
    private void say(String s) { Log.i(TAG, s); ui.post(() -> { status.setText(s); status.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE); }); }

    /* ---- التعليم ---- */
    private void teach(TeachView.Mode m) {
        menu.setVisibility(View.GONE); status.setVisibility(View.GONE);
        new Thread(() -> {
            try {
                List<float[]> found = new ArrayList<>(); Bitmap b;
                if (m == TeachView.Mode.BUILDING) { say("أصغّر الخريطة…"); hands = true; try { zoomOut(getResources().getDisplayMetrics().widthPixels, screenH()); } finally { hands = false; } Thread.sleep(1200); b = shoot(); say(""); }
                else { say("أقرأ الجيش…"); b = shoot(); found = unknown(b); say(found.isEmpty() ? "" : "وجدت " + found.size() + " جديد"); }
                final List<float[]> ask = found;
                ui.post(() -> { if (teach != null) return; status.setVisibility(View.GONE); teach = new TeachView(this, b, m, store, ask, this::closeTeach); refresh(); wm.addView(teach, window(-1, -1, WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)); });
            } catch (Exception e) { Log.e(TAG, "teach", e); say(e instanceof Stop ? e.getMessage() : "تعذر تصوير الشاشة"); }
        }).start();
    }
    private void closeTeach() { if (teach != null) { wm.removeView(teach); teach = null; refresh(); } }

    /* ---- العين واليد ---- */
    private long lastShot;
    /** أندرويد يرفض اللقطة أحياناً (سرعة أو ضغط)، فنعيد المحاولة. */
    private Bitmap shoot() throws Exception {
        for (int i = 0; ; i++) try { return shootOnce(); } catch (Stop e) { if (i == 3) throw e; Thread.sleep(500); }
    }
    private Bitmap shootOnce() throws Exception {
        // أندرويد 11 يسمح بلقطة في الثانية، و12 فما بعد بثلاث
        long wait = lastShot + (android.os.Build.VERSION.SDK_INT >= 31 ? 360 : 1100) - SystemClock.uptimeMillis(); if (wait > 0) Thread.sleep(wait);
        CompletableFuture<Bitmap> f = new CompletableFuture<>();
        // ننتظر حتى تختفي اللوحة من الشاشة فعلاً كي لا تظهر في اللقطة
        CompletableFuture<Boolean> gone = new CompletableFuture<>();
        ui.post(() -> { if (panel.isShown() && panel.isHardwareAccelerated()) panel.getViewTreeObserver().registerFrameCommitCallback(() -> gone.complete(true)); else gone.complete(true); panel.setAlpha(0); panel.invalidate(); });
        try { gone.get(3, TimeUnit.SECONDS); } catch (java.util.concurrent.TimeoutException e) { /* نصور على أي حال */ }
        Thread.sleep(60);
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult r) {
                    Bitmap h = Bitmap.wrapHardwareBuffer(r.getHardwareBuffer(), r.getColorSpace());
                    f.complete(h == null ? null : h.copy(Bitmap.Config.ARGB_8888, false)); r.getHardwareBuffer().close();
                }
                @Override public void onFailure(int code) { f.complete(null); }
            });
            Bitmap b = f.get(15, TimeUnit.SECONDS);
            if (b == null) throw new Stop("لم يسمح الهاتف بتصوير الشاشة");
            return b;
        } finally { lastShot = SystemClock.uptimeMillis(); ui.post(() -> panel.setAlpha(1)); }
    }
    private volatile boolean hands; // حركة طلبها المستخدم من شاشة التعليم
    private void check() throws Stop { if (!running && !hands) throw new Stop("توقف الهجوم"); if (!inGame()) throw new Stop("خرجت من اللعبة، فتوقفت"); }
    private void tap(float x, float y) throws Exception {
        Path p = new Path(); p.moveTo(x, y);
        gesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, 45)).build());
        Thread.sleep(35);
    }
    private static final int DOWN = 30, STEP = 50; // لمسة كل 50 جزءاً من الألف: نحو 20 جندياً في الثانية
    /** لمسات متتابعة في حركة واحدة، فلا ننتظر النظام بعد كل جندي. first: بطاقة تُختار أولاً، أو null. */
    private boolean burst(float[] first, List<float[]> pts) throws Exception {
        boolean ok = true; int max = Math.min(20, GestureDescription.getMaxStrokeCount());
        for (int i = 0; i < pts.size() || first != null; ) {
            GestureDescription.Builder g = new GestureDescription.Builder(); int at = 0, n = 0;
            if (first != null) { g.addStroke(touch(first, 0)); at = 110; n = 1; first = null; }
            for (; i < pts.size() && n < max; i++, n++, at += STEP) g.addStroke(touch(pts.get(i), at));
            ok &= gesture(g.build());
        }
        return ok;
    }
    private static GestureDescription.StrokeDescription touch(float[] p, int at) { Path q = new Path(); q.moveTo(p[0], p[1]); return new GestureDescription.StrokeDescription(q, at, DOWN); }
    /** يعيد هل اكتملت الحركة. لمس المستخدم للشاشة يلغيها. */
    private boolean gesture(GestureDescription g) throws Exception {
        check(); CompletableFuture<Boolean> f = new CompletableFuture<>();
        if (!dispatchGesture(g, new GestureResultCallback() {
            @Override public void onCompleted(GestureDescription d) { f.complete(true); }
            @Override public void onCancelled(GestureDescription d) { f.complete(false); }
        }, ui)) f.complete(false);
        return f.get(15, TimeUnit.SECONDS);
    }
    private int screenH() { android.util.DisplayMetrics m = new android.util.DisplayMetrics(); getDisplay0().getRealMetrics(m); return m.heightPixels; }
    private Display getDisplay0() { return getSystemService(android.hardware.display.DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY); }
    /** إصبعان يقتربان: أبعد تقريب، فتكون المباني بنفس الحجم كل مرة. */
    /** خارج اللوحة العائمة، محسوبة بأكبر حجم قد يصل إليه نصها. */
    private boolean clear(float x, float y) { Rect r = new Rect(panelRect); r.right = Math.max(r.right, r.left + Ui.dp(this, 225)); r.bottom = Math.max(r.bottom, r.top + Ui.dp(this, 170)); r.inset(-Ui.dp(this, 16), -Ui.dp(this, 16)); return !r.contains((int) x, (int) y); }
    private void zoomOut(int w, int h) throws Exception {
        float cy = h * .4f, far = Math.min(w * .36f, h * .6f), near = Ui.dp(this, 32);
        // لوحتنا العائمة تبتلع اللمس، فنختار ارتفاعاً لا تغطي فيه أياً من الإصبعين
        for (float y : new float[]{.4f, .5f, .6f, .3f, .2f, .12f, .68f}) if (clear(w / 2f - far, h * y) && clear(w / 2f + far, h * y)) { cy = h * y; break; }
        for (int i = 0, done = 0; i < 5 && done < 2; i++) {
            Path a = new Path(), b = new Path(); a.moveTo(w / 2f - far, cy); a.lineTo(w / 2f - near, cy); b.moveTo(w / 2f + far, cy); b.lineTo(w / 2f + near, cy);
            boolean ok = gesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(a, 0, 450)).addStroke(new GestureDescription.StrokeDescription(b, 0, 450)).build()); if (ok) done++; Log.i(TAG, "pinch " + ok); Thread.sleep(250);
        }
        Thread.sleep(300);
    }
    /** سحب بلا اندفاع: نثبت الإصبع في النهاية قبل رفعه. */
    private void drag(float x, float y, float dx, float dy) throws Exception {
        Path p = new Path(); p.moveTo(x, y); p.lineTo(x + dx, y + dy);
        GestureDescription.StrokeDescription go = new GestureDescription.StrokeDescription(p, 0, 450, true);
        gesture(new GestureDescription.Builder().addStroke(go).build());
        Path q = new Path(); q.moveTo(x + dx, y + dy);
        gesture(new GestureDescription.Builder().addStroke(go.continueStroke(q, 0, 220, false)).build()); Thread.sleep(250);
    }

    /* ---- الهجوم ---- */
    private void attack() {
        running = true; menu.setVisibility(View.GONE); main.setText("إيقاف");
        new Thread(() -> {
            try { run(); } catch (Stop e) { say(e.getMessage()); }
            catch (Exception e) { Log.e(TAG, "attack", e); say("حدث خطأ غير متوقع: " + e.getClass().getSimpleName()); }
            finally { running = false; ui.post(() -> main.setText("هاجم")); }
        }).start();
    }
    /** بطاقات لها عدد لكنها لا تشبه أي جندي معروف. */
    private List<float[]> unknown(Bitmap shot) throws Exception {
        float k = Math.min(shot.getWidth(), shot.getHeight()) / (float) Vision.SHORT; Vision.Img im = Vision.shrink(Store.image(shot), k);
        List<Vision.Hit> known = cards(im);
        return fresh(known, Cards.fill(ocr.counts(shot), im, k, shot.getHeight()), im, shot.getWidth(), shot.getHeight(), k);
    }
    private static List<float[]> fresh(List<Vision.Hit> known, List<Cards.Count> counts, Vision.Img im, int W, int H, float k) {
        List<float[]> out = new ArrayList<>();
        next:
        for (float[] b : Cards.boxes(counts, W, H, im, k)) {
            for (Vision.Hit h : known) if (Math.abs(h.x * k - (b[0] + b[2]) / 2) < (b[2] - b[0]) * .7f) continue next;
            out.add(b);
        }
        return out;
    }
    private List<Vision.Hit> cards(Vision.Img im) {
        List<Vision.Hit> l = new ArrayList<>();
        for (Store.Sample s : store.samples(true)) { Vision.Img t = Store.load(s); if (t != null) for (Vision.Hit h : Vision.find(im, t, s.type, im.h / 2, im.h, CARD)) if (Vision.hasTroops(im, h, t)) l.add(h); }
        return Vision.strongest(l);
    }

    /* ---- الهجوم ---- */
    private static final class Troop { String type, role; Vision.Hit card; float sat; int n, todo; List<float[]> drops = new ArrayList<>(); }
    private static final int GUESS = 5; // عندما لا يُقرأ العدد: ننزل هذا أولاً ثم الباقي حتى تفرغ البطاقة

    /** حالة هجوم واحد. «العالم» = إحداثيات الشاشة عند أول لقطة؛ off = كم تحركت الخريطة بعدها. */
    private final class Raid {
        int W, H; float k, barTop, offX, offY; Vision.Img last; Bitmap lastShot; Geo geo; float cx, cy;
        final Map<String, Troop> troops = new LinkedHashMap<>(); String held = "";

        void see() throws Exception { lastShot = shoot(); last = Vision.shrink(Store.image(lastShot), k); }
        /** يصور حتى تتوقف الخريطة عن الحركة. */
        void settle() throws Exception {
            see();
            for (int i = 0; i < 5; i++) { Vision.Img was = last; see(); if (Vision.same(was, last, (int) (barTop / k))) return; float[] d = Vision.shift(was, last, (int) (barTop / k)); if (d[2] >= 3 && Math.hypot(d[0], d[1]) < 1.5) return; }
        }
        boolean safe(float x, float y) {
            Rect r = panelRect; int m = Ui.dp(AttackService.this, 12);
            return x > W * .02f && y > H * .02f && x < W * .98f && y < barTop && !(x > r.left - m && x < r.right + m && y > r.top - m && y < r.bottom + m);
        }
        /** يحرك محتوى الخريطة ثم يقيس كم تحركت فعلاً. يعيد هل تحركت. */
        boolean pan(float dx, float dy) throws Exception {
            dx = Math.max(-W * .5f, Math.min(W * .5f, dx)); dy = Math.max(-H * .45f, Math.min(H * .45f, dy));
            float mx = W / 2f - dx / 2, my = barTop / 2 - dy / 2; // حول الوسط، بعيداً عن شريط الجنود
            my = Math.max(H * .05f, Math.min(barTop - 4, my)); float ey = Math.max(H * .05f, Math.min(barTop - 4, my + dy));
            for (float x : new float[]{0, .12f, -.12f, .24f, -.24f, .34f}) { float q = mx + x * W; if (q > W * .04f && q + dx > W * .04f && q < W * .96f && q + dx < W * .96f && clear(q, my)) { mx = q; break; } }
            Vision.Img before = last; drag(mx, my, dx, ey - my); settle();
            int bottom = (int) (barTop / k); float[] d = Vision.shift(before, last, bottom);
            if (Math.hypot(d[0], d[1]) <= 4) { Thread.sleep(1200); settle(); d = Vision.shift(before, last, bottom); } // هاتف بطيء، أو حد الخريطة
            if (d[2] < 2) throw new Stop("تاهت الخريطة أثناء التحريك. أعد المحاولة");
            offX += d[0] * k; offY += d[1] * k;
            Log.i(TAG, "pan " + Math.round(d[0] * k) + "," + Math.round(d[1] * k) + " votes=" + (int) d[2]);
            return Math.hypot(d[0], d[1]) > 4;
        }
        void army() throws Exception {
            List<Cards.Count> counts; try { counts = ocr.counts(lastShot); } catch (Exception e) { Log.w(TAG, "ocr", e); counts = new ArrayList<>(); }
            counts = Cards.fill(counts, last, k, H);
            barTop = H; StringBuilder s = new StringBuilder();
            for (Vision.Hit h : cards(last)) {
                if (troops.containsKey(h.type)) continue;
                Troop t = new Troop(); t.type = t.role = h.type; t.card = h; t.sat = Vision.saturation(last, h.x, h.y, h.w, h.h);
                t.n = Cards.near(counts, h.x * k, h.y * k, h.w * k, h.h * k);
                if (t.n == 0) continue;
                barTop = Math.min(barTop, (h.y - h.h / 2) * k); if (h.type.equals("skip")) continue;
                troops.put(h.type, t); s.append(s.length() == 0 ? "" : ", ").append(Store.name(h.type)).append(t.n < 0 ? " x?" : " x" + t.n);
            }
            // جنود لم يسمّهم أحد: يهاجم بهم على أي حال، ونقدّر دورهم من عددهم
            int no = 0;
            for (float[] b : fresh(cards(last), counts, last, W, H, k)) {
                Troop t = new Troop(); float cx = (b[0] + b[2]) / 2, cy = (b[1] + b[3]) / 2, w = b[2] - b[0], h = b[3] - b[1];
                t.n = Cards.near(counts, cx, cy, w * 1.6f, h * 1.3f); if (t.n == 0) continue;
                t.type = "new" + ++no; t.role = Cards.role(t.n); t.card = new Vision.Hit(t.type, cx / k, cy / k, w / k, h / k, 1); t.sat = Vision.saturation(last, t.card.x, t.card.y, t.card.w, t.card.h);
                troops.put(t.type, t); s.append(s.length() == 0 ? "" : "، ").append("جندي ").append(no).append(t.n < 0 ? " x?" : " x" + t.n);
            }
            for (Cards.Count c : counts) barTop = Math.min(barTop, c.y - c.h);
            barTop -= H * .03f;
            if (troops.isEmpty()) throw new Stop("لم أجد بطاقات الجيش. افتح شاشة المعركة ثم اضغط هاجم");
            say("الجيش: " + s);
        }
        List<Vision.Hit> buildings(float scale) {
            java.util.Set<String> known = new java.util.HashSet<>(); int bottom = (int) (barTop / k); Vision.Img im = last;
            for (Store.Sample s : taught) known.add(s.type);
            // كل نوى الهاتف معاً
            List<Vision.Hit> l = java.util.stream.IntStream.range(0, taught.size()).parallel().boxed().filter(i -> pics.get(i) != null)
                .flatMap(i -> Vision.find(im, scale > 1 ? grow(pics.get(i), scale) : Vision.shrink(pics.get(i), 1 / scale), taught.get(i).type, 0, bottom, BUILDING).stream()).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
            l.addAll(Vision.resources(last, bottom, known)); return Vision.strongest(l);
        }
        final List<Store.Sample> taught = store.samples(false); final List<Vision.Img> pics = new ArrayList<>();
        { for (Store.Sample s : taught) pics.add(Store.load(s)); }
        List<Vision.Hit> hud = new ArrayList<>(), objects = new ArrayList<>();
        /** كشف المباني يحتاج صورة أدق من بقية التعرف. النتيجة بإحداثيات اللقطة المصغرة. */
        List<Vision.Hit> things() { return Vision.objects(Vision.shrink(Store.image(lastShot), k / Vision.FINE), (int) (barTop / k * Vision.FINE), Vision.FINE); }
        List<Vision.Hit> look(float scale) { objects = things(); return Vision.merge(buildings(scale), Vision.without(objects, hud)); }
        void scan(List<Vision.Hit> world, float scale) {
            for (Vision.Hit h : look(scale)) world.add(new Vision.Hit(h.type, h.x - offX / k, h.y - offY / k, h.w, h.h, h.score));
        }
        /** ينقل النقطة إلى مكان ظاهر وآمن، ولو بتحريك الخريطة. يعيد نقطة الشاشة أو null. */
        float[] reach(float[] w) throws Exception {
            for (int i = 0; i < 3; i++) {
                float x = w[0] + offX, y = w[1] + offY;
                if (safe(x, y)) return new float[]{x, y};
                float dx = x < W * .1f ? W * .25f - x : x > W * .9f ? W * .75f - x : 0, dy = y < H * .08f ? H * .22f - y : y > barTop ? barTop * .75f - y : 0;
                if (dx == 0 && dy == 0) dx = W * .3f; // مغطاة باللوحة العائمة
                if (!pan(dx, dy)) break;
            }
            // حد الخريطة: أقرب مكان آمن على نفس الحافة
            float[] p = geo.nearest(w, (x, y) -> safe(x + offX, y + offY)); return p == null ? null : new float[]{p[0] + offX, p[1] + offY};
        }
        /** مثل reach لكن بلا تحريك الخريطة إن وُجد مكان ظاهر قريب: الإنزال السريع أهم من الدقة. */
        float[] quick(float[] w) throws Exception {
            if (safe(w[0] + offX, w[1] + offY)) return new float[]{w[0] + offX, w[1] + offY};
            float[] p = geo.nearest(w, (x, y) -> safe(x + offX, y + offY));
            return p != null && Math.hypot(p[0] - w[0], p[1] - w[1]) < W * .3f ? new float[]{p[0] + offX, p[1] + offY} : reach(w);
        }
        void drop(Troop t, List<float[]> world) throws Exception {
            List<float[]> now = new ArrayList<>(); float ox = offX, oy = offY;
            for (float[] w : world) {
                float[] p = quick(w); if (p == null) continue;
                if (ox != offX || oy != offY) { for (float[] q : now) { q[0] += offX - ox; q[1] += offY - oy; } ox = offX; oy = offY; } // تحركت الخريطة
                now.add(p);
            }
            now.removeIf(q -> !safe(q[0], q[1])); if (now.isEmpty()) return;
            burst(held.equals(t.type) ? null : new float[]{t.card.x * k, t.card.y * k}, now); held = t.type;
        }
        /** جندي من هذا الدور ما زال له نصيب. */
        Troop next(String role) { for (Troop t : troops.values()) if (t.role.equals(role) && t.todo > 0) return t; return null; }
        void select(Troop t) throws Exception { if (!held.equals(t.type)) { tap(t.card.x * k, t.card.y * k); held = t.type; Thread.sleep(80); } }
        /** هل تغير الرقم على البطاقة؟ يُستخدم عندما لا يُقرأ الرقم. */
        boolean changed(Bitmap was, Troop t) {
            int x = Math.max(0, (int) ((t.card.x - t.card.w) * k)), y = Math.max(0, (int) ((t.card.y - t.card.h) * k)), w = Math.min(W - x, (int) (t.card.w * 2 * k)), h = Math.min(H - y, (int) (t.card.h * 2 * k));
            return Vision.changed(Store.image(Bitmap.createBitmap(was, x, y, w, h)), Store.image(Bitmap.createBitmap(lastShot, x, y, w, h)));
        }
        int left(Troop t) throws Exception {
            if (Vision.saturation(last, t.card.x, t.card.y, t.card.w, t.card.h) < t.sat * .5f) return 0;
            try { return Cards.near(ocr.again(lastShot), t.card.x * k, t.card.y * k, t.card.w * k, t.card.h * k); } catch (java.util.concurrent.TimeoutException e) { return -1; }
        }
    }
    private static Vision.Img grow(Vision.Img s, float f) {
        int w = Math.round(s.w * f), h = Math.round(s.h * f); int[] o = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) o[y * w + x] = s.px[Math.min(s.h - 1, (int) (y / f)) * s.w + Math.min(s.w - 1, (int) (x / f))];
        return new Vision.Img(w, h, o);
    }

    private static List<float[]> away(Raid a, List<float[]> l, float by) { List<float[]> o = new ArrayList<>(); for (float[] w : l) o.add(a.geo.outward(w, by)); return o; }
    private void run() throws Exception {
        Raid a = new Raid(); check(); say("أنظر إلى الشاشة…"); ui.post(this::track);
        Bitmap first = shoot(); a.W = first.getWidth(); a.H = first.getHeight(); a.k = Math.min(a.W, a.H) / (float) Vision.SHORT;
        a.lastShot = first; a.last = Vision.shrink(Store.image(first), a.k);
        a.army();

        // 1) أبعد تقريب، ثم نحرك الخريطة فقط إن كانت القاعدة أكبر من الشاشة
        long t0 = SystemClock.uptimeMillis(); zoomOut(a.W, a.H); a.settle();
        List<Vision.Hit> world = new ArrayList<>(); float scale = 1; int most = -1;
        if (!a.taught.isEmpty()) for (float s : SCALES) { int n = a.buildings(s).size(); if (n > most) { most = n; scale = s; } if (n >= 8) break; }
        // حركة واحدة تكشف الأزرار والعدادات: تبقى مكانها والخريطة تتحرك
        List<Vision.Hit> one = a.look(scale), raw = a.objects; float ph = a.H * .25f; boolean moved = a.pan(0, -ph);
        if (!moved) moved = a.pan(0, ph);
        if (moved) { a.hud = Vision.fixed(raw, a.objects = a.things()); one = Vision.without(one, a.hud); }
        world.addAll(one); a.scan(world, scale);
        float mw = a.last.w, mh = a.barTop / a.k; boolean l = false, r = false, up = false;
        for (Vision.Hit h : world) { l |= h.x < mw * .08f; r |= h.x > mw * .92f; up |= h.y < mh * .12f; }
        if (up && a.pan(0, ph * 2)) a.scan(world, scale);
        if (l && a.pan(a.W * .3f, 0)) a.scan(world, scale);
        if (r && a.pan(-a.W * (l ? .6f : .3f), 0)) a.scan(world, scale);
        world = Vision.strongest(world);
        // قلعة واحدة تكفي
        boolean seat = false; for (int i = 0; i < world.size(); i++) { Vision.Hit h = world.get(i); if (h.type.equals("castle")) { if (seat) world.set(i, new Vision.Hit("house", h.x, h.y, h.w, h.h, h.score)); seat = true; } }
        if (world.isEmpty()) throw new Stop("لم أر أي مبنى. تأكد أن قاعدة العدو ظاهرة ثم أعد المحاولة");
        Log.i(TAG, "scan ms=" + (SystemClock.uptimeMillis() - t0) + " hud=" + a.hud.size());

        // 2) منطقة الإنزال من أماكن المباني
        List<float[]> b = new ArrayList<>(); int def = 0, gold = 0, elixir = 0, dark = 0;
        for (Vision.Hit h : world) {
            b.add(new float[]{h.x * a.k, h.y * a.k, h.w * a.k, Store.size(h.type)});
            if (h.type.equals("store")) gold++; else if (h.type.equals("elixir")) elixir++; else if (h.type.equals("dark")) dark++; else if (!h.type.equals("castle") && !h.type.equals("house")) def++;
        }
        a.geo = Geo.around(b); JSONArray base = new JSONArray();
        for (Vision.Hit h : world) { float[] g = a.geo.toGrid(h.x * a.k, h.y * a.k); base.put(new JSONObject().put("t", h.type).put("x", g[0]).put("y", g[1])); }
        check(); say("رأيت " + world.size() + " مبنى" + (def > 0 ? ": دفاع " + def : "") + "، ذهب " + gold + "، إكسير " + elixir + "، دارك " + dark + ". أخطط…");

        JSONObject army = new JSONObject(); for (Troop t : a.troops.values()) { t.todo = t.n < 0 ? GUESS : t.n; army.put(t.role, army.optInt(t.role) + t.todo); }
        JSONObject plan = planner.plan(new JSONObject().put("seen", base).put("army", army).put("budget", 160).put("maxMs", 2500).put("goal", store.loot() ? "loot" : "stars"));
        if (plan.has("error")) throw new Stop("لم أستطع وضع خطة. علّمني مباني أكثر");
        check(); final String hope = def > 0 ? " المتوقع " + plan.getInt("percent") + "%" : ""; say("أهاجم…" + hope); Thread.sleep(100); ui.post(this::track); Thread.sleep(50);

        // 3) دفعات متتابعة. بعد أول دفعة نظرة واحدة: إن لم ينقص العدد فالمكان ممنوع، فنعيدها أقرب أو أبعد
        JSONArray orders = plan.getJSONArray("orders"); float out = 1; long start = SystemClock.uptimeMillis(); boolean first1 = true;
        for (int i = 0; i < orders.length(); ) {
            JSONObject o = orders.getJSONObject(i); long due = start + (long) (o.getDouble("at") * 1000);
            while (SystemClock.uptimeMillis() < due) { check(); Thread.sleep(Math.max(1, Math.min(100, due - SystemClock.uptimeMillis()))); }
            // كل ما حان وقته أو يحين خلال ثانية ينزل الآن، مجموعاً حسب البطاقة
            Map<Troop, List<float[]>> wave = new LinkedHashMap<>();
            for (; i < orders.length() && orders.getJSONObject(i).getDouble("at") <= o.getDouble("at") + 1; i++) {
                JSONObject q = orders.getJSONObject(i); Troop t = a.next(q.getString("troop")); if (t == null) continue;
                float[] w = a.geo.toScreen(q.getDouble("x"), q.getDouble("y")); t.todo--; t.drops.add(w); wave.computeIfAbsent(t, x -> new ArrayList<>()).add(w);
            }
            for (Map.Entry<Troop, List<float[]>> e : wave.entrySet()) a.drop(e.getKey(), away(a, e.getValue(), out));
            if (first1 && !wave.isEmpty()) {
                first1 = false; Troop t = wave.keySet().iterator().next();
                for (int n = 1; n <= REACH.length && t.n > 0; n++) {
                    // البطاقة المختارة تتغير ألوانها فلا يُقرأ رقمها، فنختار غيرها أولاً
                    Troop other = null; for (Troop x : a.troops.values()) if (x != t) other = x; if (other == null) break;
                    a.held = ""; a.select(other); Thread.sleep(150); a.see(); int now = a.left(t); Log.i(TAG, "landed? " + out + " " + t.n + "->" + now);
                    if (now != t.n) break; // نقص، أو لم يُقرأ فنكمل بلا تأخير
                    if (n == REACH.length) { out = 1; break; }
                    out = REACH[n]; a.drop(t, away(a, wave.get(t), out));
                }
                start = SystemClock.uptimeMillis() - (i < orders.length() ? (long) (orders.getJSONObject(i).getDouble("at") * 1000) : 0);
            }
        }
        Log.i(TAG, "dropped " + orders.length() + " ms=" + (SystemClock.uptimeMillis() - start));

        // 4) من بقي في الشريط ينزل أيضاً، وببعد مختلف في كل جولة
        int rest = 0;
        for (int round = 0; round < 6; round++) {
            a.see(); check(); rest = 0;
            for (Troop t : a.troops.values()) {
                int n = a.left(t); if (n == 0 || t.drops.isEmpty()) continue;
                rest += Math.max(1, n); a.held = "";
                List<float[]> more = new ArrayList<>(); for (int i = 0; i < (n < 0 ? 8 : Math.min(n, 60)); i++) more.add(a.geo.outward(t.drops.get(i % t.drops.size()), out * REACH[round]));
                a.drop(t, more);
            }
            if (rest == 0) break;
        }
        say(rest == 0 ? "نزل الجيش كله." + hope : "انتهى الهجوم، وربما بقي بعض الجنود في الشريط");
    }
}
