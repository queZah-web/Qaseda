package com.qaseda.aimline;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Shows a still picture of the game and asks, one thing at a time, what is what: the cloth, the balls,
 * the cue and the controls. What is answered is learned for good.
 */
@SuppressLint("ViewConstructor")
final class TeachView extends View {
    interface Listener {
        /** The spin popup has to be opened in the game before the remaining steps. */
        void openSpin();
        void done(boolean finished);
    }

    static final int TOP_LEFT = 0, BOTTOM_RIGHT = 1, CUE = 2, BALLS = 3, BLACK = 4, STICK = 5, POWER = 6,
            SPIN_OPEN = 7, SPIN_CENTER = 8, SPIN_EDGE = 9, SPIN_CLOSE = 10, OURS = 11, THEIRS = 12;
    /** The mark set by each step that sets just one. */
    private static final int[] MARK = {Model.TOP_LEFT, Model.BOTTOM_RIGHT, -1, -1, -1, -1, -1,
            Model.SPIN_OPEN, Model.SPIN_CENTER, Model.SPIN_EDGE, Model.SPIN_CLOSE, -1, -1};

    private final Model model;
    private final Listener listener;
    private final int[] px;
    private final int pw, ph;
    private final Bitmap picture;
    private final String[] questions = getResources().getStringArray(R.array.teach);
    private final float dp = getResources().getDisplayMetrics().density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF next = new RectF(), skip = new RectF(), cancel = new RectF(), smaller = new RectF(), larger = new RectF();
    private final List<double[]> balls = new ArrayList<>();
    private double radius;
    private int black = -1;
    /** What was known of the game, if only the balls are to be corrected. */
    private Taught before;
    private double[] stick, from, to;
    /** The little balls read inside the box being drawn. */
    private List<Detector.Ball> row = new ArrayList<>();
    private int step;
    private boolean placed;
    private RectF pressed;
    /** Where the finger is, while it is down on the picture. */
    private float[] finger;

    TeachView(Context context, Model model, int[] px, int w, int h, boolean rows, Listener listener) {
        super(context);
        this.model = model;
        this.listener = listener;
        this.px = px;
        pw = w;
        ph = h;
        picture = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
        // The cloth is usually found already, so it only needs confirming.
        placed = true;
        if (rows) begin(OURS);
    }

    /** Only puts right which balls there are, as seen now; all else stays as it was shown. */
    void correct(Detector seen) {
        before = model.looks;
        radius = before.radius;
        for (Detector.Ball b : seen.balls) {
            if (b.black) black = balls.size();
            balls.add(new double[] {b.x, b.y});
        }
        step = BALLS;
    }

    int step() {
        return step;
    }

    int balls() {
        return balls.size();
    }

    RectF nextArea() {
        return next;
    }

    RectF skipArea() {
        return skip;
    }

    /** Starts on a row: what was shown before only needs confirming. */
    private void begin(int row) {
        step = row;
        float[] box = row == OURS ? model.ours : model.theirs;
        from = box == null ? null : new double[] {box[0] * pw, box[1] * ph};
        to = box == null ? null : new double[] {box[2] * pw, box[3] * ph};
        placed = box != null;
        readRow();
    }

    private void readRow() {
        row = from == null || to == null ? new ArrayList<>() : Badges.read(px, pw, ph, from[0], from[1], to[0], to[1]);
    }

    private boolean canSkip() {
        return step >= OURS || step == BLACK || step == STICK || step == POWER || step == SPIN_OPEN || step == SPIN_CLOSE;
    }

    @Override
    protected void onDraw(Canvas c) {
        // From the spin step on the game itself has to be seen, as things change there.
        if (still()) c.drawBitmap(picture, 0, 0, null);
        else c.drawColor(0x55000000);
        float cx = getWidth() / 2f, half = Math.min(210 * dp, cx - 4 * dp), unit = half / 210;
        // The players' rows are mostly above the table, so there the questions go below.
        float top = step >= OURS ? getHeight() - 74 * dp : 4 * dp;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xE6101A40);
        c.drawRoundRect(cx - half, top, cx + half, top + 70 * dp, 12 * dp, 12 * dp, paint);
        String title = (step >= OURS ? step - OURS + 1 + "/2" : step + 1 + "/" + OURS) + "  " + questions[step]
                + (step == BALLS ? " (" + balls.size() + ")" : step >= OURS && placed ? " (" + row.size() + ")" : "");
        text(c, title, cx, top + 21 * dp, Math.min(15, 15 * unit), 0xFFFFFFFF);
        float y = top + 31 * dp, h = 34 * dp;
        button(c, next, cx - 65 * unit, y, 130 * unit, h, getResources().getString(R.string.teach_next), placed ? 0xFF1E9E4A : 0xFF3A4566);
        skip.setEmpty();
        smaller.setEmpty();
        larger.setEmpty();
        if (canSkip()) {
            button(c, skip, cx + 75 * unit, y, 125 * unit, h, getResources().getString(R.string.teach_skip), 0xFF8A5A12);
        } else if (step == CUE && placed) {
            button(c, smaller, cx + 75 * unit, y, 58 * unit, h, "−", 0xFF2B4DB0);
            button(c, larger, cx + 142 * unit, y, 58 * unit, h, "+", 0xFF2B4DB0);
        }
        button(c, cancel, cx - 200 * unit, y, 125 * unit, h, getResources().getString(R.string.teach_cancel), 0xFF8A2430);
        marks(c);
        if (finger != null && still()) zoom(c);
    }

    /** Whether the still picture is shown; otherwise the game itself. */
    private boolean still() {
        return step < SPIN_OPEN || step >= OURS;
    }

    private void marks(Canvas c) {
        if (step <= BALLS) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f * dp);
            paint.setColor(0xFFFF6BD6);
            c.drawRect(model.left() * getWidth(), model.top() * getHeight(), model.right() * getWidth(), model.bottom() * getHeight(), paint);
        }
        if (step >= CUE && step <= STICK) {
            for (int i = 0; i < balls.size(); i++) {
                double[] b = balls.get(i);
                ring(c, b[0], b[1], radius, i == 0 ? 0xFFFFFFFF : i == black ? 0xFFFF3B3B : 0xFFFFE04A);
            }
        }
        if (step == STICK && stick != null) line(c, balls.get(0), stick, 0xFF3DDC84);
        if (step == POWER && from != null) {
            line(c, from, to, 0xFF3DDC84);
            ring(c, from[0], from[1], 9 * dp, 0xFF3DDC84);
            ring(c, to[0], to[1], 9 * dp, 0xFFB537FF);
        }
        if (step >= OURS && from != null) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * dp);
            paint.setColor(0xFF3DDC84);
            c.drawRoundRect((float) Math.min(from[0], to[0]), (float) Math.min(from[1], to[1]), (float) Math.max(from[0], to[0]),
                    (float) Math.max(from[1], to[1]), 6 * dp, 6 * dp, paint);
            for (Detector.Ball b : row) ring(c, b.x, b.y, b.r + 2 * dp, 0xFFFFE04A);
        }
        if (MARK[step] >= 0 && placed) cross(c, model.x[MARK[step]] * getWidth(), model.y[MARK[step]] * getHeight());
    }

    /** What is under the finger, enlarged in a corner away from it. */
    private void zoom(Canvas c) {
        float side = Math.min(150 * dp, getHeight() * 0.4f), times = 3;
        float x = finger[0] < getWidth() / 2f ? getWidth() - side - 6 * dp : 6 * dp, y = getHeight() - side - (step >= OURS ? 80 : 6) * dp;
        RectF area = new RectF(x, y, x + side, y + side);
        float reach = side / times / 2;
        c.save();
        c.clipRect(area);
        c.drawColor(0xFF000000);
        c.drawBitmap(picture, new Rect(Math.round(finger[0] - reach), Math.round(finger[1] - reach),
                Math.round(finger[0] + reach), Math.round(finger[1] + reach)), area, null);
        float mx = area.centerX(), my = area.centerY();
        if (step == BALLS) ring(c, mx, my, radius * times, 0xFFFFE04A);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp);
        paint.setColor(0xFFFFE04A);
        c.drawLine(mx - 12 * dp, my, mx + 12 * dp, my, paint);
        c.drawLine(mx, my - 12 * dp, mx, my + 12 * dp, paint);
        c.restore();
        paint.setStrokeWidth(2 * dp);
        paint.setColor(0xFFFFFFFF);
        c.drawRect(area, paint);
    }

    private void ring(Canvas c, double x, double y, double r, int color) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3.5f * dp);
        paint.setColor(0xAA000000);
        c.drawCircle((float) x, (float) y, (float) r, paint);
        paint.setStrokeWidth(1.5f * dp);
        paint.setColor(color);
        c.drawCircle((float) x, (float) y, (float) r, paint);
    }

    private void line(Canvas c, double[] a, double[] b, int color) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * dp);
        paint.setColor(color);
        c.drawLine((float) a[0], (float) a[1], (float) b[0], (float) b[1], paint);
    }

    private void cross(Canvas c, float x, float y) {
        paint.setStyle(Paint.Style.STROKE);
        for (int pass = 0; pass < 2; pass++) {
            paint.setStrokeWidth((pass == 0 ? 5 : 2) * dp);
            paint.setColor(pass == 0 ? 0xFF000000 : 0xFFFFE04A);
            c.drawCircle(x, y, 15 * dp, paint);
            c.drawLine(x - 24 * dp, y, x + 24 * dp, y, paint);
            c.drawLine(x, y - 24 * dp, x, y + 24 * dp, paint);
        }
    }

    private void button(Canvas c, RectF area, float x, float y, float w, float h, String label, int color) {
        area.set(x, y, x + w, y + h);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawRoundRect(area, 9 * dp, 9 * dp, paint);
        text(c, label, area.centerX(), area.centerY() + 5 * dp, 14, 0xFFFFFFFF);
    }

    private void text(Canvas c, String s, float x, float y, float size, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(size * dp);
        paint.setColor(color);
        c.drawText(s, x, y, paint);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            pressed = null;
            for (RectF r : new RectF[] {next, skip, cancel, smaller, larger}) if (r.contains(x, y)) pressed = r;
        }
        if (pressed != null) {
            if (action == MotionEvent.ACTION_UP && pressed.contains(x, y)) press();
        } else {
            finger = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL ? null : new float[] {x, y};
            if (action != MotionEvent.ACTION_CANCEL) show(action, x, y);
        }
        invalidate();
        return true;
    }

    private void press() {
        if (pressed == cancel) {
            listener.done(false);
        } else if (pressed == smaller || pressed == larger) {
            radius = Math.max(4, radius + (pressed == larger ? 0.5 : -0.5));
        } else if (pressed == skip) {
            skipStep();
        } else if (placed) {
            advance();
        }
    }

    private double span() {
        return Math.max((model.right() - model.left()) * pw, (model.bottom() - model.top()) * ph);
    }

    /** The user points something out. */
    private void show(int action, float x, float y) {
        boolean up = action == MotionEvent.ACTION_UP;
        if (MARK[step] >= 0) {
            model.move(MARK[step], x / getWidth(), y / getHeight());
            placed = true;
        } else if (step == CUE && up) {
            double[] b = Taught.snap(px, pw, ph, x, y, 0.010 * span(), 0.032 * span());
            radius = b[2];
            balls.clear();
            balls.add(b);
            placed = true;
        } else if (step == BALLS && up) {
            int at = nearest(x, y, 0.9);
            // A second touch takes a wrong ring away.
            if (at > 0) {
                balls.remove(at);
                if (at == black) black = -1;
                else if (at < black) black--;
            } else if (at < 0) {
                double[] b = Taught.snap(px, pw, ph, x, y, 0.96 * radius, 1.04 * radius);
                if (nearest((float) b[0], (float) b[1], 1) < 0) balls.add(b);
                else balls.add(new double[] {x, y});
            }
        } else if (step == BLACK && up) {
            int at = nearest(x, y, 2.5);
            if (at > 0) {
                black = at;
                placed = true;
            }
        } else if (step == STICK) {
            stick = new double[] {x, y};
            placed = Math.hypot(x - balls.get(0)[0], y - balls.get(0)[1]) > 4 * radius;
        } else if (step >= OURS) {
            if (action == MotionEvent.ACTION_DOWN) from = new double[] {x, y};
            if (from == null) return;
            to = new double[] {x, y};
            placed = Math.abs(x - from[0]) > 20 * dp && Math.abs(y - from[1]) > 8 * dp;
            readRow();
        } else if (step == POWER) {
            // Shown the way it is pulled in the game: from rest to full.
            if (action == MotionEvent.ACTION_DOWN) from = new double[] {x, y};
            if (from == null) return;
            to = new double[] {x, y};
            placed = Math.hypot(x - from[0], y - from[1]) > 30 * dp;
        }
    }

    private int nearest(float x, float y, double within) {
        int best = -1;
        double near = within * radius;
        for (int i = 0; i < balls.size(); i++) {
            double d = Math.hypot(balls.get(i)[0] - x, balls.get(i)[1] - y);
            if (d < near) {
                near = d;
                best = i;
            }
        }
        return best;
    }

    private void skipStep() {
        if (step == OURS) {
            model.ours = model.theirs = null;
            listener.done(true);
        } else if (step == THEIRS) {
            model.theirs = null;
            listener.done(true);
        } else if (step == BLACK || step == STICK) {
            if (step == BLACK) black = -1;
            else stick = null;
            advance();
        } else if (step == POWER) {
            // No control of its own: the shot is pulled back from the cue ball.
            model.pull = true;
            from = null;
            advance();
        } else {
            // No spin control at all, or one that is always on screen and never closes.
            model.spinMode = step == SPIN_OPEN ? AutoPlayer.SPIN_OFF : AutoPlayer.SPIN_DIRECT;
            finish();
        }
    }

    private void advance() {
        if (step >= OURS) {
            float[] box = {(float) Math.min(from[0], to[0]) / pw, (float) Math.min(from[1], to[1]) / ph,
                    (float) Math.max(from[0], to[0]) / pw, (float) Math.max(from[1], to[1]) / ph};
            if (step == OURS) {
                model.ours = box;
                begin(THEIRS);
            } else {
                model.theirs = box;
                listener.done(true);
            }
            return;
        }
        if (step == POWER && from != null) {
            model.pull = false;
            model.move(Model.POWER_ZERO, (float) from[0] / getWidth(), (float) from[1] / getHeight());
            model.move(Model.POWER_FULL, (float) to[0] / getWidth(), (float) to[1] / getHeight());
        }
        if (step == SPIN_CLOSE) {
            model.spinMode = AutoPlayer.SPIN_POPUP;
            finish();
            return;
        }
        if (before != null) {
            model.looks = learn();
            model.looks.keep(before);
            listener.done(true);
            return;
        }
        step++;
        // The rings proposed may already be right.
        placed = step == BOTTOM_RIGHT || step == BALLS;
        if (step == BALLS) propose();
        if (step == SPIN_CENTER) listener.openSpin();
    }

    /** With one ball known the others can mostly be found; the user only corrects. */
    private void propose() {
        for (int round = 0; round < 2; round++) {
            for (double[] b : learn().find(px, true)) if (nearest((float) b[0], (float) b[1], 1.5) < 0) balls.add(b);
            // Several balls together show the size better than the first did.
            if (round == 0 && balls.size() >= 4) radius = Taught.size(px, pw, ph, balls, radius);
        }
    }

    private Taught learn() {
        return Taught.learn(px, pw, ph, Math.round(model.left() * pw), Math.round(model.top() * ph),
                Math.round(model.right() * pw), Math.round(model.bottom() * ph), radius, balls, black, stick);
    }

    private void finish() {
        model.looks = learn();
        model.ball = (float) (model.looks.radius / span());
        model.taught = true;
        model.proven = true;
        listener.done(true);
    }
}
