package com.qaseda.aimline;

import com.qaseda.engine.Sim;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.view.View;
import android.view.animation.AnimationUtils;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * Full-screen, touch-through layer that draws every moving ball's path and resting place.
 * It glides towards the model each frame and simulates off the UI thread, so dragging stays smooth.
 */
final class LinesView extends View {
    /** Time to cover about two thirds of the remaining way, whatever the screen's refresh rate. */
    private static final float GLIDE_MS = 38;
    private static final int GOOD = 0xFF35F08A, BAD = 0xFFFF3B4E;
    private final Model target;
    private final Model shown = new Model();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final float dp;
    private List<Sim.Track> tracks = Collections.emptyList();
    private boolean running, dirty, closed;
    private long lastFrame;
    /** Rings around the balls that were found: {x, y, kind}, and their radius. Null for none. */
    private double[][] found;
    private float ring;
    static final int BALL = 0, WHITE = 1, BLACK = 2, STRIPE = 3, OURS = 4;

    /** All that is needed to draw one frame again. */
    private static final class Frame {
        List<Sim.Track> tracks;
        double[][] found;
        float r, ring;
        /** The radius balls touch with. */
        float touch;
        float thick;
        double[] off;
        boolean guide;
        long until;
        /** What it covers, worked out once. */
        boolean[] mask;
        int maskW, maskH;
    }

    /** What has been on the screen lately, so that it can be painted out of pictures. */
    private final ArrayDeque<Frame> frames = new ArrayDeque<>();
    /** Pictures show what was drawn a little earlier. */
    private static final int LINGER_MS = 260;
    static final int MASK_SCALE = 4;
    private boolean faded;
    private volatile long fadedSince;

    LinesView(Context c, Model target) {
        super(c);
        this.target = target;
        shown.ease(target, 1);
        dp = getResources().getDisplayMetrics().density;
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    /** Call after any change to the model. */
    void changed() {
        dirty = true;
        if (running || closed || live || getWidth() == 0) return;
        running = true;
        postOnAnimation(this::step);
    }

    void mark(double[][] balls, double radius) {
        found = balls;
        ring = (float) radius * 1.22f;
        invalidate();
    }

    private double[] off;
    private boolean guide, live;

    /** While live, lines come only through {@link #present}. */
    void setLive(boolean on) {
        live = on;
        guide = false;
    }

    /** Draws nothing within this circle {x, y, radius}; null for anywhere. */
    void keepOff(double[] circle) {
        if (circle == off) return;
        off = circle;
        invalidate();
    }

    /** Shows lines already worked out, in the very next frame and without gliding. */
    void present(Model m, List<Sim.Track> way, boolean guide) {
        this.guide = guide;
        shown.ease(target, 1);
        shown.follow(m);
        tracks = way;
        invalidate();
    }

    boolean faded() {
        return faded;
    }

    /** Whether any balls are ringed. */
    boolean marked() {
        return found != null && found.length > 0;
    }

    void fadeIn() {
        faded = false;
        fadedSince = 0;
        setAlpha(0);
        animate().alpha(1).setDuration(160).start();
    }

    /** Fades out while balls roll, and in again with the next lines. */
    void setFaded(boolean out) {
        if (out == faded) return;
        faded = out;
        fadedSince = out ? SystemClock.uptimeMillis() : 0;
        // Lines for a new position appear where they belong instead of gliding in from the old one.
        if (!out) shown.ease(target, 1);
        animate().alpha(out ? 0 : 1).setDuration(out ? 90 : 60).start();
    }

    void close() {
        closed = true;
        worker.shutdownNow();
    }

    /** One frame. The next is requested only when this one's simulation is done, so none pile up. */
    private void step() {
        if (closed) return;
        dirty = false;
        long now = AnimationUtils.currentAnimationTimeMillis();
        // After a pause there is no previous frame to measure from.
        float since = now - lastFrame > 100 || now <= lastFrame ? 16 : now - lastFrame;
        lastFrame = now;
        boolean arrived = shown.ease(target, 1 - (float) Math.exp(-since / GLIDE_MS));
        Supplier<List<Sim.Track>> shot = shown.shot(getWidth(), getHeight());
        worker.execute(() -> {
            List<Sim.Track> result = shot.get();
            post(() -> {
                running = false;
                if (live) return;
                tracks = result;
                invalidate();
                // The model may have moved on while this frame was being worked out.
                if (!arrived || dirty) changed();
            });
        });
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        changed();
    }

    boolean isIdle() {
        return !running;
    }

    Sim.Track cueTrack() {
        return tracks.isEmpty() ? null : tracks.get(0);
    }

    List<Sim.Track> tracks() {
        return tracks;
    }

    /** Settles and simulates immediately; for rendering without a running UI. */
    void settle() {
        shown.ease(target, 1);
        tracks = shown.shot(getWidth(), getHeight()).get();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (shown.table && !shown.locked && found == null) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setPathEffect(null);
            paint.setColor(0x66FF6BD6);
            paint.setStrokeWidth(dp);
            canvas.drawRect(shown.left() * w, shown.top() * h, shown.right() * w, shown.bottom() * h, paint);
        }
        Frame f = new Frame();
        f.tracks = tracks;
        f.found = found;
        f.r = shown.radius(w, h);
        f.touch = (float) shown.touch(w, h);
        f.thick = shown.thick;
        f.off = off;
        f.guide = guide;
        f.ring = ring;
        remember(f);
        draw(canvas, f, paint, path, 0);
    }

    private void remember(Frame f) {
        long now = SystemClock.uptimeMillis();
        synchronized (frames) {
            Frame last = frames.peekLast();
            // Until the next frame replaces it, and a little longer.
            if (last != null && last.until == Long.MAX_VALUE) last.until = now + LINGER_MS;
            f.until = Long.MAX_VALUE;
            frames.add(f);
            while (frames.size() > 1 && frames.peekFirst().until < now) frames.removeFirst();
        }
    }

    /** For each block of {@link #MASK_SCALE} pixels, whether anything was drawn there lately. Any thread. */
    boolean[] covered(int w, int h) {
        return covered(w, h, SystemClock.uptimeMillis() - LINGER_MS);
    }

    /** As above, for a picture of the screen as it was at the given time or later. */
    boolean[] covered(int w, int h, long at) {
        List<Frame> all;
        long now = SystemClock.uptimeMillis(), since = fadedSince;
        if (since > 0 && now - since > 90 + LINGER_MS) return new boolean[((w + MASK_SCALE - 1) / MASK_SCALE) * ((h + MASK_SCALE - 1) / MASK_SCALE)];
        synchronized (frames) {
            while (frames.size() > 1 && frames.peekFirst().until < now) frames.removeFirst();
            all = new ArrayList<>(frames);
            // A frame stays on the screen for a moment after the next one is drawn.
            all.removeIf(f -> f.until != Long.MAX_VALUE && f.until - LINGER_MS + 70 < at);
        }
        int cw = (w + MASK_SCALE - 1) / MASK_SCALE, ch = (h + MASK_SCALE - 1) / MASK_SCALE;
        boolean[] out = new boolean[cw * ch];
        for (Frame f : all) {
            boolean[] mask = mask(f, cw, ch);
            for (int i = 0; i < out.length; i++) out[i] |= mask[i];
        }
        return out;
    }

    private boolean[] mask(Frame f, int cw, int ch) {
        synchronized (f) {
            if (f.mask != null && f.maskW == cw && f.maskH == ch) return f.mask;
        }
        Bitmap b = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.scale(1f / MASK_SCALE, 1f / MASK_SCALE);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        Path way = new Path();
        draw(c, f, p, way, 2);
        int[] px = new int[cw * ch];
        b.getPixels(px, 0, cw, 0, 0, cw, ch);
        b.recycle();
        boolean[] out = new boolean[px.length];
        for (int i = 0; i < px.length; i++) out[i] = px[i] >>> 24 > 8;
        synchronized (f) {
            f.mask = out;
            f.maskW = cw;
            f.maskH = ch;
        }
        return out;
    }

    /** Draws a frame. With wider above 0 it is only to cover the same places, that much wider. */
    private void draw(Canvas canvas, Frame f, Paint paint, Path path, float wider) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setPathEffect(null);
        if (f.found != null) {
            for (double[] b : f.found) {
                int kind = (int) b[2];
                int color = kind == WHITE ? 0xFFFFFFFF : kind == BLACK ? BAD : kind == STRIPE ? 0xFF41D9FF : kind == OURS ? GOOD : 0xFFFFE04A;
                paint.setColor(color & 0xA0FFFFFF);
                paint.setStrokeWidth(1.4f * dp + wider);
                canvas.drawCircle((float) b[0], (float) b[1], f.ring, paint);
            }
        }
        canvas.save();
        if (f.off != null) {
            path.rewind();
            path.addCircle((float) f.off[0], (float) f.off[1], (float) f.off[2], Path.Direction.CW);
            canvas.clipOutPath(path);
        }
        // Cue ball last, so its path stays on top.
        for (int i = f.tracks.size() - 1; i >= 0; i--) {
            Sim.Track t = f.tracks.get(i);
            if (t.pocketed) pocket(canvas, t, f.r, paint, wider);
            way(canvas, t, f, paint, path, wider);
        }
        // The game's own line and ring are there without any delay; ours go on from them.
        if (!f.guide) ghost(canvas, f, paint, wider);
        canvas.restore();
    }

    /** A ball's path from its edge to where it stops. */
    private void way(Canvas canvas, Sim.Track t, Frame f, Paint paint, Path path, float wider) {
        boolean cue = t.ball == 0;
        float r = f.r;
        int color = cue ? 0xFFFFFFFF : bright(shown.color[Model.slot(t.ball)]);
        float[] from = new float[2];
        int first = cue && f.guide ? edge(t, 1, 1.35f * r, from) : edge(t, 0, r * (cue ? 1.25f : 1.05f), from);
        if (first > 0) {
            if (cue && first == 1 && !f.guide) {
                // Broken, so that the game's own line stays visible beneath it.
                path.rewind();
                path.moveTo(from[0], from[1]);
                path.lineTo((float) t.points.get(1)[0], (float) t.points.get(1)[1]);
                paint.setPathEffect(new DashPathEffect(new float[] {0.9f * r, 1.1f * r}, 0));
                stroke(canvas, path, paint, color, wider, f.thick);
                paint.setPathEffect(null);
                from[0] = (float) t.points.get(1)[0];
                from[1] = (float) t.points.get(1)[1];
                first = 2;
            }
            if (first < t.points.size()) {
                path.rewind();
                path.moveTo(from[0], from[1]);
                for (int i = first; i < t.points.size(); i++) path.lineTo((float) t.points.get(i)[0], (float) t.points.get(i)[1]);
                stroke(canvas, path, paint, color, wider, f.thick);
            }
        }
        if (t.pocketed || t.open || first <= 0) return;
        float ex = (float) t.end()[0], ey = (float) t.end()[1];
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color & 0x4DFFFFFF);
        canvas.drawCircle(ex, ey, r + wider / 2, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.6f * dp + wider);
        paint.setColor(color);
        canvas.drawCircle(ex, ey, r, paint);
    }

    /** Finds where a track leaves the circle around one of its points; returns the next point's index, or 0 if never. */
    private static int edge(Sim.Track t, int start, float r, float[] out) {
        if (start >= t.points.size()) return 0;
        double x0 = t.points.get(start)[0], y0 = t.points.get(start)[1];
        for (int i = start + 1; i < t.points.size(); i++) {
            double[] a = t.points.get(i - 1), b = t.points.get(i);
            if (Math.hypot(b[0] - x0, b[1] - y0) <= r) continue;
            double lo = 0, hi = 1;
            for (int k = 0; k < 12; k++) {
                double m = (lo + hi) / 2;
                if (Math.hypot(a[0] + m * (b[0] - a[0]) - x0, a[1] + m * (b[1] - a[1]) - y0) > r) hi = m;
                else lo = m;
            }
            out[0] = (float) (a[0] + hi * (b[0] - a[0]));
            out[1] = (float) (a[1] + hi * (b[1] - a[1]));
            return i;
        }
        return 0;
    }

    /** Lights up a pocket, and the ball that will drop into it. */
    private void pocket(Canvas canvas, Sim.Track t, float r, Paint paint, float wider) {
        float x = (float) t.end()[0], y = (float) t.end()[1];
        boolean bad = t.ball == 0 || shown.black == t.ball;
        int color = bad ? BAD : GOOD;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color & 0x40FFFFFF);
        canvas.drawCircle(x, y, 2 * r + wider / 2, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(color);
        paint.setStrokeWidth(2.4f * dp + wider);
        canvas.drawCircle(x, y, 1.45f * r, paint);
        canvas.drawCircle((float) t.points.get(0)[0], (float) t.points.get(0)[1], 1.22f * r, paint);
        float k = 0.5f * r;
        if (bad) {
            canvas.drawLine(x - k, y - k, x + k, y + k, paint);
            canvas.drawLine(x + k, y - k, x - k, y + k, paint);
        } else {
            canvas.drawLine(x - 1.1f * k, y, x - 0.2f * k, y + 0.9f * k, paint);
            canvas.drawLine(x - 0.2f * k, y + 0.9f * k, x + 1.2f * k, y - 0.8f * k, paint);
        }
    }

    /** The cue ball as it will be when it touches the first ball. */
    private void ghost(Canvas canvas, Frame f, Paint paint, float wider) {
        if (f.tracks.size() < 2 || f.tracks.get(0).ball != 0) return;
        for (double[] p : f.tracks.get(0).points) {
            for (int i = 1; i < f.tracks.size(); i++) {
                double[] b = f.tracks.get(i).points.get(0);
                if (Math.hypot(b[0] - p[0], b[1] - p[1]) > 2.06 * f.touch) continue;
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(0xFFFFFFFF);
                paint.setStrokeWidth(1.6f * dp + wider);
                canvas.drawCircle((float) p[0], (float) p[1], f.touch, paint);
                return;
            }
        }
    }

    /** Dark balls still need a path that shows on the cloth. */
    private static int bright(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255, max = Math.max(1, Math.max(r, Math.max(g, b)));
        float k = Math.max(1, 235f / max);
        return 0xFF000000 | Math.min(255, (int) (r * k)) << 16 | Math.min(255, (int) (g * k)) << 8 | Math.min(255, (int) (b * k));
    }

    private void stroke(Canvas canvas, Path p, Paint paint, int color, float wider, float thick) {
        if (wider == 0) {
            paint.setColor(color & 0x40FFFFFF);
            paint.setStrokeWidth((4 + 3 * thick) * dp);
            canvas.drawPath(p, paint);
            paint.setColor(0x80000000);
            paint.setStrokeWidth((1.5f + 2.1f * thick) * dp);
            canvas.drawPath(p, paint);
        }
        paint.setColor(color);
        paint.setStrokeWidth(wider == 0 ? 2.1f * thick * dp : (4 + 3 * thick) * dp + wider);
        canvas.drawPath(p, paint);
    }
}
