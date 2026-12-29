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
import java.util.HashMap;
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
    private static final class Stop extends Exception { Stop(String m) { super(m); } }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Store store; private WindowManager wm; private Planner planner;
    private LinearLayout panel, menu; private TextView status; private Button main; private TeachView teach;
    private WindowManager.LayoutParams place; private volatile boolean running; private volatile Rect panelRect = new Rect(); private volatile String lastPkg = "";

    @Override protected void onServiceConnected() { store = new Store(this); wm = getSystemService(WindowManager.class); planner = new Planner(this); buildPanel(); refresh(); }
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
        super.onDestroy();
    }

    /* ---- اللوحة العائمة ---- */
    private final Runnable refresh = this::refresh;
    private void refresh() {
        if (panel == null) return;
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
        String[] n = {"علّم جندياً", "علّم مبنى", "حدد مكان الإنزال"};
        for (int i = 0; i < 3; i++) { TeachView.Mode m = TeachView.Mode.values()[i]; Button b = Ui.button(this, n[i], 0xFF4C7A28); b.setOnClickListener(v -> teach(m)); menu.addView(b); }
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
                Bitmap b = shoot();
                ui.post(() -> { if (teach != null) return; teach = new TeachView(this, b, m, store, this::closeTeach); refresh(); wm.addView(teach, window(-1, -1, WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)); });
            } catch (Exception e) { say(e instanceof Stop ? e.getMessage() : "تعذر تصوير الشاشة"); }
        }).start();
    }
    private void closeTeach() { if (teach != null) { wm.removeView(teach); teach = null; refresh(); } }

    /* ---- العين واليد ---- */
    private long lastShot;
    private Bitmap shoot() throws Exception {
        // أندرويد يسمح بلقطة واحدة في الثانية تقريباً
        long wait = lastShot + 1100 - SystemClock.uptimeMillis(); if (wait > 0) Thread.sleep(wait);
        CompletableFuture<Bitmap> f = new CompletableFuture<>();
        // ننتظر حتى تختفي اللوحة من الشاشة فعلاً كي لا تظهر في اللقطة
        CompletableFuture<Boolean> gone = new CompletableFuture<>();
        ui.post(() -> { if (panel.isShown() && panel.isHardwareAccelerated()) panel.getViewTreeObserver().registerFrameCommitCallback(() -> gone.complete(true)); else gone.complete(true); panel.setAlpha(0); panel.invalidate(); });
        try { gone.get(3, TimeUnit.SECONDS); } catch (java.util.concurrent.TimeoutException e) { /* نصور على أي حال */ }
        Thread.sleep(150);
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
    private void check() throws Stop { if (!running) throw new Stop("توقف الهجوم"); if (!inGame()) throw new Stop("خرجت من اللعبة، فتوقفت"); }
    private void tap(float x, float y) throws Exception {
        check();
        Path p = new Path(); p.moveTo(x, y);
        CompletableFuture<Boolean> f = new CompletableFuture<>();
        boolean ok = dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, 45)).build(), new GestureResultCallback() {
            @Override public void onCompleted(GestureDescription g) { f.complete(true); }
            @Override public void onCancelled(GestureDescription g) { f.complete(false); }
        }, ui);
        // إذا لمس المستخدم الشاشة تُلغى الضغطة؛ نتابع بما بعدها
        if (ok) f.get(10, TimeUnit.SECONDS);
        Thread.sleep(35);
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
    private static final class Troop { Vision.Hit card; float sat; List<float[]> drops = new ArrayList<>(); }

    private void run() throws Exception {
        List<Store.Sample> troopS = store.samples(true), buildS = store.samples(false);
        if (troopS.isEmpty()) throw new Stop("علّمني جنودك أولاً من زر ☰");
        if (buildS.isEmpty()) throw new Stop("علّمني مباني العدو أولاً من زر ☰");
        check(); say("أنظر إلى الشاشة…");
        Bitmap shot = shoot(); int W = shot.getWidth(), H = shot.getHeight();
        float[] corners = store.corners(W, H);
        if (corners == null) throw new Stop("حدد مكان الإنزال أولاً من زر ☰");
        float k = Math.min(W, H) / (float) Vision.SHORT;
        Vision.Img im = Vision.shrink(Store.image(shot), k); Geo geo = new Geo(corners);

        // 1) الجنود في النصف السفلي
        List<Vision.Hit> cards = new ArrayList<>();
        for (Store.Sample s : troopS) { Vision.Img t = Store.load(s); if (t != null) for (Vision.Hit h : Vision.find(im, t, s.type, im.h / 2, im.h, CARD)) if (Vision.hasTroops(im, h, t)) cards.add(h); }
        Map<String, Troop> troops = new LinkedHashMap<>(); JSONObject army = new JSONObject(); float top = H; StringBuilder seen = new StringBuilder();
        for (Vision.Hit h : Vision.strongest(cards)) {
            if (troops.containsKey(h.type) || store.count(h.type) == 0) continue;
            Troop t = new Troop(); t.card = h; t.sat = Vision.saturation(im, h.x, h.y, h.w, h.h); troops.put(h.type, t);
            army.put(h.type, store.count(h.type)); top = Math.min(top, (h.y - h.h / 2) * k); seen.append(seen.length() == 0 ? "" : "، ").append(Store.name(h.type));
        }
        if (troops.isEmpty()) throw new Stop("لم أجد جنودك في الشاشة. افتح شاشة المعركة أو علّمني من جديد");

        // 2) المباني داخل منطقة الإنزال
        List<Vision.Hit> found = new ArrayList<>();
        for (Store.Sample s : buildS) { Vision.Img t = Store.load(s); if (t != null) found.addAll(Vision.find(im, t, s.type, 0, im.h, BUILDING)); }
        JSONArray base = new JSONArray();
        for (Vision.Hit h : Vision.strongest(found)) {
            float[] g = geo.toGrid(h.x * k, h.y * k);
            if (g[0] > 0 && g[1] > 0 && g[0] < Geo.G && g[1] < Geo.G) base.put(new JSONObject().put("t", h.type).put("x", g[0]).put("y", g[1]));
        }
        if (base.length() == 0) throw new Stop("لم أجد مباني العدو. علّمني مباني أكثر");
        check(); say("رأيت: " + seen + "، و" + base.length() + " مبنى. أخطط…");

        // 3) الخطة
        JSONObject plan = planner.plan(new JSONObject().put("seen", base).put("army", army).put("budget", 160).put("maxMs", 8000));
        if (plan.has("error")) throw new Stop("لم أستطع وضع خطة. علّمني مباني أكثر");
        check(); say("أهاجم… (المتوقع " + plan.getInt("percent") + "%)");

        // 4) التنفيذ، مع تجنب شريط الجنود واللوحة العائمة
        ui.post(this::track); Thread.sleep(60);
        final float barTop = top - H * .03f; final int m = Ui.dp(this, 12);
        Geo.Safe safe = (x, y) -> { Rect r = panelRect; return x > 8 && y > 8 && x < W - 8 && y < barTop && !(x > r.left - m && x < r.right + m && y > r.top - m && y < r.bottom + m); };
        JSONArray orders = plan.getJSONArray("orders"); long start = SystemClock.uptimeMillis(); String held = "";
        for (int i = 0; i < orders.length(); i++) {
            JSONObject o = orders.getJSONObject(i); Troop t = troops.get(o.getString("troop")); float[] p = geo.drop(o.getDouble("x"), o.getDouble("y"), safe);
            if (t == null) continue;
            if (p == null) throw new Stop("مكان الإنزال مغطى. حرّك اللوحة أو حدد المكان من جديد");
            long due = start + (long) (o.getDouble("at") * 1000);
            while (SystemClock.uptimeMillis() < due) { check(); Thread.sleep(Math.max(1, Math.min(100, due - SystemClock.uptimeMillis()))); }
            if (!held.equals(o.getString("troop"))) { held = o.getString("troop"); tap(t.card.x * k, t.card.y * k); Thread.sleep(70); }
            tap(p[0], p[1]); t.drops.add(p);
        }

        // 5) من بقي في الشريط ينزل أيضاً: البطاقة الملونة تعني أن فيها جنوداً
        for (int round = 0; round < 3; round++) {
            Vision.Img now = Vision.shrink(Store.image(shoot()), k); check(); boolean left = false;
            for (Troop t : troops.values()) {
                if (t.drops.isEmpty() || Vision.saturation(now, t.card.x, t.card.y, t.card.w, t.card.h) < t.sat * .5f) continue;
                left = true; tap(t.card.x * k, t.card.y * k); Thread.sleep(70);
                for (int i = 0; i < 8; i++) { float[] p = t.drops.get(i % t.drops.size()); tap(p[0], p[1]); }
            }
            if (!left) break;
        }
        say("نزل الجيش كله. المتوقع " + plan.getInt("percent") + "%");
    }
}
