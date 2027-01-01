package com.qaseda.billiards;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import com.qaseda.engine.Bot;
import com.qaseda.engine.Match;
import com.qaseda.engine.Sim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ForkJoinPool;

/** The whole game on one canvas, laid out in {@link TableArt}'s design units. */
final class GameView extends View {
    enum State { MENU, AIM, THINK, BOT_AIM, STRIKE, ROLL, OVER }

    static final int GUIDE_FULL = 0, GUIDE_SHORT = 1, GUIDE_OFF = 2;
    private static final int STAKE = 100;
    private static final float R = (float) Match.R * TableArt.SCALE;
    private static final String[] BOT_NAMES = {"سالم", "نورة", "الصقر"}, BOT_FACES = {"🐻", "🦊", "🦅"};
    private static final String[] LEVELS = {"طبيعي", "محترف Pro", "شبه غش"}, GUIDES = {"الخطوط: كاملة", "الخطوط: قصيرة", "الخطوط: مطفية"};
    private static final int GOLD = 0xFFFFC928, GREEN = 0xFF2FCB5A, RED = 0xFFE8404A, INK = 0xFF141A2E;
    private static final float POWER_TOP = 250, POWER_BOTTOM = 700, WHEEL_TOP = 245, WHEEL_BOTTOM = 705;

    /** A tappable area; rebuilt every frame by whatever draws it. */
    private static final class Button {
        final RectF area;
        final Runnable action;

        Button(RectF area, Runnable action) {
            this.area = area;
            this.action = action;
        }
    }

    private final SharedPreferences prefs;
    private final Sounds sounds;
    private final Random random = new Random();
    /** Leaves cores free for drawing while the computer thinks. */
    private final ForkJoinPool pool = new ForkJoinPool(Math.max(1, Runtime.getRuntime().availableProcessors() - 2));
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final List<Button> buttons = new ArrayList<>();
    private Bitmap table;
    private BallArt balls;
    private float scale = 1, offX, offY;

    State state = State.MENU;
    Match match;
    private int level = Bot.PRO;
    int guide;
    boolean autoPlay;
    private boolean paused, spinOpen, running;
    private int coins, wins, games;
    private long lastFrame;
    /** Counts up whenever a running plan stops being wanted. */
    private int planId;

    /** Aim as set, and as drawn: the drawn one glides after it. */
    private double angle;
    double shownAngle;
    double power;
    private double spinX, spinY;
    private Match.Played guidePlayed;
    private boolean guideStale = true;

    // The bot's turn: glide to its aim, pull back, strike.
    private Bot.Play botPlay;
    private double botFrom;
    private float clock;

    // The shot being replayed.
    private Match.Played shot;
    private int[] trackAt;
    private int eventAt;
    private final double[][] drawn = new double[16][];
    private final float[] sink = new float[16];
    private double strikePower;

    private String message = "";
    private int messageColor;
    private float messageTime;

    private enum Touch { NONE, AIM, WHEEL, POWER, CUE_BALL, SPIN, BUTTON }

    private Touch touch = Touch.NONE;
    private float lastX, lastY;
    private double lastFinger;
    private Button pressed;

    GameView(Context context) {
        super(context);
        prefs = context.getSharedPreferences("game", Context.MODE_PRIVATE);
        coins = prefs.getInt("coins", 1000);
        wins = prefs.getInt("wins", 0);
        games = prefs.getInt("games", 0);
        guide = prefs.getInt("guide", GUIDE_FULL);
        sounds = new Sounds(context);
        sounds.on = prefs.getBoolean("sound", true);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
    }

    // ---- Life cycle -------------------------------------------------------------------------

    void resume() {
        running = true;
        lastFrame = 0;
        postInvalidateOnAnimation();
    }

    void pause() {
        running = false;
        touch = Touch.NONE;
        if (state != State.MENU && state != State.OVER) paused = true;
    }

    void release() {
        planId++;
        pool.shutdownNow();
        sounds.release();
    }

    /** Returns false if there is nothing left to go back from. */
    boolean back() {
        if (state == State.MENU) return false;
        if (spinOpen) spinOpen = false;
        else if (state == State.OVER) toMenu();
        else paused = !paused;
        return true;
    }

    private void save() {
        prefs.edit().putInt("coins", coins).putInt("wins", wins).putInt("games", games)
                .putInt("guide", guide).putBoolean("sound", sounds.on).apply();
    }

    private void toMenu() {
        planId++;
        state = State.MENU;
        paused = false;
    }

    void start(boolean practice, int level) {
        planId++;
        this.level = level;
        match = new Match(practice, practice ? 0 : random.nextInt(2), random);
        paused = spinOpen = autoPlay = false;
        if (balls != null) for (int b = 0; b < 16; b++) balls.reset(b);
        nextTurn();
        say(practice ? "تدريب: دخّل كل الكرات" : match.turn == 0 ? "أنت تفتح اللعب" : BOT_NAMES[level] + " يفتح اللعب", 0xFFFFFFFF);
    }

    private boolean botToMove() {
        return !match.practice && match.turn == 1 || autoPlay;
    }

    private void nextTurn() {
        for (int b = 0; b < 16; b++) {
            drawn[b] = match.pos[b] == null ? null : match.pos[b].clone();
            sink[b] = 0;
        }
        shot = null;
        power = spinX = spinY = 0;
        guideStale = true;
        aimAtSomething();
        if (botToMove()) think();
        else state = State.AIM;
    }

    /** Starts every turn with the cue pointing at a ball that may be hit. */
    private void aimAtSomething() {
        double best = 1e9;
        for (int b = 1; b < 16; b++) {
            if (!match.legal(b) || match.breaking && b != 1) continue;
            double dx = match.pos[b][0] - match.pos[0][0], dy = match.pos[b][1] - match.pos[0][1];
            if (Math.hypot(dx, dy) < best) {
                best = Math.hypot(dx, dy);
                angle = Math.atan2(dy, dx);
            }
        }
        shownAngle = angle;
    }

    private void think() {
        state = State.THINK;
        clock = 0;
        botPlay = null;
        int id = ++planId, skill = !match.practice && match.turn == 1 ? level : Bot.PERFECT;
        Match now = match.copy();
        pool.execute(() -> {
            Bot.Play play;
            try {
                play = Bot.choose(now, skill, new Random());
            } catch (RuntimeException e) {
                // Closing the game cancels work in progress; anything else is a real fault.
                if (pool.isShutdown()) return;
                throw e;
            }
            post(() -> {
                if (id == planId) botPlay = play;
            });
        });
    }

    private void toggleAuto() {
        autoPlay = !autoPlay;
        say(autoPlay ? "🤖 اللعب التلقائي شغّال" : "رجع اللعب إلك", autoPlay ? GREEN : 0xFFFFFFFF);
        if (!match.practice && match.turn == 1) return;
        if (autoPlay && state == State.AIM) {
            power = 0;
            spinOpen = false;
            think();
        } else if (!autoPlay && (state == State.THINK || state == State.BOT_AIM)) {
            planId++;
            power = spinX = spinY = 0;
            guideStale = true;
            state = State.AIM;
        }
    }

    // ---- Time -------------------------------------------------------------------------------

    /** Advances the game by this many seconds. */
    void tick(float dt) {
        messageTime -= dt;
        if (paused || state == State.MENU) return;
        clock += dt;
        switch (state) {
            case AIM:
                shownAngle += turn(angle - shownAngle) * (touch == Touch.POWER ? 1 : 1 - Math.exp(-dt / 0.035));
                break;
            case THINK:
                if (botPlay != null && clock > (autoPlay ? 0.35f : 0.8f)) {
                    if (botPlay.place != null) {
                        match.pos[0] = botPlay.place;
                        drawn[0] = botPlay.place.clone();
                        aimAtSomething();
                    }
                    botFrom = angle;
                    spinX = botPlay.spinX;
                    spinY = botPlay.spinY;
                    state = State.BOT_AIM;
                    clock = 0;
                }
                break;
            case BOT_AIM:
                float turning = autoPlay ? 0.6f : 0.95f, pulling = autoPlay ? 0.4f : 0.6f;
                angle = shownAngle = botFrom + turn(botPlay.angle - botFrom) * smooth(clock / turning);
                power = botPlay.power * smooth((clock - turning) / pulling);
                guideStale = true;
                if (clock > turning + pulling + 0.12f) strike();
                break;
            case STRIKE:
                if (clock > 0.07f) {
                    state = State.ROLL;
                    clock = 0;
                    power = 0;
                    sounds.play(Sounds.CUE, 0.35 + 0.65 * strikePower);
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                }
                break;
            case ROLL:
                roll(dt);
                break;
            default:
        }
    }

    private static double turn(double a) {
        return Math.atan2(Math.sin(a), Math.cos(a));
    }

    private static float smooth(float t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    private void strike() {
        shot = match.simulate(angle, power, spinX, spinY, true);
        trackAt = new int[shot.result.tracks.size()];
        eventAt = 0;
        strikePower = power;
        shownAngle = angle;
        spinOpen = false;
        state = State.STRIKE;
        clock = 0;
    }

    private void roll(float dt) {
        Sim.Result r = shot.result;
        while (eventAt < r.events.size() && r.events.get(eventAt).time <= clock) {
            Sim.Event e = r.events.get(eventAt++);
            if (e.type == Sim.Event.BALL) sounds.play(Sounds.BALL, 0.08 + e.strength * 0.75);
            else if (e.type == Sim.Event.RAIL) sounds.play(Sounds.RAIL, e.strength * 0.5);
            else sounds.play(Sounds.POCKET, 0.55 + 0.3 * e.strength);
        }
        boolean sinking = false;
        for (int i = 0; i < r.tracks.size(); i++) {
            Sim.Track t = r.tracks.get(i);
            int ball = shot.ids[t.ball];
            List<double[]> pts = t.points;
            int at = trackAt[i];
            while (at < pts.size() - 1 && pts.get(at + 1)[2] <= clock) at++;
            trackAt[i] = at;
            double[] a = pts.get(at), b = pts.get(Math.min(at + 1, pts.size() - 1));
            double k = b[2] > a[2] ? Math.max(0, Math.min(1, (clock - a[2]) / (b[2] - a[2]))) : 0;
            double x = a[0] + (b[0] - a[0]) * k, y = a[1] + (b[1] - a[1]) * k;
            if (t.pocketed && at == pts.size() - 1) {
                // Falls into the pocket rather than vanishing at its edge.
                sink[ball] = Math.min(1, sink[ball] + dt / 0.22f);
                sinking |= sink[ball] < 1;
                float[] p = pocket(t.end());
                float s = smooth(sink[ball]);
                x += ((p[0] - TableArt.LEFT) / TableArt.SCALE - x) * s;
                y += ((p[1] - TableArt.TOP) / TableArt.SCALE - y) * s;
            }
            if (balls != null) {
                balls.rotate(ball, (float) ((x - drawn[ball][0]) / Match.R), (float) ((y - drawn[ball][1]) / Match.R));
            }
            drawn[ball][0] = x;
            drawn[ball][1] = y;
        }
        if (clock > r.seconds + 0.15 && !sinking) finishShot();
    }

    private static float[] pocket(double[] at) {
        float x = TableArt.LEFT + (float) at[0] * TableArt.SCALE, y = TableArt.TOP + (float) at[1] * TableArt.SCALE;
        float[] best = null;
        for (float[] p : TableArt.POCKETS) {
            if (best == null || Math.hypot(p[0] - x, p[1] - y) < Math.hypot(best[0] - x, best[1] - y)) best = p;
        }
        return best;
    }

    private void finishShot() {
        int who = match.turn;
        Match.Call call = match.apply(shot);
        boolean me = who == 0;
        String name = me ? "أنت" : BOT_NAMES[level], hand = match.practice ? "" : me ? " — الكرة بيد الخصم" : " — الكرة بيدك";
        switch (call) {
            case SOLIDS:
            case STRIPES:
                say((me ? "كراتك: " : "كرات الخصم: ") + (call == Match.Call.SOLIDS ? "السادة" : "المخططة"), GOLD);
                break;
            case SCRATCH: say("طاحت البيضاء!" + hand, RED); break;
            case NO_HIT: say("خطأ: ما لمست أي كرة" + hand, RED); break;
            case WRONG_BALL: say("خطأ: لمس كرة غلط أولاً" + hand, RED); break;
            case NO_RAIL: say("خطأ: ولا كرة وصلت الحافة" + hand, RED); break;
            case BLACK_BACK: say("السوداء رجعت للطاولة", 0xFFFFFFFF); break;
            case MISSED: if (!match.practice) say(me ? "دور " + BOT_NAMES[level] : "دورك", 0xFFFFFFFF); break;
            default:
        }
        if (match.winner >= 0) {
            state = State.OVER;
            shot = null;
            clock = 0;
            for (int b = 0; b < 16; b++) drawn[b] = match.pos[b] == null ? null : match.pos[b].clone();
            if (!match.practice) {
                games++;
                if (match.winner == 0) wins++;
                coins = Math.max(0, coins + (match.winner == 0 ? STAKE : -STAKE));
                save();
            }
            return;
        }
        nextTurn();
    }

    private void say(String text, int color) {
        message = text;
        messageColor = color;
        messageTime = 2.2f;
    }

    // ---- Touch ------------------------------------------------------------------------------

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = (e.getX() - offX) / scale, y = (e.getY() - offY) / scale;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                down(x, y);
                break;
            case MotionEvent.ACTION_MOVE:
                move(x, y);
                break;
            case MotionEvent.ACTION_UP:
                up(x, y);
                touch = Touch.NONE;
                break;
            case MotionEvent.ACTION_CANCEL:
                if (touch == Touch.POWER) power = 0;
                guideStale = true;
                touch = Touch.NONE;
                break;
            default:
        }
        lastX = x;
        lastY = y;
        return true;
    }

    private void down(float x, float y) {
        touch = Touch.NONE;
        // Later ones are drawn on top.
        for (int i = buttons.size() - 1; i >= 0; i--) {
            if (buttons.get(i).area.contains(x, y)) {
                pressed = buttons.get(i);
                touch = Touch.BUTTON;
                return;
            }
        }
        if (paused || state != State.AIM) return;
        if (spinOpen) {
            if (Math.hypot(x - 936, y - 440) < 215) {
                touch = Touch.SPIN;
                setSpin(x, y);
            } else {
                spinOpen = false;
            }
            return;
        }
        if (x < 270 && y > 200) {
            touch = Touch.POWER;
        } else if (x > 1725 && y > 205) {
            touch = Touch.WHEEL;
        } else if (match.ballInHand && Math.hypot(x - px(drawn[0]), y - py(drawn[0])) < 62) {
            touch = Touch.CUE_BALL;
        } else if (y > 130) {
            touch = Touch.AIM;
            lastFinger = finger(x, y);
        }
    }

    private double finger(float x, float y) {
        return Math.atan2(y - py(drawn[0]), x - px(drawn[0]));
    }

    private void move(float x, float y) {
        switch (touch) {
            case AIM:
                // The cue turns with the finger around the cue ball: far away is slow and precise.
                double now = finger(x, y);
                if (Math.hypot(x - px(drawn[0]), y - py(drawn[0])) > 30) angle += turn(now - lastFinger);
                lastFinger = now;
                break;
            case WHEEL:
                angle += (y - lastY) * 0.0005;
                break;
            case POWER:
                power = Math.max(0, Math.min(1, power + (y - lastY) / 400));
                break;
            case CUE_BALL:
                double tx = (x - TableArt.LEFT) / TableArt.SCALE, ty = (y - TableArt.TOP) / TableArt.SCALE;
                tx = Math.max(Match.R, Math.min((match.breaking ? 0.25 : 1) * Match.WIDTH - (match.breaking ? 0 : Match.R), tx));
                ty = Math.max(Match.R, Math.min(Match.HEIGHT - Match.R, ty));
                if (match.free(tx, ty)) {
                    match.pos[0] = new double[] {tx, ty};
                    drawn[0] = match.pos[0].clone();
                }
                break;
            case SPIN:
                setSpin(x, y);
                break;
            default:
                return;
        }
        guideStale = true;
    }

    private void setSpin(float x, float y) {
        double sx = (x - 936) / 150, sy = (440 - y) / 150, d = Math.hypot(sx, sy);
        if (d < 0.1) sx = sy = 0;
        double k = Math.max(1, d);
        spinX = sx / k;
        spinY = sy / k;
        guideStale = true;
    }

    private void up(float x, float y) {
        if (touch == Touch.BUTTON && pressed != null && pressed.area.contains(x, y)) {
            sounds.play(Sounds.TAP, 0.5);
            pressed.action.run();
        } else if (touch == Touch.POWER) {
            if (power > 0.03) strike();
            else power = 0;
        }
        pressed = null;
    }

    private static float px(double[] p) {
        return TableArt.LEFT + (float) p[0] * TableArt.SCALE;
    }

    private static float py(double[] p) {
        return TableArt.TOP + (float) p[1] * TableArt.SCALE;
    }

    // ---- Drawing ----------------------------------------------------------------------------

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        if (w == 0 || h == 0) return;
        scale = Math.min(w / TableArt.W, h / TableArt.H);
        offX = (w - TableArt.W * scale) / 2;
        offY = (h - TableArt.H * scale) / 2;
        table = TableArt.draw(w, h, scale, offX, offY);
        balls = new BallArt(R * scale);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (table == null) return;
        long now = System.nanoTime();
        if (running) tick(lastFrame == 0 ? 0 : Math.min(0.05f, (now - lastFrame) / 1e9f));
        lastFrame = now;
        buttons.clear();
        c.drawBitmap(table, 0, 0, null);
        c.save();
        c.translate(offX, offY);
        c.scale(scale, scale);
        if (state == State.MENU) {
            drawMenu(c);
        } else {
            drawGame(c);
            if (paused) drawPause(c);
            else if (state == State.OVER) drawOver(c);
        }
        c.restore();
        if (running) postInvalidateOnAnimation();
    }

    private void drawGame(Canvas c) {
        boolean aiming = state == State.AIM || state == State.BOT_AIM;
        if (aiming) drawGuide(c);
        drawBalls(c);
        if (aiming || state == State.STRIKE) drawCue(c);
        drawHud(c);
        drawPower(c);
        drawWheel(c);
        drawMessage(c);
        if (spinOpen) drawSpin(c);
    }

    private void drawBalls(Canvas c) {
        for (int b = 15; b >= 0; b--) {
            if (drawn[b] == null) continue;
            fill(0x50001528);
            float x = px(drawn[b]), y = py(drawn[b]), s = 1 - 0.45f * sink[b];
            if (sink[b] == 0) {
                c.drawCircle(x + 4, y + 7, R * 0.98f, paint);
                c.drawCircle(x + 3, y + 5, R * 0.9f, paint);
            }
            paint.setAlpha(Math.round(255 * (1 - sink[b] * sink[b])));
            ball(c, b, x, y, R * s);
            paint.setAlpha(255);
        }
        if (state == State.AIM && !botToMove()) {
            float pulse = 0.5f + 0.5f * (float) Math.sin(clock * 4);
            if (!match.practice && match.group[0] != Match.OPEN) {
                // Show which balls are ours.
                for (int b = 1; b < 16; b++) {
                    if (match.legal(b)) ring(c, px(drawn[b]), py(drawn[b]), R + 4, 0xFFFFFF | (int) (40 + 60 * pulse) << 24, 2);
                }
            }
            if (match.ballInHand) {
                float x = px(drawn[0]), y = py(drawn[0]);
                ring(c, x, y, R + 9 + 5 * pulse, 0xB0FFFFFF, 3);
                text(c, "✥ حرّك البيضاء", x, y - R - 24, 20, 0xE0FFFFFF, Paint.Align.CENTER);
            }
        }
    }

    private void ball(Canvas c, int b, float x, float y, float r) {
        // Drawn at the exact pixel size on the table, so numbers stay sharp.
        float half = r * balls.size / (2 * R * scale);
        rect.set(x - half, y - half, x + half, y + half);
        c.drawBitmap(balls.get(b), null, rect, paint);
    }

    private void drawGuide(Canvas c) {
        if (guide == GUIDE_OFF && state == State.AIM) return;
        boolean full = guide == GUIDE_FULL && power > 0.02;
        if (guideStale || guidePlayed == null || shownAngle != angle) {
            guidePlayed = match.simulate(shownAngle, full ? power : 0.6, full ? spinX : 0, full ? spinY : 0, false);
            guideStale = shownAngle != angle;
        }
        Sim.Result r = guidePlayed.result;
        if (r.tracks.isEmpty()) return;
        if (full) {
            for (int i = r.tracks.size() - 1; i >= 0; i--) drawTrack(c, r.tracks.get(i));
            return;
        }
        // Without power: the line to the first contact, and short hints of where both balls go.
        List<double[]> cue = r.tracks.get(0).points;
        int hit = cue.size() - 1;
        for (Sim.Track t : r.tracks) {
            if (t.ball != 0 && t.ball == r.firstHit) {
                hit = at(cue, t.points.get(0)[2]);
                hint(c, t.points, 0, 95, BallArt.color(guidePlayed.ids[t.ball]));
                hint(c, cue, hit, 55, 0xFFFFFFFF);
            }
        }
        for (int i = 1; i <= hit; i++) {
            // Stop at the first rail when nothing is hit.
            if (i > 1 && i < hit && bend(cue, i) > 0.2) hit = i;
        }
        line(c, cue, 0, hit, 0xFFFFFFFF, 3);
        float x = px(cue.get(hit)), y = py(cue.get(hit));
        boolean wrong = r.firstHit >= 0 && !match.legal(guidePlayed.ids[r.firstHit]) && !match.breaking;
        ring(c, x, y, R, wrong ? RED : 0xFFFFFFFF, 3);
        if (wrong) {
            paint.setStrokeWidth(3);
            c.drawLine(x - R * 0.6f, y - R * 0.6f, x + R * 0.6f, y + R * 0.6f, paint);
        }
    }

    /** Index of the point nearest in time. */
    private static int at(List<double[]> pts, double time) {
        int best = 0;
        for (int i = 1; i < pts.size(); i++) {
            if (Math.abs(pts.get(i)[2] - time) < Math.abs(pts.get(best)[2] - time)) best = i;
        }
        return best;
    }

    private static double bend(List<double[]> p, int i) {
        double a = Math.atan2(p.get(i)[1] - p.get(i - 1)[1], p.get(i)[0] - p.get(i - 1)[0]);
        double b = Math.atan2(p.get(i + 1)[1] - p.get(i)[1], p.get(i + 1)[0] - p.get(i)[0]);
        return Math.abs(turn(b - a));
    }

    /** A straight stub in the direction a ball leaves in. */
    private void hint(Canvas c, List<double[]> pts, int from, float length, int color) {
        int to = from;
        while (to < pts.size() - 1 && Math.hypot(pts.get(to)[0] - pts.get(from)[0], pts.get(to)[1] - pts.get(from)[1]) < 8) to++;
        float x = px(pts.get(from)), y = py(pts.get(from)), dx = px(pts.get(to)) - x, dy = py(pts.get(to)) - y;
        float d = (float) Math.hypot(dx, dy);
        if (d < 1) return;
        stroke(0x70001020, 6);
        c.drawLine(x, y, x + dx / d * length, y + dy / d * length, paint);
        stroke(color, 3);
        c.drawLine(x, y, x + dx / d * length, y + dy / d * length, paint);
    }

    private void drawTrack(Canvas c, Sim.Track t) {
        int ball = guidePlayed.ids[t.ball], color = ball == 0 ? 0xFFFFFFFF : ball == 8 ? 0xFF3A3D46 : BallArt.color(ball);
        line(c, t.points, 0, t.points.size() - 1, color, 3);
        float x = px(t.end()), y = py(t.end());
        if (t.pocketed) {
            float[] p = pocket(t.end());
            stroke(color, 3);
            c.drawLine(x, y, p[0], p[1], paint);
            ring(c, p[0], p[1], R * 0.75f, color, 4);
            fill(color);
            c.drawCircle(p[0], p[1], R * 0.35f, paint);
            return;
        }
        fill(color & 0x60FFFFFF);
        c.drawCircle(x, y, R, paint);
        ring(c, x, y, R, 0x90001020, 5);
        ring(c, x, y, R, color, 2.5f);
    }

    private void line(Canvas c, List<double[]> pts, int from, int to, int color, float width) {
        path.rewind();
        path.moveTo(px(pts.get(from)), py(pts.get(from)));
        for (int i = from + 1; i <= to; i++) path.lineTo(px(pts.get(i)), py(pts.get(i)));
        stroke(0x70001020, width + 3);
        c.drawPath(path, paint);
        stroke(color, width);
        c.drawPath(path, paint);
    }

    private void drawCue(Canvas c) {
        double pull = state == State.STRIKE ? strikePower * (1 - clock / 0.07) : power;
        float gap = R + 7 + 130 * (float) Math.max(0, pull);
        // Where the tip strikes shows the spin.
        c.save();
        c.translate(px(drawn[0]), py(drawn[0]));
        c.rotate((float) Math.toDegrees(shownAngle) + 180);
        c.translate(0, (float) -spinX * R * 0.5f);
        fill(0x45000000);
        quad(c, gap + 6, 12, 3.5f, gap + 690, 20, 8);
        paint.setColor(0xFF000000);
        paint.setShader(new LinearGradient(0, -8, 0, 8, new int[] {0xFFB87A3C, 0xFFF6D49B, 0xFF9A5E28},
                new float[] {0, 0.38f, 1}, Shader.TileMode.CLAMP));
        quad(c, gap + 12, 0, 3.6f, gap + 430, 0, 6);
        paint.setColor(0xFF000000);
        paint.setShader(new LinearGradient(0, -9, 0, 9, new int[] {0xFF1B1D28, 0xFF5A6280, 0xFF0C0D14},
                new float[] {0, 0.35f, 1}, Shader.TileMode.CLAMP));
        quad(c, gap + 430, 0, 6, gap + 690, 0, 8.5f);
        paint.setShader(null);
        fill(GOLD);
        quad(c, gap + 424, 0, 6.2f, gap + 434, 0, 6.2f);
        quad(c, gap + 560, 0, 7.4f, gap + 566, 0, 7.4f);
        fill(0xFFF4F0E6);
        quad(c, gap + 4, 0, 3.6f, gap + 13, 0, 3.6f);
        fill(0xFF2F7FC4);
        quad(c, gap, 0, 3.3f, gap + 4, 0, 3.6f);
        c.restore();
    }

    private void quad(Canvas c, float x0, float y0, float half0, float x1, float y1, float half1) {
        path.rewind();
        path.moveTo(x0, y0 - half0);
        path.lineTo(x1, y1 - half1);
        path.lineTo(x1, y1 + half1);
        path.lineTo(x0, y0 + half0);
        path.close();
        c.drawPath(path, paint);
    }

    private void drawHud(Canvas c) {
        round(c, 14, 18, 87, 91, 14, 0xFF1B62E0);
        text(c, "≡", 50, 74, 58, 0xFFFFFFFF, Paint.Align.CENTER);
        button(14, 18, 87, 91, () -> paused = true);
        round(c, 101, 18, 250, 91, 14, autoPlay ? GREEN : 0xFF2B3556);
        text(c, "🤖 تلقائي", 175, 64, 26, 0xFFFFFFFF, Paint.Align.CENTER);
        button(101, 18, 250, 91, this::toggleAuto);

        if (match.practice) {
            round(c, 700, 24, 1172, 104, 18, 0xC0101628);
            text(c, "تدريب", 760, 75, 30, GOLD, Paint.Align.LEFT);
            text(c, "دخلت " + match.potted.size() + " من 15", 1130, 75, 30, 0xFFFFFFFF, Paint.Align.RIGHT);
        } else {
            player(c, 0, "أنت", "🐯", 746, 352, 722);
            player(c, 1, BOT_NAMES[level], BOT_FACES[level], 1020, 1148, 1518);
            round(c, 880, 18, 992, 124, 14, 0xC0101628);
            text(c, "💰", 936, 66, 44, 0xFFFFFFFF, Paint.Align.CENTER);
            text(c, String.valueOf(STAKE), 936, 112, 32, 0xFFFFFFFF, Paint.Align.CENTER);
        }
        // Potted balls, newest on top.
        for (int i = 0; i < match.potted.size(); i++) ball(c, match.potted.get(i), 1666, 752 - i * 33.5f, 16.5f);

        // Spin.
        float x = 1783, y = 84;
        fill(0x60000000);
        c.drawCircle(x + 2, y + 5, 54, paint);
        cueFace(c, x, y, 54);
        fill(RED);
        c.drawCircle(x + 38 * (float) spinX, y - 38 * (float) spinY, 9, paint);
        text(c, "سبن", x, 168, 22, 0xFFB9C4E4, Paint.Align.CENTER);
        button(1715, 20, 1850, 180, () -> {
            if (state == State.AIM) spinOpen = !spinOpen;
        });
    }

    private void player(Canvas c, int who, String name, String face, float tile, float left, float right) {
        boolean active = match.turn == who && state != State.OVER;
        float pulse = 0.5f + 0.5f * (float) Math.sin(clock * 5);
        if (active) round(c, tile - 9, 8, tile + 115, 132, 20, GREEN & 0xFFFFFF | (int) (50 + 70 * pulse) << 24);
        round(c, tile, 17, tile + 106, 123, 12, active ? GREEN : 0xFF3A4566);
        round(c, tile + 6, 23, tile + 100, 117, 8, who == 0 ? 0xFF7A35C9 : 0xFFC7363F);
        text(c, face, tile + 53, 95, 68, 0xFFFFFFFF, Paint.Align.CENTER);
        round(c, left, 28, right, 70, 10, 0xC0101628);
        boolean first = who == 0;
        text(c, name, first ? right - 14 : left + 14, 59, 28, 0xFFFFFFFF, first ? Paint.Align.RIGHT : Paint.Align.LEFT);
        int group = match.group[who];
        String kind = group == Match.OPEN ? "" : group == Match.SOLIDS ? "السادة" : "المخططة";
        text(c, state == State.THINK && active ? "يفكر…" : kind, first ? left + 14 : right - 14, 58, 22, GOLD,
                first ? Paint.Align.LEFT : Paint.Align.RIGHT);
        int shown = 0;
        for (int i = 0; i < 7; i++) {
            float x = left + 27 + i * 52.7f;
            fill(0xB0080B16);
            c.drawCircle(x, 104, 20, paint);
            if (group == Match.OPEN) continue;
            int ball = i + (group == Match.SOLIDS ? 1 : 9);
            if (match.pos[ball] != null) {
                ball(c, ball, x, 104, 19);
                shown++;
            }
        }
        // Group cleared: the black is what is left.
        if (group != Match.OPEN && shown == 0) ball(c, 8, left + 27, 104, 19);
    }

    private void drawPower(Canvas c) {
        round(c, 113, 238, 181, 712, 12, 0xFF6C7388);
        round(c, 121, 246, 173, 704, 8, 0xFF161A26);
        float fill = POWER_TOP + (POWER_BOTTOM - POWER_TOP) * (float) power;
        if (power > 0) {
            paint.setColor(0xFF000000);
            paint.setShader(new LinearGradient(0, POWER_TOP, 0, POWER_BOTTOM,
                    new int[] {0xFFFFE04A, 0xFFFF9A1A, 0xFFE62E2E}, null, Shader.TileMode.CLAMP));
            paint.setStyle(Paint.Style.FILL);
            c.drawRoundRect(127, POWER_TOP, 167, fill, 6, 6, paint);
            paint.setShader(null);
        }
        stroke(0x50FFFFFF, 2);
        for (int i = 1; i < 10; i++) {
            float y = POWER_TOP + (POWER_BOTTOM - POWER_TOP) * i / 10;
            c.drawLine(127, y, i == 5 ? 152 : 140, y, paint);
        }
        round(c, 106, fill - 9, 188, fill + 9, 9, 0xFFF2F4FA);
        text(c, power > 0 ? Math.round(power * 100) + "%" : "القوة", 147, 228, 26, 0xFFFFFFFF, Paint.Align.CENTER);
        if (state == State.AIM && power == 0) text(c, "اسحب ↓", 147, 752, 24, 0xA0FFFFFF, Paint.Align.CENTER);
    }

    private void drawWheel(Canvas c) {
        float x = 1783;
        round(c, x - 34, WHEEL_TOP - 7, x + 34, WHEEL_BOTTOM + 7, 12, 0xFF6C7388);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF000000);
        paint.setShader(new LinearGradient(0, WHEEL_TOP, 0, WHEEL_BOTTOM,
                new int[] {0xFF0A0D16, 0xFF3B4666, 0xFF0A0D16}, null, Shader.TileMode.CLAMP));
        c.drawRoundRect(x - 27, WHEEL_TOP, x + 27, WHEEL_BOTTOM, 8, 8, paint);
        paint.setShader(null);
        // Ridges that turn with the aim, squeezed towards the ends like a real wheel.
        double phase = shownAngle / 0.0005 / 230;
        for (int i = 0; i < 30; i++) {
            double a = (i / 30.0 * 2 * Math.PI + phase) % (2 * Math.PI);
            if (Math.cos(a) <= 0) continue;
            float y = (WHEEL_TOP + WHEEL_BOTTOM) / 2 + (float) Math.sin(a) * 224;
            stroke((int) (30 + 170 * Math.cos(a)) << 24 | 0xC8D2F0, 3);
            c.drawLine(x - 20, y, x + 20, y, paint);
        }
        text(c, "دقة", x, 752, 22, 0xFFB9C4E4, Paint.Align.CENTER);
    }

    private void drawMessage(Canvas c) {
        if (messageTime <= 0 || paused) return;
        float show = Math.min(1, Math.min((2.2f - messageTime) / 0.18f, messageTime / 0.35f));
        int alpha = Math.round(255 * Math.max(0, show));
        paint.setTextSize(36);
        float half = paint.measureText(message) / 2 + 44, y = 330 - 14 * (1 - show);
        round(c, 936 - half, y - 48, 936 + half, y + 24, 36, (alpha * 220 / 255) << 24 | INK);
        text(c, message, 936, y, 36, alpha << 24 | messageColor & 0xFFFFFF, Paint.Align.CENTER);
    }

    private void drawSpin(Canvas c) {
        fill(0x99000000);
        c.drawRect(-3000, -3000, 5000, 5000, paint);
        cueFace(c, 936, 440, 190);
        stroke(0x40203050, 2);
        c.drawLine(936, 290, 936, 590, paint);
        c.drawLine(786, 440, 1086, 440, paint);
        c.drawCircle(936, 440, 150, paint);
        c.drawCircle(936, 440, 75, paint);
        float x = 936 + 150 * (float) spinX, y = 440 - 150 * (float) spinY;
        fill(0x50000000);
        c.drawCircle(x + 3, y + 5, 25, paint);
        fill(RED);
        c.drawCircle(x, y, 24, paint);
        text(c, "حدد مكان الضربة، واضغط خارج الكرة للإغلاق", 936, 690, 30, 0xFFFFFFFF, Paint.Align.CENTER);
    }

    private void cueFace(Canvas c, float x, float y, float r) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF000000);
        paint.setShader(new RadialGradient(x - r * 0.3f, y - r * 0.4f, r * 1.5f,
                new int[] {0xFFFFFFFF, 0xFFF1EEE4, 0xFFA8A596}, new float[] {0, 0.5f, 1}, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r, paint);
        paint.setShader(null);
    }

    private void drawMenu(Canvas c) {
        fill(0xB0080B18);
        c.drawRect(-3000, -3000, 5000, 5000, paint);
        text(c, "بلياردو قصيدة", 935, 150, 84, 0xFFFFFFFF, Paint.Align.CENTER);
        if (balls != null) {
            ball(c, 8, 935 - 420, 122, R * 1.9f);
            ball(c, 11, 935 + 420, 122, R * 1.9f);
        }
        text(c, "💰 " + coins + "     🏆 " + wins + " فوز من " + games, 935, 222, 32, GOLD, Paint.Align.CENTER);
        text(c, "العب ضد الكمبيوتر", 935, 300, 34, 0xFFC9D4F4, Paint.Align.CENTER);
        int[] colors = {0xFF1E9E4A, 0xFFE08A12, 0xFFD2323C};
        for (int i = 0; i < 3; i++) {
            int l = i;
            float x = 395 + i * 370;
            round(c, x, 335, x + 340, 535, 24, colors[i]);
            round(c, x, 335, x + 340, 430, 24, 0x22FFFFFF);
            text(c, BOT_FACES[i], x + 170, 425, 76, 0xFFFFFFFF, Paint.Align.CENTER);
            text(c, LEVELS[i], x + 170, 478, 36, 0xFFFFFFFF, Paint.Align.CENTER);
            text(c, BOT_NAMES[i], x + 170, 516, 26, 0xC0FFFFFF, Paint.Align.CENTER);
            button(x, 335, x + 340, 535, () -> start(false, l));
        }
        wide(c, 395, 565, 1475, 655, 0xFF1B62E0, "تدريب وحدي", () -> start(true, Bot.PERFECT));
        options(c, 395, 680);
    }

    /** The guide and sound switches, side by side. */
    private void options(Canvas c, float x, float y) {
        wide(c, x, y, x + 530, y + 80, 0xFF2B3556, GUIDES[guide], () -> {
            guide = (guide + 1) % 3;
            guideStale = true;
            save();
        });
        wide(c, x + 550, y, x + 1080, y + 80, 0xFF2B3556, sounds.on ? "🔊 الصوت شغّال" : "🔇 الصوت مطفي", () -> {
            sounds.on = !sounds.on;
            save();
        });
    }

    private void drawPause(Canvas c) {
        fill(0xB0080B18);
        c.drawRect(-3000, -3000, 5000, 5000, paint);
        buttons.clear();
        text(c, "استراحة", 935, 220, 64, 0xFFFFFFFF, Paint.Align.CENTER);
        wide(c, 395, 275, 1475, 365, 0xFF1E9E4A, "كمّل اللعب", () -> paused = false);
        wide(c, 395, 385, 1475, 475, 0xFF1B62E0, "جولة جديدة", () -> start(match.practice, level));
        options(c, 395, 495);
        wide(c, 395, 595, 1475, 685, 0xFFD2323C, "القائمة الرئيسية", this::toMenu);
    }

    private void drawOver(Canvas c) {
        float in = smooth((clock - 0.3f) / 0.4f);
        if (in <= 0) return;
        buttons.clear();
        fill((int) (170 * in) << 24 | 0x080B18);
        c.drawRect(-3000, -3000, 5000, 5000, paint);
        boolean won = match.winner == 0;
        c.save();
        c.scale(0.8f + 0.2f * in, 0.8f + 0.2f * in, 935, 420);
        text(c, won ? "🏆" : "😅", 935, 300, 130, 0xFFFFFFFF, Paint.Align.CENTER);
        text(c, match.practice ? "خلصت الطاولة!" : won ? "فزت!" : "فاز " + BOT_NAMES[level], 935, 400, 76,
                won ? GOLD : 0xFFFFFFFF, Paint.Align.CENTER);
        if (!match.practice) text(c, (won ? "+" : "−") + STAKE + " 💰", 935, 462, 40, won ? GREEN : RED, Paint.Align.CENTER);
        wide(c, 395, 510, 925, 610, 0xFF1E9E4A, "جولة جديدة", () -> start(match.practice, level));
        wide(c, 945, 510, 1475, 610, 0xFF1B62E0, "القائمة", this::toMenu);
        c.restore();
    }

    private void wide(Canvas c, float l, float t, float r, float b, int color, String label, Runnable action) {
        round(c, l, t, r, b, 20, color);
        round(c, l, t, r, (t + b) / 2, 20, 0x18FFFFFF);
        text(c, label, (l + r) / 2, (t + b) / 2 + 13, 36, 0xFFFFFFFF, Paint.Align.CENTER);
        button(l, t, r, b, action);
    }

    private void button(float l, float t, float r, float b, Runnable action) {
        buttons.add(new Button(new RectF(l, t, r, b), action));
    }

    private void fill(int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
    }

    private void stroke(int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(width);
        paint.setColor(color);
    }

    private void ring(Canvas c, float x, float y, float r, int color, float width) {
        stroke(color, width);
        c.drawCircle(x, y, r, paint);
    }

    private void round(Canvas c, float l, float t, float r, float b, float corner, int color) {
        fill(color);
        c.drawRoundRect(l, t, r, b, corner, corner, paint);
    }

    private void text(Canvas c, String s, float x, float y, float size, int color, Paint.Align align) {
        fill(color);
        paint.setTextSize(size);
        paint.setTextAlign(align);
        c.drawText(s, x, y, paint);
        paint.setColor(0xFFFFFFFF);
    }
}
