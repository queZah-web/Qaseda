package com.qaseda.aimline;

import com.qaseda.engine.Sim;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.view.animation.AnimationUtils;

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
    static final int BALL = 0, WHITE = 1, BLACK = 2, STRIPE = 3;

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
        if (running || closed || getWidth() == 0) return;
        running = true;
        postOnAnimation(this::step);
    }

    void mark(double[][] balls, double radius) {
        found = balls;
        ring = (float) radius * 1.25f;
        invalidate();
    }

    void fadeIn() {
        setAlpha(0);
        animate().alpha(1).setDuration(160).start();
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
                tracks = result;
                invalidate();
                running = false;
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

    /** Settles and simulates immediately; for rendering without a running UI. */
    void settle() {
        shown.ease(target, 1);
        tracks = shown.shot(getWidth(), getHeight()).get();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        float r = shown.radius(w, h);
        paint.setStyle(Paint.Style.STROKE);
        if (shown.table && !shown.locked) {
            paint.setColor(0x99FF6BD6);
            paint.setStrokeWidth(dp);
            canvas.drawRect(shown.left() * w, shown.top() * h, shown.right() * w, shown.bottom() * h, paint);
        }
        if (found != null) {
            path.rewind();
            for (double[] b : found) {
                int color = b[2] == WHITE ? 0xFFFFFFFF : b[2] == BLACK ? 0xFFFF3B3B : b[2] == STRIPE ? 0xFF41D9FF : 0xFFFFE04A;
                path.rewind();
                path.addCircle((float) b[0], (float) b[1], ring, Path.Direction.CW);
                stroke(canvas, path, 0xAA000000, 4 * dp);
                stroke(canvas, path, color, 2 * dp);
            }
        }
        // Cue ball last, so its path stays on top.
        for (int i = tracks.size() - 1; i >= 0; i--) draw(canvas, tracks.get(i), r);
    }

    private void draw(Canvas canvas, Sim.Track t, float r) {
        int color = shown.color[Model.slot(t.ball)];
        path.rewind();
        for (int i = 0; i < t.points.size(); i++) {
            float px = (float) t.points.get(i)[0], py = (float) t.points.get(i)[1];
            if (i == 0) path.moveTo(px, py);
            else path.lineTo(px, py);
        }
        stroke(canvas, path, 0xAA000000, 4 * dp);
        stroke(canvas, path, color, 2 * dp);

        float ex = (float) t.end()[0], ey = (float) t.end()[1];
        path.rewind();
        if (t.pocketed) {
            float k = r * 0.6f;
            path.moveTo(ex - k, ey - k);
            path.lineTo(ex + k, ey + k);
            path.moveTo(ex + k, ey - k);
            path.lineTo(ex - k, ey + k);
        } else {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color & 0x55FFFFFF);
            canvas.drawCircle(ex, ey, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            path.addCircle(ex, ey, r, Path.Direction.CW);
        }
        stroke(canvas, path, 0xAA000000, 4 * dp);
        stroke(canvas, path, color, 2 * dp);
    }

    private void stroke(Canvas canvas, Path p, int color, float width) {
        paint.setColor(color);
        paint.setStrokeWidth(width);
        canvas.drawPath(p, paint);
    }
}
