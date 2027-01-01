package com.qaseda.aimline;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import java.util.List;

/** Full-screen, touch-through layer that draws the predicted paths. */
final class LinesView extends View {
    static final int CUE_COLOR = 0xFFFFFFFF, OBJECT_COLOR = 0xFFFFD83D, DEFLECT_COLOR = 0xFF41D9FF;
    private final Model model;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;

    LinesView(Context c, Model model) {
        super(c);
        this.model = model;
        dp = getResources().getDisplayMetrics().density;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        float r = model.radius(w);
        if (model.table && !model.locked) {
            paint.setColor(0x99FF6BD6);
            paint.setStrokeWidth(dp);
            canvas.drawRect(
                    Math.min(model.x[Model.TOP_LEFT], model.x[Model.BOTTOM_RIGHT]) * w,
                    Math.min(model.y[Model.TOP_LEFT], model.y[Model.BOTTOM_RIGHT]) * h,
                    Math.max(model.x[Model.TOP_LEFT], model.x[Model.BOTTOM_RIGHT]) * w,
                    Math.max(model.y[Model.TOP_LEFT], model.y[Model.BOTTOM_RIGHT]) * h, paint);
        }
        Shot s = model.shot(w, h);
        line(canvas, s.deflection, DEFLECT_COLOR, r);
        line(canvas, s.object, OBJECT_COLOR, r);
        line(canvas, s.cue, CUE_COLOR, r);
        if (s.ghost != null) ring(canvas, s.ghost, CUE_COLOR, r);
        if (!s.object.isEmpty()) ring(canvas, s.object.get(s.object.size() - 1), OBJECT_COLOR, r);
        else if (!s.cue.isEmpty() && s.ghost == null) ring(canvas, s.cue.get(s.cue.size() - 1), CUE_COLOR, r);
    }

    private void line(Canvas canvas, List<double[]> pts, int color, float r) {
        if (pts.size() < 2) return;
        Path path = new Path();
        // Begin at the ball's edge so the line does not hide the ball.
        double[] a = pts.get(0), b = pts.get(1);
        double len = Math.hypot(b[0] - a[0], b[1] - a[1]);
        double k = len > r ? r / len : 0;
        path.moveTo((float) (a[0] + (b[0] - a[0]) * k), (float) (a[1] + (b[1] - a[1]) * k));
        for (int i = 1; i < pts.size(); i++) path.lineTo((float) pts.get(i)[0], (float) pts.get(i)[1]);
        paint.setColor(0xCC000000);
        paint.setStrokeWidth(4 * dp);
        canvas.drawPath(path, paint);
        paint.setColor(color);
        paint.setStrokeWidth(2 * dp);
        canvas.drawPath(path, paint);
    }

    private void ring(Canvas canvas, double[] p, int color, float r) {
        paint.setColor(color);
        paint.setStrokeWidth(1.5f * dp);
        canvas.drawCircle((float) p[0], (float) p[1], r, paint);
    }
}
