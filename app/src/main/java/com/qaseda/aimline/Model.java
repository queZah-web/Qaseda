package com.qaseda.aimline;

import com.qaseda.engine.Planner;
import com.qaseda.engine.Sim;
import android.content.SharedPreferences;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Everything the user has set. Points are fractions of the screen, so they survive resizing. */
final class Model {
    static final int CUE = 0, AIM = 1, TOP_LEFT = 2, BOTTOM_RIGHT = 3, FIRST_BALL = 4;
    static final double[][] PULL = {null, null};
    static final int MAX_BALLS = 15, POWER_ZERO = FIRST_BALL + MAX_BALLS,
            POWER_FULL = POWER_ZERO + 1, SPIN_CENTER = POWER_ZERO + 2, SPIN_EDGE = POWER_ZERO + 3,
            SPIN_OPEN = POWER_ZERO + 4, SPIN_CLOSE = POWER_ZERO + 5, COUNT = SPIN_CLOSE + 1;
    private static final int[] PALETTE = {
            0xFFFFD83D, 0xFF4D8DFF, 0xFFFF4D5E, 0xFFB267FF, 0xFFFF9333, 0xFF3DDC84, 0xFFFF6BD6};

    final float[] x = new float[COUNT];
    final float[] y = new float[COUNT];
    final int[] color = new int[COUNT];
    int balls = 1;
    /** Ball radius as a fraction of the table's width. */
    float ball = 0.017f;
    float power = 0.5f;
    /** Full-power speed in table widths per second; tuned by the user to match the game. */
    float maxSpeed = 3.2f;
    float spinX, spinY;
    /** The rest of the game's physics as learned, see {@link Planner.Scene}. */
    float curve = 1, rail = 1, along = 1, bounce = 1, side = 1;
    /** Where the user showed the places of our balls and the other player's: left, top, right, bottom; null if not shown. */
    float[] ours, theirs;
    /** What each way of breaking has brought, see {@link Breaks}. */
    String breaks = "";
    /** How a finger turns this game's cue, see {@link Steering}. */
    String steering = "";
    /** Which ball, numbered as in {@link Sim}, is the black one; 0 if unknown. */
    int black;
    boolean table = true;
    boolean pad = true;
    boolean locked = false;
    /** Whether the marks on the game's power and spin controls are being placed. */
    boolean marks = false;
    /** Whether live lines show every ball's way and not only the three that matter for aiming. */
    boolean everyBall;
    /** Whether balls and pockets are as in {@link Sim#BALL}, or as big as they look on the screen. */
    boolean given = true;
    /** How thick lines are drawn, 1 being usual. */
    float thick = 1;
    int spinMode = AutoPlayer.SPIN_OFF;
    /** The game's spin strength as learned by the auto player. */
    float spinScale = 1;
    boolean neverBlack = true;
    /** Whether the table and the power control were placed from a picture of the two-player game. */
    boolean fitted;
    /** Whether the user has shown where everything is; then nothing is moved automatically. */
    boolean taught;
    /** Whether the power marks are known to shoot, from having done so. */
    boolean proven;
    /** How this game looks, once the user has marked its balls; kept in a file of its own. */
    volatile Taught looks;
    /** Whether this game shoots by pulling back from the cue ball instead. */
    boolean pull;
    /** Which balls are striped, as seen over many pictures; started anew with each run of auto play. */
    private Kinds kinds = new Kinds();

    void forgetKinds() {
        kinds = new Kinds();
    }
    int level = AutoPlayer.PERFECT;
    int speed = 2;
    /** Which balls the auto player takes for its own. */
    int mine = AutoPlayer.MINE_AUTO;

    Model() {
        set(CUE, 0.55f, 0.51f);
        set(AIM, 0.61f, 0.40f);
        set(TOP_LEFT, 0.166f, 0.234f);
        set(BOTTOM_RIGHT, 0.873f, 0.845f);
        Arrays.fill(color, 0xFFFF6BD6);
        color[CUE] = 0xFFFFFFFF;
        color[AIM] = 0xFF41D9FF;
        set(POWER_ZERO, 0.063f, 0.25f);
        set(POWER_FULL, 0.063f, 0.57f);
        set(SPIN_CENTER, 0.5f, 0.45f);
        set(SPIN_EDGE, 0.58f, 0.45f);
        set(SPIN_OPEN, 0.94f, 0.2f);
        set(SPIN_CLOSE, 0.3f, 0.93f);
        color[SPIN_CENTER] = color[SPIN_EDGE] = 0xFFFF4D5E;
        color[SPIN_OPEN] = color[SPIN_CLOSE] = 0xFFFFFFFF;
        color[POWER_ZERO] = 0xFF3DDC84;
        color[POWER_FULL] = 0xFFB537FF;
        for (int i = 0; i < MAX_BALLS; i++) {
            set(FIRST_BALL + i, 0.68f + 0.035f * (i % 5), 0.35f + 0.12f * (i / 5));
            color[FIRST_BALL + i] = PALETTE[i % PALETTE.length];
        }
    }

    private void set(int i, float nx, float ny) {
        x[i] = nx;
        y[i] = ny;
    }

    void load(SharedPreferences p) {
        for (int i = 0; i < COUNT; i++) {
            set(i, p.getFloat("x" + i, x[i]), p.getFloat("y" + i, y[i]));
            color[i] = p.getInt("c" + i, color[i]);
        }
        balls = p.getInt("balls", balls);
        ball = p.getFloat("ball", ball);
        power = p.getFloat("power", power);
        maxSpeed = p.getFloat("maxSpeed", maxSpeed);
        curve = p.getFloat("curve", curve);
        rail = p.getFloat("rail", rail);
        along = p.getFloat("along", along);
        side = p.getFloat("side", side);
        everyBall = p.getBoolean("everyBall", everyBall);
        given = p.getBoolean("given", given);
        thick = p.getFloat("thick", thick);
        bounce = p.getFloat("bounce", bounce);
        breaks = p.getString("breaks", breaks);
        steering = p.getString("steering", steering);
        ours = box(p.getString("ours", null));
        theirs = box(p.getString("theirs", null));
        spinX = p.getFloat("spinX", spinX);
        spinY = p.getFloat("spinY", spinY);
        table = p.getBoolean("table", table);
        pad = p.getBoolean("pad", pad);
        level = p.getInt("level", level);
        speed = p.getInt("speed", speed);
        if (!p.getBoolean("fast", false)) {
            // Settings from before playing fast meant playing well: start from the best once.
            level = AutoPlayer.PERFECT;
            speed = 2;
        }
        spinMode = p.getInt("spinMode", spinMode);
        spinScale = p.getFloat("spinScale", spinScale);
        neverBlack = p.getBoolean("neverBlack", neverBlack);
        fitted = p.getBoolean("fitted", fitted);
        taught = p.getBoolean("taught", taught);
        proven = p.getBoolean("proven", proven);
        mine = p.getInt("mine", mine);
        pull = p.getBoolean("pull", pull);
    }

    void save(SharedPreferences p) {
        SharedPreferences.Editor e = p.edit();
        for (int i = 0; i < COUNT; i++) {
            e.putFloat("x" + i, x[i]).putFloat("y" + i, y[i]).putInt("c" + i, color[i]);
        }
        e.putInt("balls", balls).putFloat("ball", ball).putFloat("power", power)
                .putFloat("maxSpeed", maxSpeed).putFloat("spinX", spinX).putFloat("spinY", spinY)
                .putFloat("curve", curve).putFloat("rail", rail).putFloat("along", along).putFloat("side", side).putBoolean("everyBall", everyBall).putBoolean("given", given).putFloat("thick", thick).putFloat("bounce", bounce)
                .putString("breaks", breaks).putString("steering", steering).putString("ours", text(ours)).putString("theirs", text(theirs)).putBoolean("table", table).putBoolean("pad", pad)
                .putInt("level", level).putInt("speed", speed)
                .putInt("spinMode", spinMode).putFloat("spinScale", spinScale)
                .putBoolean("neverBlack", neverBlack).putBoolean("fitted", fitted).putBoolean("taught", taught)
                .putInt("mine", mine).putBoolean("fast", true).putBoolean("proven", proven).putBoolean("pull", pull).apply();
    }

    private static String text(float[] box) {
        return box == null ? null : box[0] + " " + box[1] + " " + box[2] + " " + box[3];
    }

    private static float[] box(String text) {
        if (text == null) return null;
        String[] p = text.split(" ");
        return new float[] {Float.parseFloat(p[0]), Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3])};
    }

    /** The balls in a player's row, or null if it is not known where that is. */
    List<Detector.Ball> row(int[] px, int w, int h, Layout l, boolean mine) {
        float[] box = mine ? ours : theirs;
        if (box != null) return Badges.read(px, w, h, box[0] * w, box[1] * h, box[2] * w, box[3] * h, mine ? kinds.ours : kinds.theirs);
        // Shown by hand for one player only: the other's is then not where it usually is either.
        if (ours != null || l.turn == Layout.UNKNOWN) return null;
        double[] at = l.row(mine);
        return Badges.read(px, w, h, at[0], at[1], at[2], at[3], mine ? kinds.ours : kinds.theirs);
    }

    void move(int i, float nx, float ny) {
        set(i, Math.max(0, Math.min(1, nx)), Math.max(0, Math.min(1, ny)));
    }

    /** Keeps the spin inside the ball's face. */
    void spin(float sx, float sy) {
        float k = Math.max(1, (float) Math.hypot(sx, sy));
        spinX = sx / k;
        spinY = sy / k;
    }

    boolean handleVisible(int i) {
        if (locked) return false;
        if (i == POWER_ZERO || i == POWER_FULL) return marks;
        if (i == SPIN_CENTER || i == SPIN_EDGE) return marks && spinMode != AutoPlayer.SPIN_OFF;
        if (i == SPIN_OPEN || i == SPIN_CLOSE) return marks && spinMode == AutoPlayer.SPIN_POPUP;
        if (i >= FIRST_BALL + balls) return false;
        return i != TOP_LEFT && i != BOTTOM_RIGHT || table;
    }

    float left() {
        return Math.min(x[TOP_LEFT], x[BOTTOM_RIGHT]);
    }

    float right() {
        return Math.max(x[TOP_LEFT], x[BOTTOM_RIGHT]);
    }

    float top() {
        return Math.min(y[TOP_LEFT], y[BOTTOM_RIGHT]);
    }

    float bottom() {
        return Math.max(y[TOP_LEFT], y[BOTTOM_RIGHT]);
    }

    float radius(int w) {
        return ball * (right() - left()) * w;
    }

    /** Whether the table stands upright on a screen of this size. All thinking is done as if it lay flat. */
    boolean upright(int w, int h) {
        return (bottom() - top()) * h > (right() - left()) * w;
    }

    /** The ball's radius whichever way the table lies. */
    float radius(int w, int h) {
        return upright(w, h) ? ball * (bottom() - top()) * h : radius(w);
    }

    /** The radius balls touch each other and the cushions with, which need not be what they are drawn with. */
    double touch(int w, int h) {
        return given ? Sim.BALL * (upright(w, h) ? (bottom() - top()) * h : (right() - left()) * w) : radius(w, h);
    }

    /** Exchanges x and y. */
    static double[] flip(double[] p) {
        return new double[] {p[1], p[0]};
    }

    /** Index into x, y and color for a ball numbered as in {@link Sim}. */
    static int slot(int simBall) {
        return simBall == 0 ? CUE : FIRST_BALL + simBall - 1;
    }

    /** Takes over everything that is kept in the settings. */
    void copy(Model m) {
        for (int i = 0; i < COUNT; i++) {
            set(i, m.x[i], m.y[i]);
            color[i] = m.color[i];
        }
        balls = m.balls;
        ball = m.ball;
        power = m.power;
        maxSpeed = m.maxSpeed;
        curve = m.curve;
        rail = m.rail;
        along = m.along;
        side = m.side;
        everyBall = m.everyBall;
        given = m.given;
        thick = m.thick;
        bounce = m.bounce;
        breaks = m.breaks;
        steering = m.steering;
        ours = m.ours;
        theirs = m.theirs;
        spinX = m.spinX;
        spinY = m.spinY;
        table = m.table;
        pad = m.pad;
        level = m.level;
        speed = m.speed;
        spinMode = m.spinMode;
        spinScale = m.spinScale;
        neverBlack = m.neverBlack;
        fitted = m.fitted;
        taught = m.taught;
        proven = m.proven;
        mine = m.mine;
        pull = m.pull;
        looks = m.looks;
    }

    /** Moves this model part of the way to another. Returns true once it has arrived. */
    boolean ease(Model to, float k) {
        float far = 0;
        for (int i = 0; i < COUNT; i++) {
            far = Math.max(far, Math.max(Math.abs(to.x[i] - x[i]), Math.abs(to.y[i] - y[i])));
        }
        far = Math.max(far, Math.abs(to.power - power) * 0.2f);
        far = Math.max(far, Math.max(Math.abs(to.spinX - spinX), Math.abs(to.spinY - spinY)) * 0.1f);
        boolean done = far < 0.0002f;
        if (done) k = 1;
        for (int i = 0; i < COUNT; i++) set(i, mix(x[i], to.x[i], k), mix(y[i], to.y[i], k));
        power = mix(power, to.power, k);
        spinX = mix(spinX, to.spinX, k);
        spinY = mix(spinY, to.spinY, k);
        System.arraycopy(to.color, 0, color, 0, COUNT);
        balls = to.balls;
        ball = to.ball;
        black = to.black;
        maxSpeed = to.maxSpeed;
        curve = to.curve;
        rail = to.rail;
        along = to.along;
        side = to.side;
        given = to.given;
        thick = to.thick;
        spinScale = to.spinScale;
        bounce = to.bounce;
        table = to.table;
        locked = to.locked;
        return done;
    }

    /** Takes over what changes from one picture to the next, and nothing else. */
    void follow(Model m) {
        for (int i = 0; i < COUNT; i++) {
            if (i != CUE && i != AIM && (i < FIRST_BALL || i >= FIRST_BALL + MAX_BALLS)) continue;
            set(i, m.x[i], m.y[i]);
            color[i] = m.color[i];
        }
        balls = m.balls;
        ball = m.ball;
        black = m.black;
        power = m.power;
        spinX = m.spinX;
        spinY = m.spinY;
    }

    /** Points the cue this way. */
    void aim(double angle, int w, int h) {
        move(AIM, x[CUE] + (float) Math.cos(angle) * 0.15f * h / w, y[CUE] + (float) Math.sin(angle) * 0.15f);
    }

    /** Whether cue, aim and balls lie exactly alike in both. */
    boolean looksLike(Model m) {
        if (balls != m.balls || x[AIM] != m.x[AIM] || y[AIM] != m.y[AIM]) return false;
        for (int i = 0; i <= balls; i++) if (x[slot(i)] != m.x[slot(i)] || y[slot(i)] != m.y[slot(i)]) return false;
        return true;
    }

    private static float mix(float a, float b, float k) {
        return k == 1 ? b : a + (b - a) * k;
    }

    /** Captures the inputs now; the returned work can run on any thread. */
    java.util.function.Supplier<List<Sim.Track>> shot(int w, int h) {
        double[][] at = new double[balls + 1][];
        for (int i = 0; i <= balls; i++) at[i] = new double[] {x[slot(i)] * w, y[slot(i)] * h};
        double dx = (x[AIM] - x[CUE]) * w, dy = (y[AIM] - y[CUE]) * h;
        double l = left() * w, t = top() * h, r = right() * w, b = bottom() * h;
        double radius = touch(w, h), speed = game().speed(power), sx = spinX * spinScale, sy = spinY * spinScale;
        Sim.Physics physics = game().physics;
        if (speed <= 0) return Collections::emptyList;
        if (upright(w, h)) {
            double[][] flat = new double[at.length][];
            for (int i = 0; i < at.length; i++) flat[i] = flip(at[i]);
            return () -> {
                // Seen in a mirror, side spin goes the other way.
                List<Sim.Track> tracks = Sim.play(t, l, b, r, radius, flat, dy, dx, speed, -sx, sy, false, physics).tracks;
                for (Sim.Track track : tracks) track.points.replaceAll(Model::flip);
                return tracks;
            };
        }
        return () -> Sim.play(l, t, r, b, radius, at, dx, dy, speed, sx, sy, false, physics).tracks;
    }

    /**
     * Places the cloth corners, and the marks on the controls, from a picture of the two-player game.
     * Done again only if the table has moved, so marks the user corrected stay.
     */
    void fit(Layout l, int w, int h) {
        if (taught || l == null || l.turn == Layout.UNKNOWN) return;
        float nl = (float) l.left / w, nt = (float) l.top / h, nr = (float) l.right / w, nb = (float) l.bottom / h;
        float far = Math.max(Math.max(Math.abs(nl - left()), Math.abs(nr - right())),
                Math.max(Math.abs(nt - top()), Math.abs(nb - bottom())));
        if (fitted && far < 0.01f) return;
        set(TOP_LEFT, nl, nt);
        set(BOTTOM_RIGHT, nr, nb);
        move(POWER_ZERO, (float) l.x(147) / w, (float) l.y(270) / h);
        move(POWER_FULL, (float) l.x(147) / w, (float) l.y(685) / h);
        move(SPIN_OPEN, (float) l.x(1783) / w, (float) l.y(60) / h);
        ball = 0.018f;
        fitted = true;
    }

    /**
     * Gets ready to play from a picture: puts the corners on the cloth, and lists places where the
     * power control may be, likeliest first, each as {start, full}, or PULL for pulling back from the
     * cue ball. Empty if there is no table.
     */
    List<double[][]> prepare(int[] px, int w, int h) {
        List<double[][]> power = new java.util.ArrayList<>();
        Layout l = Layout.find(px, w, h);
        if (l == null && !taught && !proven) return power;
        if (known(w, h)) {
            // Shown by the user, so nothing else is touched.
            power.add(pull ? PULL : new double[][] {{x[POWER_ZERO] * w, y[POWER_ZERO] * h}, {x[POWER_FULL] * w, y[POWER_FULL] * h}});
            return power;
        }
        fit(l, w, h);
        // Corners placed by hand are still put exactly on the edge, unless the table seen is another one.
        if (l != null && (!taught || Math.abs(l.left / w - left()) + Math.abs(l.right / w - right())
                + Math.abs(l.top / h - top()) + Math.abs(l.bottom / h - bottom()) < 0.15)) suggestCloth(l, w, h);
        if (taught || fitted || proven) {
            power.add(new double[][] {{x[POWER_ZERO] * w, y[POWER_ZERO] * h}, {x[POWER_FULL] * w, y[POWER_FULL] * h}});
        }
        if (pull) power.add(0, PULL);
        // Upright bars beside the table, then lying ones above and below it.
        List<double[]> bars = PowerBar.find(px, w, h, left() * w, right() * w);
        for (double[] b : bars) {
            double inset = 0.03 * (b[2] - b[1]);
            power.add(new double[][] {{b[0], b[1] + inset}, {b[0], b[2] - inset}});
        }
        List<double[]> lying = PowerBar.find(Layout.turned(px, w, h), h, w, top() * h, bottom() * h);
        for (double[] b : lying) {
            double inset = 0.03 * (b[2] - b[1]);
            power.add(new double[][] {{b[1] + inset, b[0]}, {b[2] - inset, b[0]}});
        }
        if (!pull) power.add(PULL);
        // A few games pull upwards.
        for (double[] b : bars) power.add(new double[][] {{b[0], b[2] - 0.05 * (b[2] - b[1])}, {b[0], b[1]}});
        for (double[] b : lying) power.add(new double[][] {{b[2] - 0.05 * (b[2] - b[1]), b[0]}, {b[1], b[0]}});
        return power;
    }

    /** Everything the auto player needs from a picture. */
    Planner.Scene see(int[] px, int w, int h) {
        Layout l = players(px, w, h);
        return scene(detect(px, w, h, l.turn != Layout.UNKNOWN), l, px, w, h);
    }

    /** Suggests the cloth's corners from a picture, for the user to confirm. */
    void suggestCloth(Layout l, int w, int h) {
        if (l == null) return;
        set(TOP_LEFT, (float) l.left / w, (float) l.top / h);
        set(BOTTOM_RIGHT, (float) l.right / w, (float) l.bottom / h);
    }

    /** Whether the user has shown how this game looks on a screen of this size. */
    boolean known(int w, int h) {
        return looks != null && looks.w == w && looks.h == h;
    }

    /** Finds the balls in a picture, for the cloth as it is set. */
    Detector detect(int[] px, int w, int h, boolean match) {
        if (known(w, h)) return Detector.scan(px, looks, match);
        return Detector.scan(px, w, h, Math.round(left() * w), Math.round(top() * h),
                Math.round(right() * w), Math.round(bottom() * h), radius(w, h), match);
    }

    /** Reads the players' display above the cloth as it is set. */
    Layout players(int[] px, int w, int h) {
        return Layout.read(px, w, h, left() * w, top() * h, right() * w, bottom() * h);
    }

    /** As below, with whose turn it is and which balls are whose. */
    Planner.Scene scene(Detector d, Layout l, int[] px, int w, int h) {
        Planner.Scene s = scene(d, w, h);
        s.stripe = new boolean[s.balls.size()];
        int first = d.cueFound ? 1 : 0;
        boolean[] stripes = d.stripes();
        kinds.settle(d, stripes, d.whiteness());
        System.arraycopy(stripes, first, s.stripe, 0, s.stripe.length);
        List<Detector.Ball> mine = row(px, w, h, l, true);
        if (mine != null) Badges.apply(s, d, first, mine, row(px, w, h, l, false), kinds);
        if (l.turn == Layout.UNKNOWN) return s;
        s.match = true;
        s.myTurn = l.turn == Layout.MINE;
        return s;
    }

    /** A scene holding nothing but this game's physics. */
    Planner.Scene game() {
        Planner.Scene s = new Planner.Scene();
        s.maxSpeed = maxSpeed;
        s.curve = curve;
        s.spin = spinScale;
        s.physics.rail = rail;
        s.physics.along = along;
        s.physics.side = side;
        s.physics.ball = bounce;
        s.physics.pocket = given ? Sim.POCKET : 0;
        return s;
    }

    void learn(Planner.Scene game) {
        if (spinMode != AutoPlayer.SPIN_OFF) spinScale = (float) game.spin;
        maxSpeed = (float) Math.max(0.6, Math.min(8, game.maxSpeed));
        curve = (float) game.curve;
        rail = (float) game.physics.rail;
        along = (float) game.physics.along;
        side = (float) game.physics.side;
        bounce = (float) game.physics.ball;
    }

    /** What the auto player needs to know about a picture. */
    Planner.Scene scene(Detector d, int w, int h) {
        Planner.Scene s = new Planner.Scene();
        s.left = left() * w;
        s.top = top() * h;
        s.right = right() * w;
        s.bottom = bottom() * h;
        s.r = !given && d.radius > 0 ? d.radius : touch(w, h);
        s.game(game());
        s.aim = d.aim;
        s.veiled = d.veil != null;
        for (Detector.Ball b : d.balls) {
            double[] at = {b.x, b.y};
            if (d.cueFound && s.cue == null) {
                s.cue = at;
                continue;
            }
            if (b.black) s.black = s.balls.size();
            s.balls.add(at);
        }
        if (upright(w, h)) {
            double l = s.left, r = s.right;
            s.left = s.top;
            s.right = s.bottom;
            s.top = l;
            s.bottom = r;
            if (s.cue != null) s.cue = flip(s.cue);
            if (s.aim != null) s.aim = flip(s.aim);
            s.balls.replaceAll(Model::flip);
        }
        return s;
    }

    /** Takes over what a scan found. Returns the number of balls besides the cue ball. */
    int apply(Detector d, int w, int h) {
        int next = 0;
        black = 0;
        for (int i = 0; i < d.balls.size(); i++) {
            Detector.Ball b = d.balls.get(i);
            int slot = i == 0 && d.cueFound ? CUE : FIRST_BALL + next;
            if (slot >= FIRST_BALL + MAX_BALLS) break;
            move(slot, (float) b.x / w, (float) b.y / h);
            if (slot != CUE) {
                color[slot] = b.color;
                next++;
                if (b.black) black = next;
            }
        }
        if (d.balls.isEmpty()) return 0;
        balls = next;
        ball = (float) Math.max(0.006, Math.min(0.04, d.radius / (radius(w, h) / ball)));
        if (d.aim != null) {
            move(AIM, x[CUE] + (float) d.aim[0] * 0.15f * h / w, y[CUE] + (float) d.aim[1] * 0.15f);
        }
        return next;
    }
}
